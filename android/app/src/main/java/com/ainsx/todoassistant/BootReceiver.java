package com.ainsx.todoassistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

// Belt-and-suspenders: the app is already the default Home launcher, so
// Android starts it on boot on its own, but this guarantees a launch even if
// the launcher selection is ever reset (e.g. after certain firmware/package
// changes).
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Intent launch = new Intent(context, MainActivity.class);
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        context.startActivity(launch);
    }
}
