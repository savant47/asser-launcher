package com.asser.launcher.receiver;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import com.asser.launcher.cleaner.BackgroundBlockerAndCleaner;
import com.asser.launcher.clock.FloatingClockService;
import com.asser.launcher.lan.LanReceiverService;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.NetUtil;
import com.asser.launcher.util.Prefs;

/**
 * Starts Floating Clock, LAN Receiver, and initial RAM/stock-launcher cleanup on TV boot or package update.
 */
public final class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(final Context context, Intent intent) {
        NetUtil.preferIpv4();
        String action = intent != null ? intent.getAction() : "";
        DiagnosticLogger.log("BOOT", "Received " + action);
        final Prefs prefs = Prefs.get(context);
        if (prefs.isClockEnabled()) {
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
                FloatingClockService.reassert(context);
            } else {
                FloatingClockService.startOrStop(context, true);
            }
        }
        if (prefs.isLanEnabled()) {
            LanReceiverService.startOrStop(context, true);
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                BackgroundBlockerAndCleaner.cleanBackgroundProcesses(context.getApplicationContext());
            }
        }, "AsserBootClean").start();
    }
}
