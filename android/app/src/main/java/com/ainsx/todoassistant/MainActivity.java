package com.ainsx.todoassistant;

import android.app.ActivityManager;
import android.app.admin.DevicePolicyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;

import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {

    private BroadcastReceiver screenOnReceiver;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(LocalLlmPlugin.class);
        registerPlugin(KioskPlugin.class);
        registerPlugin(DeviceControlsPlugin.class);
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        hideSystemBars();
        tryPinScreen();

        // A swipe-up peek at the nav bar fires this listener the instant it
        // (or the status bar) reappears, so it snaps back immediately
        // instead of waiting for IMMERSIVE_STICKY's own timeout — that
        // timeout was leaving a blank gap briefly visible.
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(visibility -> {
            if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
                hideSystemBars();
            }
        });

        // With the system keyguard disabled (see tryPinScreen), the screen
        // waking up would otherwise go straight back into the app with no
        // lock step at all, so this tells the web app to show its own
        // custom unlock overlay every time the screen turns on.
        screenOnReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                KioskPlugin.notifyScreenOn();
            }
        };
        registerReceiver(screenOnReceiver, new IntentFilter(Intent.ACTION_SCREEN_ON));
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (screenOnReceiver != null) {
            try { unregisterReceiver(screenOnReceiver); } catch (Exception e) { /* already gone */ }
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            getWindow().setStatusBarColor(Color.BLACK);
            getWindow().setNavigationBarColor(Color.BLACK);
            hideSystemBars();
        }
    }

    // Hides the status bar (top "system tray") and the Samsung navigation bar,
    // and keeps them hidden even if the user swipes to peek at them.
    private void hideSystemBars() {
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        View decorView = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY;
        decorView.setSystemUiVisibility(flags);
    }

    // Locks the app into the foreground via Android's Device Owner + Lock
    // Task (kiosk) mode, which also disables the notification shade swipe —
    // only available once this app has been made Device Owner (adb: dpm
    // set-device-owner .AdminReceiver), which requires no accounts on the
    // device. If that hasn't been done, this is a harmless no-op and the
    // app runs normally, just without the shade blocked.
    private void tryPinScreen() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, AdminReceiver.class);
            if (dpm == null || !dpm.isDeviceOwnerApp(getPackageName())) return;
            dpm.setLockTaskPackages(admin, new String[]{ getPackageName() });
            // Disables Android's own lock screen entirely; the web app shows
            // its own custom unlock overlay on screen-on instead (see
            // screenOnReceiver), so there's no separate system PIN/pattern
            // step layered underneath it.
            dpm.setKeyguardDisabled(admin, true);
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && am.getLockTaskModeState() == ActivityManager.LOCK_TASK_MODE_NONE) {
                startLockTask();
            }
        } catch (Exception e) {
            // Not Device Owner yet, or lock task unavailable; app still
            // works normally, just without the kiosk lock until enabled.
        }
    }

    public boolean isKioskActive() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            return am != null && am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE;
        } catch (Exception e) {
            return false;
        }
    }

    // Lock Task mode blocks launching any app outside its whitelist (even via
    // adb), so reaching the keyboard's own settings screen needs this app
    // (as Device Owner) to briefly add it to that whitelist. tryPinScreen()
    // resets the whitelist back to just this app the next time this app is
    // created, so the extra access doesn't linger.
    public void openKeyboardSettings() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, AdminReceiver.class);
            String keyboardPkg = "com.menny.android.anysoftkeyboard";
            if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
                dpm.setLockTaskPackages(admin, new String[]{ getPackageName(), keyboardPkg });
            }
            Intent intent = new Intent();
            intent.setClassName(keyboardPkg, "com.menny.android.anysoftkeyboard.LauncherSettingsActivity");
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            // Best-effort; keyboard app may not be installed.
        }
    }

    // Same temporary-whitelist trick as openKeyboardSettings(), but for the
    // system Settings app's Sound screen (e.g. to turn off "Touch sounds",
    // the global key-click sound that applies no matter which keyboard
    // is active).
    public void openSoundSettings() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, AdminReceiver.class);
            String settingsPkg = "com.android.settings";
            if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
                dpm.setLockTaskPackages(admin, new String[]{ getPackageName(), settingsPkg });
            }
            Intent intent = new Intent(android.provider.Settings.ACTION_SOUND_SETTINGS);
            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception e) {
            // Best-effort.
        }
    }

    // Reachable from Settings so kiosk mode can be undone without a factory
    // reset: stops the lock and fully removes Device Owner status, both
    // standard, supported operations the app can perform on itself.
    public void disableKioskMode() {
        try {
            ActivityManager am = (ActivityManager) getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null && am.getLockTaskModeState() != ActivityManager.LOCK_TASK_MODE_NONE) {
                stopLockTask();
            }
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(Context.DEVICE_POLICY_SERVICE);
            if (dpm != null && dpm.isDeviceOwnerApp(getPackageName())) {
                ComponentName admin = new ComponentName(this, AdminReceiver.class);
                dpm.setKeyguardDisabled(admin, false);
                dpm.clearDeviceOwnerApp(getPackageName());
            }
        } catch (Exception e) {
            // Best-effort.
        }
    }
}
