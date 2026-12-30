package com.ochakov.plugins;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class ButtonCaptureService extends AccessibilityService {

    private boolean volumeUpButtonPressed = false;
    private boolean volumeDownButtonPressed = false;
    private long volumeUpButtonPendingId = 1;
    private long volumeDownButtonPendingId = 1;
    private boolean bothActivated = false;
    // Counts the times the two buttons came together, so that a hold timer knows its own press
    private long bothActivatedId = 0;
    private long lastPressTime = 0;
    private static final String TAG = "ButtonCaptureService";

    // Volume Up alone, held (ButtonCapture.enableVolumeUp). volumeUpDown is the key as it is right now:
    // volumeUpButtonPressed above stays set for switchTime after a release, so that the two buttons can be
    // pressed one after the other, and so it cannot tell one long press from two short ones.
    private boolean volumeUpDown = false;
    private long volumeUpDownTime = 0;
    // The last DOWN of Volume Up, repeats included. A device that reports a held key again and again does
    // so several times a second, so a DOWN that comes later than VOLUME_UP_REPEAT_GAP msec after the one
    // before it, with no UP between them, is a new press.
    private long volumeUpLastDownEventTime = 0;
    private static final long VOLUME_UP_REPEAT_GAP = 1000;
    // The DOWN of the current Volume Up press was kept from the system, so its UP is kept from it too
    private boolean volumeUpSkipped = false;
    private boolean volumeUpHoldPending = false;
    private final Handler volumeUpHoldHandler = new Handler(Looper.getMainLooper());
    private final Runnable volumeUpHoldRunnable = new Runnable() {
        @Override
        public void run() {
            onVolumeUpHeld();
        }
    };
    private PowerManager.WakeLock volumeUpHoldWakeLock = null;

    // Once the screen is off the system no longer passes key events to the service, so a button that is
    // down at that moment never reports its release. It would stay pressed for ever: the next press of the
    // other button alone would count as both buttons, and a short Volume Up press as a held one. So while
    // a volume button is down the service looks at the screen every SCREEN_WATCH_INTERVAL msec and forgets
    // the buttons once it has gone off. (ACTION_SCREEN_OFF comes up to a second late, when the screen can
    // be on again and a new press under way.) A press that begins while the screen is off, on a device
    // that passes the keys then, is left alone.
    private static final long SCREEN_WATCH_INTERVAL = 100;
    private final Handler screenWatchHandler = new Handler(Looper.getMainLooper());
    private boolean screenWatchRunning = false;
    private boolean screenWasOn = false;
    // The system does not report the release of a button either when the power button, or another key
    // that it keeps for itself, is pressed while the button is down, and on older Android versions (seen
    // on Android 9) the screen stays on then. So the watch also forgets a button that has had no DOWN for
    // STALE_PRESS_TIME msec longer than the hold times: by then its press has nothing left to start. (A
    // held button whose repeats reach the service, as they do on Android 13 and 14, keeps getting DOWNs.)
    private static final long STALE_PRESS_TIME = 10000;
    private long volumeDownLastDownEventTime = 0;
    private final Runnable screenWatchRunnable = new Runnable() {
        @Override
        public void run() {
            if (!volumeUpButtonPressed && !volumeDownButtonPressed && !volumeUpDown) {
                screenWatchRunning = false;
            } else if (screenWentOff()) {
                Log.i(TAG, "The screen went off while a volume button was down, the press is dropped");
                screenWatchRunning = false;
                forgetButtons();
            } else if (stalePress()) {
                Log.i(TAG, "A volume button has been down for too long, its release was missed: the press is dropped");
                screenWatchRunning = false;
                forgetButtons();
            } else {
                screenWatchHandler.postDelayed(this, SCREEN_WATCH_INTERVAL);
            }
        }
    };

    @Override
    public void onAccessibilityEvent(AccessibilityEvent accessibilityEvent) {
        // Log.i(TAG, "onAccessibilityEvent");
    }

    @Override
    public void onInterrupt() {
        Log.i(TAG, "onInterrupt");
    }

    @Override
    public void onServiceConnected() {
        Log.i(TAG, "onServiceConnected");
        super.onServiceConnected();

        ButtonCapture.loadSettings(this.getApplicationContext());
    }

    @Override
    public void onDestroy() {
        screenWatchHandler.removeCallbacks(screenWatchRunnable);
        screenWatchRunning = false;
        stopVolumeUpHold();
        super.onDestroy();
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        switch (event.getKeyCode()) {
            case KeyEvent.KEYCODE_VOLUME_UP: {
                switch (event.getAction()) {
                    case KeyEvent.ACTION_DOWN: {
                        synchronized (ButtonCaptureService.this) {
                            if (!volumeUpButtonPressed) {
                                volumeUpButtonPressed = true;
                                Log.d(TAG, "volumeUpButtonPressed=true");
                                ButtonCapture.volumeUpButtonPressed(getApplicationContext());
                            }
                            volumeUpButtonPendingId++;
                            Log.d(TAG, "volumeUpButtonPendingId="+volumeUpButtonPendingId);
                        }
                        break;
                    }
                    case KeyEvent.ACTION_UP: {
                        final Handler handler;
                        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                            handler = Handler.createAsync(Looper.getMainLooper());
                        } else {
                            handler = new Handler(Looper.getMainLooper());
                        }
                        volumeUpButtonPendingId++;
                        Log.d(TAG, "volumeUpButtonPendingId="+volumeUpButtonPendingId);
                        handler.postDelayed(new Runnable() {
                            private final long pendingId = volumeUpButtonPendingId;

                            @Override
                            public void run() {
                                synchronized (ButtonCaptureService.this) {
                                    if (pendingId == volumeUpButtonPendingId) {
                                        volumeUpButtonPressed = false;
                                        Log.d(TAG, "volumeUpButtonPressed=false");
                                        if (!volumeDownButtonPressed) {
                                            bothActivated = false;
                                        }
                                    }
                                }
                            }
                        }, ButtonCapture.switchTime);
                        break;
                    }
                }
                break;
            }
            case KeyEvent.KEYCODE_VOLUME_DOWN: {
                switch (event.getAction()) {
                    case KeyEvent.ACTION_DOWN: {
                        volumeDownLastDownEventTime = event.getEventTime();
                        synchronized (ButtonCaptureService.this) {
                            if (!volumeDownButtonPressed) {
                                volumeDownButtonPressed = true;
                                Log.d(TAG, "volumeDownButtonPressed=true");
                                ButtonCapture.volumeDownButtonPressed(getApplicationContext());
                            }
                            volumeDownButtonPendingId++;
                            Log.d(TAG, "volumeDownButtonPendingId=" + volumeDownButtonPendingId);
                        }
                        break;
                    }
                    case KeyEvent.ACTION_UP: {
                        final Handler handler = new Handler(Looper.getMainLooper());
                        volumeDownButtonPendingId++;
                        Log.d(TAG, "volumeDownButtonPendingId=" + volumeDownButtonPendingId);
                        handler.postDelayed(new Runnable() {
                            private final long pendingId = volumeDownButtonPendingId;

                            @Override
                            public void run() {
                                synchronized (ButtonCaptureService.this) {
                                    if (pendingId == volumeDownButtonPendingId) {
                                        volumeDownButtonPressed = false;
                                        Log.d(TAG, "volumeDownButtonPressed=false");
                                        if (!volumeUpButtonPressed) {
                                            bothActivated = false;
                                        }
                                    }
                                }
                            }
                        }, ButtonCapture.switchTime);
                        break;
                    }
                }
                break;
            }
        }

        if (event.getAction() == KeyEvent.ACTION_DOWN && (volumeUpButtonPressed || volumeDownButtonPressed)) {
            startScreenWatch();
        }

        if (volumeUpButtonPressed && volumeDownButtonPressed && !bothActivated) {
            bothActivated = true;
            final long id = ++bothActivatedId;
            final Handler handler = new Handler(Looper.getMainLooper());
            handler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    // Not for a press that was let go in the meantime, even if the buttons are down again
                    // by now: that press has a timer of its own
                    if (bothActivated && id == bothActivatedId && !screenWentOff()) {
                        onBothVolumeKeysPressed();
                    }
                }
            }, ButtonCapture.holdTime);
        }
        if (!volumeUpButtonPressed && !volumeDownButtonPressed) {
            bothActivated = false;
        }

        boolean skip = false;
        if (ButtonCapture.skipFirstPressTime > 0 && ButtonCapture.isServiceEnabled && event.getAction() == KeyEvent.ACTION_DOWN && (volumeUpButtonPressed || volumeDownButtonPressed)) {
            if (event.getDownTime() - lastPressTime > ButtonCapture.skipFirstPressTime || bothActivated) {
                skip = true;
            }
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP) {
            skip = onVolumeUpKey(event, skip);
        } else if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN && event.getAction() == KeyEvent.ACTION_DOWN && ButtonCapture.isServiceEnabled) {
            // The press belongs to the two-button trigger now
            stopVolumeUpHold();
        }
        lastPressTime = event.getEventTime();
        if (skip) {
            return true;
        }
        return super.onKeyEvent(event);
    }

    /**
     * Volume Up alone: starts the hold timer when the key goes down and stops it when the key goes up.
     *
     * @param skip what the first-press rule of the two-button trigger says about this event
     * @return true to keep the event from the system
     */
    private boolean onVolumeUpKey(KeyEvent event, boolean skip) {
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            // A device whose driver repeats a held key sends more DOWNs with no UP between them. They
            // belong to the press that is going on and must not start its timer again: it would never run
            // out. Android 14 gives such repeats the down time of the first DOWN, Android 13 gives each a
            // down time of its own, so those are told by their pace. A DOWN that is neither is a new
            // press, whose predecessor never reported its release.
            boolean repeat = volumeUpDown && (event.getDownTime() == volumeUpDownTime
                    || event.getEventTime() - volumeUpLastDownEventTime <= VOLUME_UP_REPEAT_GAP);
            volumeUpDown = true;
            volumeUpDownTime = event.getDownTime();
            volumeUpLastDownEventTime = event.getEventTime();
            if (!ButtonCapture.volumeUpEnabled) {
                volumeUpSkipped = false;
                return skip;
            }
            if (repeat) {
                // The repeats go the way of the first DOWN
                return skip || volumeUpSkipped;
            }
            // As with the two buttons, the first press after a pause changes no volume, so a hold starts
            // the intent without turning the volume up on the way
            if (ButtonCapture.skipFirstPressTime > 0 && event.getDownTime() - lastPressTime > ButtonCapture.skipFirstPressTime) {
                skip = true;
            }
            volumeUpSkipped = skip;
            if (!(ButtonCapture.isServiceEnabled && volumeDownButtonPressed)) {
                startVolumeUpHold();
            }
            return skip;
        }
        if (event.getAction() == KeyEvent.ACTION_UP) {
            volumeUpDown = false;
            stopVolumeUpHold();
            if (volumeUpSkipped) {
                volumeUpSkipped = false;
                return true;
            }
        }
        return skip;
    }

    private void startVolumeUpHold() {
        volumeUpHoldHandler.removeCallbacks(volumeUpHoldRunnable);
        volumeUpHoldHandler.postDelayed(volumeUpHoldRunnable, ButtonCapture.volumeUpHoldTime);
        volumeUpHoldPending = true;
        // The timer counts uptime, which stands still while the device sleeps, and a device that is dozing
        // (a lock screen on an always-on display) can go back to sleep between the DOWN and the UP of a key
        try {
            if (volumeUpHoldWakeLock == null) {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                volumeUpHoldWakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ButtonCapture:volumeUpHold");
                volumeUpHoldWakeLock.setReferenceCounted(false);
            }
            volumeUpHoldWakeLock.acquire(ButtonCapture.volumeUpHoldTime + 3000L);
        } catch (Exception e) {
            // No WAKE_LOCK permission: the timer still runs while the device is awake
            Log.w(TAG, "No wake lock for the Volume Up hold: " + e);
        }
    }

    private void stopVolumeUpHold() {
        if (volumeUpHoldPending) {
            volumeUpHoldPending = false;
            volumeUpHoldHandler.removeCallbacks(volumeUpHoldRunnable);
            try {
                if (volumeUpHoldWakeLock != null && volumeUpHoldWakeLock.isHeld()) {
                    volumeUpHoldWakeLock.release();
                }
            } catch (Exception e) {
                // Ignore
            }
        }
    }

    private void onVolumeUpHeld() {
        // The wake lock is left to time out, some seconds after the intent has started
        volumeUpHoldPending = false;
        if (volumeUpDown && !screenWentOff()) {
            Log.i(TAG, "onVolumeUpHeld: VOLUME UP HELD");
            ButtonCapture.volumeUpHeld(getApplicationContext());
        }
    }

    private boolean isInteractive() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            return pm.isInteractive();
        } catch (Exception e) {
            return true;
        }
    }

    private void startScreenWatch() {
        if (!screenWatchRunning) {
            screenWatchRunning = true;
            screenWasOn = isInteractive();
            screenWatchHandler.postDelayed(screenWatchRunnable, SCREEN_WATCH_INTERVAL);
        }
    }

    /**
     * True when the screen was on while a volume button was down and is off now. The release of the
     * button may have been missed then, so the press cannot be trusted to be still going on.
     */
    private boolean screenWentOff() {
        if (isInteractive()) {
            screenWasOn = true;
            return false;
        }
        return screenWasOn;
    }

    /**
     * True when a button counts as pressed although its last DOWN is so long ago that its release must
     * have been missed.
     */
    private boolean stalePress() {
        long limit = STALE_PRESS_TIME + ButtonCapture.holdTime + ButtonCapture.volumeUpHoldTime;
        long now = SystemClock.uptimeMillis();
        return ((volumeUpButtonPressed || volumeUpDown) && now - volumeUpLastDownEventTime > limit)
                || (volumeDownButtonPressed && now - volumeDownLastDownEventTime > limit);
    }

    private void forgetButtons() {
        volumeUpButtonPressed = false;
        volumeDownButtonPressed = false;
        bothActivated = false;
        stopVolumeUpHold();
        volumeUpDown = false;
        volumeUpSkipped = false;
    }

    private void onBothVolumeKeysPressed() {
        Log.i(TAG, "onBothVolumeKeysPressed: BOTH BUTTONS PRESSED");
		ButtonCapture.twoButtonsPressed(getApplicationContext());
    }
}