package com.sparky.island;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.provider.Settings;

/** Restarts the island after reboot only if overlay permission is still granted. */
public final class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())
                && Settings.canDrawOverlays(context)
                && new Prefs(context).islandEnabled()) {
            context.startForegroundService(new Intent(context, IslandService.class)
                    .setAction(IslandService.ACTION_START));
        }
    }
}
