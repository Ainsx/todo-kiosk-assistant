package com.ainsx.todoassistant;

import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "Kiosk")
public class KioskPlugin extends Plugin {

    private static KioskPlugin instance;

    @Override
    public void load() {
        super.load();
        instance = this;
    }

    // Called from MainActivity's screen-on BroadcastReceiver so the web app
    // can show its own custom unlock overlay every time the screen wakes.
    public static void notifyScreenOn() {
        if (instance != null) {
            instance.notifyListeners("screenOn", new JSObject());
        }
    }

    @PluginMethod
    public void isActive(PluginCall call) {
        MainActivity activity = (MainActivity) getActivity();
        JSObject ret = new JSObject();
        ret.put("active", activity.isKioskActive());
        call.resolve(ret);
    }

    @PluginMethod
    public void disable(PluginCall call) {
        MainActivity activity = (MainActivity) getActivity();
        activity.disableKioskMode();
        call.resolve();
    }

    @PluginMethod
    public void openKeyboardSettings(PluginCall call) {
        MainActivity activity = (MainActivity) getActivity();
        activity.openKeyboardSettings();
        call.resolve();
    }

    @PluginMethod
    public void openSoundSettings(PluginCall call) {
        MainActivity activity = (MainActivity) getActivity();
        activity.openSoundSettings();
        call.resolve();
    }
}
