package com.ainsx.todoassistant;

import android.app.admin.DeviceAdminReceiver;

// Exists only so this app can be made Device Owner (adb: dpm set-device-owner),
// which unlocks Lock Task (kiosk) mode — no policies are actively enforced here.
public class AdminReceiver extends DeviceAdminReceiver {
}
