package com.asser.launcher.util;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Probes ONLY genuine TV input-selector activities (no blind launch of com.cvte.tv.media).
 * On CVTE_MSD338, HDMI/AV/ATV switching is controlled by the physical JAC remote SOURCE button.
 */
public final class InputsHelper {
    private static final String[] GENUINE_SOURCE_ACTIONS = {
            "com.cvte.tv.intent.ACTION_SOURCE",
            "com.cvte.intent.action.SWITCH_SOURCE",
            "com.cvte.tv.api.START_SOURCE",
            "com.mstar.android.intent.action.INPUT_SOURCE",
            "android.media.tv.action.SETUP_INPUTS",
            "android.settings.TV_INPUT_SETTINGS"
    };

    private InputsHelper() {
    }

    public static final class Result {
        public final boolean launched;
        public final String detail;

        public Result(boolean launched, String detail) {
            this.launched = launched;
            this.detail = detail;
        }
    }

    public static Result tryOpenTvInputs(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        for (String action : GENUINE_SOURCE_ACTIONS) {
            try {
                Intent i = new Intent(action);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (pm.resolveActivity(i, 0) != null) {
                    ctx.startActivity(i);
                    DiagnosticLogger.log("INPUTS", "Launched input selector: " + action);
                    return new Result(true, "تم فتح مداخل التلفاز (" + action + ")");
                }
            } catch (Exception e) {
                DiagnosticLogger.log("INPUTS", "Input action failed " + action + ": " + e.getMessage());
            }
        }
        DiagnosticLogger.log("INPUTS", "No genuine input selector found; JAC physical SOURCE button handles HDMI/AV/ATV.");
        return new Result(false, "لا توجد واجهة مداخل برمجية على CVTE_MSD338.");
    }

    public static boolean openSettingsSafe(Context ctx, String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            DiagnosticLogger.log("INPUTS", "Opened settings: " + action);
            return true;
        } catch (Exception e) {
            DiagnosticLogger.log("INPUTS", "Settings fallback failed " + action + ": " + e.getMessage());
            if (!Settings.ACTION_SETTINGS.equals(action)) {
                try {
                    Intent fallback = new Intent(Settings.ACTION_SETTINGS);
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(fallback);
                    return true;
                } catch (Exception ignored) {
                }
            }
            return false;
        }
    }
}
