package com.ochakov.plugins;

import static android.content.Context.DISPLAY_SERVICE;
import static android.content.Context.MODE_PRIVATE;
import static android.content.Intent.FLAG_ACTIVITY_NEW_TASK;
import static android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP;
import static android.content.Intent.FLAG_FROM_BACKGROUND;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;
import android.view.accessibility.AccessibilityManager;

import org.apache.cordova.CallbackContext;
import org.apache.cordova.CordovaPlugin;
import org.json.JSONArray;
import org.json.JSONException;

import java.util.List;

public class ButtonCapture extends CordovaPlugin {

    private static final String TAG = "ButtonCapture";

    // The settings are written on the thread of the plugin and read by the service on the main thread
    protected static volatile int holdTime = 0;
    protected static volatile int switchTime = 300;
    protected static volatile int vibrateTime = 100;
    protected static volatile int screenOffVibrateTime = 1000;
    protected static volatile int skipFirstPressTime = 5000;
    protected static volatile boolean isServiceEnabled = false;
	private static volatile String intentName = null;

    // Volume Up alone, held for volumeUpHoldTime: a second trigger, with an intent of its own
    protected static final int DEFAULT_VOLUME_UP_HOLD_TIME = 2000;
    protected static volatile boolean volumeUpEnabled = false;
    protected static volatile int volumeUpHoldTime = DEFAULT_VOLUME_UP_HOLD_TIME;
    private static volatile String volumeUpIntentName = null;

    @Override
    protected void pluginInitialize() {
        loadSettings(this.cordova.getContext());
    }

    public static void loadSettings(Context context) {
        SharedPreferences sharedPreferences = context.getSharedPreferences("settings", MODE_PRIVATE);
        intentName = sharedPreferences.getString("intentName", intentName);
        isServiceEnabled = sharedPreferences.getBoolean("isServiceEnabled", isServiceEnabled);
        holdTime = sharedPreferences.getInt("holdTime", holdTime);
        switchTime = sharedPreferences.getInt("switchTime", switchTime);
        vibrateTime = sharedPreferences.getInt("vibrateTime", vibrateTime);
        screenOffVibrateTime = sharedPreferences.getInt("screenOffVibrateTime", screenOffVibrateTime);
        skipFirstPressTime = sharedPreferences.getInt("skipFirstPressTime", skipFirstPressTime);
        volumeUpIntentName = sharedPreferences.getString("volumeUpIntentName", volumeUpIntentName);
        volumeUpEnabled = sharedPreferences.getBoolean("volumeUpEnabled", volumeUpEnabled);
        volumeUpHoldTime = sharedPreferences.getInt("volumeUpHoldTime", volumeUpHoldTime);
    }

    public static void volumeDownButtonPressed(Context context) {
    }

    public static void volumeUpButtonPressed(Context context) {
    }

    public static void twoButtonsPressed(Context context) {
        String name = intentName;
        if (isServiceEnabled && name != null) {
            vibrate(context);
            startIntent(context, name);
        }
    }

    public static void volumeUpHeld(Context context) {
        String name = volumeUpIntentName;
        if (volumeUpEnabled && name != null) {
            vibrate(context);
            startIntent(context, name);
        }
    }

    private static void startIntent(Context context, String name) {
        Uri uri = Uri.parse(name);
        Intent intent = new Intent(Intent.ACTION_VIEW, uri);
        // The context is not an activity, so the start needs FLAG_ACTIVITY_NEW_TASK. It used to get it under
        // the name of FLAG_RECEIVER_FOREGROUND, a flag for broadcasts that happens to have the same value.
        intent.setFlags(FLAG_ACTIVITY_SINGLE_TOP | FLAG_FROM_BACKGROUND | FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "The intent did not start: " + name, e);
        }
    }

    private static void vibrate(Context context) {
        // The vibration only confirms the press, so it must never keep the intent from starting
        try {
            if (vibrateTime > 0) {
                Vibrator v = (Vibrator) context.getSystemService(context.VIBRATOR_SERVICE);

                int time = vibrateTime;
                try {
                    PowerManager pm = (PowerManager) context.getSystemService(context.POWER_SERVICE);
                    if (!pm.isInteractive()) {
                        time = screenOffVibrateTime;
                    }
                } catch (Exception e) {
                    // Ignore
                }

                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                    v.vibrate(time);
                } else {
                    v.vibrate(VibrationEffect.createOneShot(time, VibrationEffect.DEFAULT_AMPLITUDE));
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "No vibration: " + e);
        }
    }

    @Override
    public boolean execute(String action, JSONArray args, CallbackContext callbackContext) throws JSONException {
        final Context context = this.cordova.getActivity().getApplicationContext();

        if (action.equals("isServiceEnabled")) {
            if (isAccessibilityServiceEnabled(context)) {
                // service can be activated
                callbackContext.success();
            } else {
                // service can NOT be activated
                callbackContext.error("");
            }
            return true;
        }
        if (action.equals("enableService")) {
			isServiceEnabled = true;
			intentName = args.getString(0);
            saveSettings(context);
            callbackContext.success();
            return true;
		}
        if (action.equals("disableService")) {
			isServiceEnabled = false;
            saveSettings(context);
            callbackContext.success();
            return true;
		}
        if (action.equals("openAccessibilitySettings")) {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            this.cordova.getActivity().startActivity(intent);
            callbackContext.success();
            return true;
        }
        if (action.equals("setHoldTime")) {
            holdTime = args.getInt(0);
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        if (action.equals("setButtonSwitchTime")) {
            switchTime = args.getInt(0);
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        if (action.equals("setVibrateTime")) {
            vibrateTime = args.getInt(0);
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        if (action.equals("setScreenOffVibrateTime")) {
            screenOffVibrateTime = args.getInt(0);
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        if (action.equals("setSkipFirstPressTime")) {
            skipFirstPressTime = args.getInt(0);
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        if (action.equals("enableVolumeUp")) {
            String name = args.isNull(0) ? "" : args.getString(0).trim();
            if (name.length() == 0) {
                callbackContext.error("The intent is missing");
                return true;
            }
            // No hold time, or one that is not a positive number, means the default: a hold time of 0 would
            // start the intent on every press of the button
            int time = args.optInt(1, 0);
            volumeUpIntentName = name;
            volumeUpHoldTime = time > 0 ? time : DEFAULT_VOLUME_UP_HOLD_TIME;
            volumeUpEnabled = true;
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        if (action.equals("disableVolumeUp")) {
            volumeUpEnabled = false;
            saveSettings(context);
            callbackContext.success();
            return true;
        }
        return false;
    }

    private void saveSettings(Context context) {
        SharedPreferences sharedPreferences = context.getSharedPreferences("settings", MODE_PRIVATE);
        SharedPreferences.Editor editor = sharedPreferences.edit();

        // Save the settings to the shared preferences
        editor.putString("intentName", intentName);
        editor.putBoolean("isServiceEnabled", isServiceEnabled);
        editor.putInt("holdTime", holdTime);
        editor.putInt("switchTime", switchTime);
        editor.putInt("vibrateTime", vibrateTime);
        editor.putInt("screenOffVibrateTime", screenOffVibrateTime);
        editor.putInt("skipFirstPressTime", skipFirstPressTime);
        editor.putString("volumeUpIntentName", volumeUpIntentName);
        editor.putBoolean("volumeUpEnabled", volumeUpEnabled);
        editor.putInt("volumeUpHoldTime", volumeUpHoldTime);
        editor.apply();
    }

    private Boolean isAccessibilityServiceEnabled(Context context) {
        AccessibilityManager am = (AccessibilityManager) context.getSystemService(Context.ACCESSIBILITY_SERVICE);
        List<AccessibilityServiceInfo> enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);

        for (AccessibilityServiceInfo enabledService : enabledServices) {
            ServiceInfo enabledServiceInfo = enabledService.getResolveInfo().serviceInfo;
            if (enabledServiceInfo.packageName.equals(context.getPackageName()) && enabledServiceInfo.name.equals(ButtonCaptureService.class.getName()))
                return true;
        }
        return false;
    }
}