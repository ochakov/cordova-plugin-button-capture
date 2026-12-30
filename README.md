# cordova-plugin-button-capture
Capture the volume buttons in an accessibility service

Use this plugin to create an Android accessibility service to open your application and call for action when both volume buttons are pressed, or when the Volume Up button alone is held.
Volume buttons can be pressed outside the application, anywhere, anytime.

This plugin requires accessibility service to be enabled. Service name and description can be set by plugin variables.
The service does nothing until it is given the intent name that will be sent when the buttons are pressed (`enableService`, `enableVolumeUp`).
The settings are stored on the device, so the service goes on working when the application is closed and after the device is restarted, until it is turned off (`disableService`, `disableVolumeUp`).

<i>In order to call for action, use custom url scheme plugin https://github.com/EddyVerbruggen/Custom-URL-scheme</i>

<b>INSTALLATION</b>

In your config.xml add
```
    <plugin name="cordova-plugin-button-capture" spec="https://github.com/ochakov/cordova-plugin-button-capture.git">
        <variable name="SERVICE_NAME" value="My volume buttons service" />
        <variable name="SERVICE_DESC" value="Capture the volume buttons to generate panic alert" />
    </plugin>
```

<b>USAGE</b>

Every function takes a success and an error callback as its last two arguments. Both are optional.

```javascript
cordova.plugins.ButtonCapture.isServiceEnabled(function(success) {
   console.log("Service enabled")
}, function(error) {
   console.log("Open accessibility settings to enable the service")
});

// Start listening for both volume buttons and trigger a custom url intent when pressed
cordova.plugins.ButtonCapture.enableService("mycustomurl://detected");

// Stop listening for both volume buttons
cordova.plugins.ButtonCapture.disableService();

// Open accessibility settings page to enable the service
cordova.plugins.ButtonCapture.openAccessibilitySettings();

// Set the required time in msec to hold volume buttons before triggering the intent
// For devices where both buttons cannot be pressed simultaneously, the last button must be held instead.
// Default 0 msec (instantly, no hold needed)
cordova.plugins.ButtonCapture.setHoldTime(holdTime);

// Set the required time in msec between pressing volume up and down buttons separately.
// Useful for devices where both buttons cannot be pressed simultaneously.
// In this case, it is possible to press one button and then the other, within buttonSwitchTime.
// Default 300 msec
cordova.plugins.ButtonCapture.setButtonSwitchTime(buttonSwitchTime);

// Set the time in msec the device will vibrate when triggering the intent
// Default 100 msec
cordova.plugins.ButtonCapture.setVibrateTime(vibrateTime);

// Set the time in msec the device will vibrate when triggering the intent and the screen is off
// Some devices support capturing buttons when the screen is off and the device is locked
// Default 1000 msec
cordova.plugins.ButtonCapture.setScreenOffVibrateTime(vibrateTime);

// Set the time in msec to skip the first volume button press
// Used to prevent volume changing when trying to press both buttons
// The first button press will be skipped and further presses within this time will be accepted
// Default 5000 msec
cordova.plugins.ButtonCapture.setSkipFirstPressTime(skipFirstPressTime);
```

<b>VOLUME UP ALONE</b> (since 1.1.0)

```javascript
// Start listening for the Volume Up button alone and trigger a custom url intent when it is held for holdTime msec.
// holdTime is optional. Default 2000 msec
cordova.plugins.ButtonCapture.enableVolumeUp("mycustomurl://detected?volumeup", holdTime);

// Stop listening for the Volume Up button alone
cordova.plugins.ButtonCapture.disableVolumeUp();

// Older versions of the plugin do not have these functions
if (typeof cordova.plugins.ButtonCapture.enableVolumeUp === "function") {
   // ...
}
```

- This is a trigger of its own, with its own intent. It works with and without `enableService`, and each of the two is turned off by its own function: `disableService` leaves the Volume Up trigger on, `disableVolumeUp` leaves the two-button trigger on.
- The intent starts once, when the button has been down for `holdTime`. A shorter press starts nothing.
- As with both buttons, the first press of Volume Up after `skipFirstPressTime` without a button press is not passed to the system. It changes no volume and shows no volume panel, so holding the button starts the intent silently. A press that follows another one within that time changes the volume as usual, and when it is held the volume goes up while the intent still starts after `holdTime`. With `setSkipFirstPressTime(0)` every press is passed to the system.
- When both triggers are enabled, pressing Volume Down while Volume Up is held turns the press into a two-button press: the Volume Up intent is not started.
- `vibrateTime` and `screenOffVibrateTime` apply to this trigger too.

<b>NOTES</b>

- Android passes the volume buttons to the service while the screen is on, also on the lock screen. With the screen off only some devices do.
- If the screen goes off while a button is down, the press is dropped and starts nothing: the system would not report the release of the button any more.
- Android does not report the release of a volume button either when the power button is pressed while the volume button is down. On newer Android versions (seen from Android 13 on) the power button turns the screen off, which drops the press. On older ones (seen on Android 9) the screen stays on, and the service cannot tell such a press from a button that is still held: a Volume Up press of that kind starts the Volume Up intent when its hold time is over, and until the button is forgotten a press of Volume Down counts as both buttons.
- A button is forgotten when it has been down for 10 seconds longer than the two hold times together (15 seconds with a `holdTime` of 3000 and a Volume Up hold time of 2000), whether its release was missed or it really is still held. Where the repeats of a held button reach the service (a device that sends them, on Android 13 or 14; Android 16 does not pass them on), a button that is held is not forgotten.
- After a restart of a device that has a screen lock, Android starts the service only when the device has been unlocked for the first time.
- A page that also listens to Cordova's `volumeupbutton` or `volumedownbutton` event can still get that event for a press that started the intent, for example when the press followed another one.
