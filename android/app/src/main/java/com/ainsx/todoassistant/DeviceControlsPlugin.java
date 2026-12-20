package com.ainsx.todoassistant;

import android.app.admin.DevicePolicyManager;
import android.bluetooth.BluetoothAdapter;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.provider.Settings;
import android.view.WindowManager;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;
import com.getcapacitor.annotation.Permission;
import com.getcapacitor.annotation.PermissionCallback;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// Quick-control replacements for the Wi-Fi / flashlight / brightness /
// airplane mode / Bluetooth toggles that live in the system quick-settings
// shade, since kiosk mode blocks that shade from ever opening.
@CapacitorPlugin(
    name = "DeviceControls",
    permissions = {
        @Permission(alias = "location", strings = { android.Manifest.permission.ACCESS_FINE_LOCATION })
    }
)
public class DeviceControlsPlugin extends Plugin {

    private String torchCameraId;
    private boolean torchOn = false;

    private String findTorchCameraId() throws CameraAccessException {
        CameraManager cm = (CameraManager) getContext().getSystemService(Context.CAMERA_SERVICE);
        for (String id : cm.getCameraIdList()) {
            Boolean hasFlash = cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
            if (hasFlash != null && hasFlash) return id;
        }
        return null;
    }

    @PluginMethod
    public void getWifiEnabled(PluginCall call) {
        WifiManager wm = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        JSObject ret = new JSObject();
        ret.put("enabled", wm != null && wm.isWifiEnabled());
        call.resolve(ret);
    }

    @PluginMethod
    public void setWifiEnabled(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", true);
        WifiManager wm = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        boolean ok = false;
        try {
            if (wm != null) ok = wm.setWifiEnabled(enabled);
        } catch (Exception e) { /* some OEM builds restrict this; best-effort */ }
        JSObject ret = new JSObject();
        ret.put("ok", ok);
        call.resolve(ret);
    }

    @PluginMethod
    public void toggleTorch(PluginCall call) {
        try {
            CameraManager cm = (CameraManager) getContext().getSystemService(Context.CAMERA_SERVICE);
            if (torchCameraId == null) torchCameraId = findTorchCameraId();
            if (torchCameraId != null) {
                torchOn = !torchOn;
                cm.setTorchMode(torchCameraId, torchOn);
            }
        } catch (Exception e) {
            torchOn = false;
        }
        JSObject ret = new JSObject();
        ret.put("on", torchOn);
        call.resolve(ret);
    }

    @PluginMethod
    public void setBrightness(PluginCall call) {
        float value = call.getDouble("value", 0.5).floatValue();
        getActivity().runOnUiThread(() -> {
            WindowManager.LayoutParams params = getActivity().getWindow().getAttributes();
            params.screenBrightness = Math.max(0.01f, Math.min(1f, value));
            getActivity().getWindow().setAttributes(params);
        });
        call.resolve();
    }

    // Airplane mode: Device Owner apps are allowed to flip this one global
    // setting directly (no system-settings UI needed), unlike most others.
    @PluginMethod
    public void getAirplaneModeEnabled(PluginCall call) {
        boolean on = Settings.Global.getInt(getContext().getContentResolver(), Settings.Global.AIRPLANE_MODE_ON, 0) != 0;
        JSObject ret = new JSObject();
        ret.put("enabled", on);
        call.resolve(ret);
    }

    @PluginMethod
    public void setAirplaneModeEnabled(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", true);
        boolean ok = false;
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getContext().getSystemService(Context.DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(getContext(), AdminReceiver.class);
            if (dpm != null && dpm.isDeviceOwnerApp(getContext().getPackageName())) {
                dpm.setGlobalSetting(admin, Settings.Global.AIRPLANE_MODE_ON, enabled ? "1" : "0");
                Intent intent = new Intent(Intent.ACTION_AIRPLANE_MODE_CHANGED);
                intent.putExtra("state", enabled);
                getContext().sendBroadcast(intent);
                ok = true;
            }
        } catch (Exception e) { /* not device owner; best-effort */ }
        JSObject ret = new JSObject();
        ret.put("ok", ok);
        call.resolve(ret);
    }

    @PluginMethod
    public void getBluetoothEnabled(PluginCall call) {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        JSObject ret = new JSObject();
        ret.put("enabled", adapter != null && adapter.isEnabled());
        call.resolve(ret);
    }

    @PluginMethod
    public void setBluetoothEnabled(PluginCall call) {
        boolean enabled = call.getBoolean("enabled", true);
        boolean ok = false;
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter != null) {
                ok = enabled ? adapter.enable() : adapter.disable();
            }
        } catch (Exception e) { /* best-effort */ }
        JSObject ret = new JSObject();
        ret.put("ok", ok);
        call.resolve(ret);
    }

    // Wi-Fi scanning needs location permission on this Android version to
    // see SSIDs in scan results, even though it's only ever used locally.
    @PluginMethod
    public void scanWifiNetworks(PluginCall call) {
        if (getPermissionState("location") != com.getcapacitor.PermissionState.GRANTED) {
            requestPermissionForAlias("location", call, "scanWifiCallback");
            return;
        }
        doScanWifi(call);
    }

    @PermissionCallback
    private void scanWifiCallback(PluginCall call) {
        if (getPermissionState("location") == com.getcapacitor.PermissionState.GRANTED) {
            doScanWifi(call);
        } else {
            call.reject("Location permission is needed to see Wi-Fi network names.");
        }
    }

    private void doScanWifi(PluginCall call) {
        try {
            WifiManager wm = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) { call.reject("Wi-Fi unavailable"); return; }
            wm.startScan();
            List<ScanResult> results = wm.getScanResults();
            Map<String, ScanResult> bestBySsid = new LinkedHashMap<>();
            for (ScanResult r : results) {
                if (r.SSID == null || r.SSID.isEmpty()) continue;
                ScanResult existing = bestBySsid.get(r.SSID);
                if (existing == null || r.level > existing.level) bestBySsid.put(r.SSID, r);
            }
            JSArray arr = new JSArray();
            for (ScanResult r : bestBySsid.values()) {
                JSObject net = new JSObject();
                net.put("ssid", r.SSID);
                net.put("level", r.level);
                boolean secured = r.capabilities != null && (r.capabilities.contains("WPA") || r.capabilities.contains("WEP") || r.capabilities.contains("PSK") || r.capabilities.contains("EAP"));
                net.put("secured", secured);
                arr.put(net);
            }
            JSObject ret = new JSObject();
            ret.put("networks", arr);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Scan failed: " + e.getMessage());
        }
    }

    @PluginMethod
    public void connectWifi(PluginCall call) {
        String ssid = call.getString("ssid");
        String password = call.getString("password", "");
        if (ssid == null || ssid.isEmpty()) { call.reject("Missing ssid"); return; }
        try {
            WifiManager wm = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) { call.reject("Wi-Fi unavailable"); return; }
            WifiConfiguration config = new WifiConfiguration();
            config.SSID = "\"" + ssid + "\"";
            if (password == null || password.isEmpty()) {
                config.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else {
                config.preSharedKey = "\"" + password + "\"";
            }
            int netId = wm.addNetwork(config);
            if (netId == -1) { call.reject("Could not add network (bad password or SSID?)"); return; }
            wm.disconnect();
            wm.enableNetwork(netId, true);
            wm.reconnect();
            JSObject ret = new JSObject();
            ret.put("ok", true);
            call.resolve(ret);
        } catch (Exception e) {
            call.reject("Connect failed: " + e.getMessage());
        }
    }
}
