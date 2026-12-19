package com.asser.launcher.util;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Tries known CVTE / MStar / Android TV source-switcher intents with explicit logging
 * and safe fallback guidance for the physical JAC remote SOURCE button.
 */
public final class InputsHelper {
    private static final String[] SOURCE_ACTIONS = {
            "com.cvte.tv.intent.ACTION_SOURCE",
            "com.cvte.intent.action.SWITCH_SOURCE",
            "com.cvte.tv.api.START_SOURCE",
            "com.mstar.android.intent.action.INPUT_SOURCE",
            "android.media.tv.action.SETUP_INPUTS",
            "android.settings.TV_INPUT_SETTINGS"
    };

    private static final String[][] SOURCE_COMPONENTS = {
            {"com.mstar.tv.tvplayer.ui", "com.mstar.tv.tvplayer.ui.RootActivity"},
            {"com.mstar.tvsetting", "com.mstar.tvsetting.MainActivity"},
            {"com.cvte.tv.setting", "com.cvte.tv.setting.MainActivity"},
            {"com.cvte.settings", "com.cvte.settings.MainActivity"}
    };

    private static final String[] SOURCE_PACKAGES = {
            "com.mstar.tv.tvplayer.ui",
            "com.cvte.tv.setting",
            "com.mstar.tvsetting",
            "com.cvte.tv.media",
            "com.cvte.settings"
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

        for (String action : SOURCE_ACTIONS) {
            try {
                Intent i = new Intent(action);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (pm.resolveActivity(i, 0) != null) {
                    ctx.startActivity(i);
                    DiagnosticLogger.log("INPUTS", "Launched action: " + action);
                    return new Result(true, "تم فتح مداخل التلفاز (" + action + ")");
                }
            } catch (Exception e) {
                DiagnosticLogger.log("INPUTS", "Action failed " + action + ": " + e.getMessage());
            }
        }

        for (String[] comp : SOURCE_COMPONENTS) {
            try {
                Intent i = new Intent();
                i.setComponent(new ComponentName(comp[0], comp[1]));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (pm.resolveActivity(i, 0) != null) {
                    ctx.startActivity(i);
                    DiagnosticLogger.log("INPUTS", "Launched component: " + comp[0] + "/" + comp[1]);
                    return new Result(true, "تم فتح واجهة المداخل (" + comp[0] + ")");
                }
            } catch (Exception e) {
                DiagnosticLogger.log("INPUTS", "Component failed " + comp[0] + ": " + e.getMessage());
            }
        }

        for (String pkg : SOURCE_PACKAGES) {
            try {
                Intent i = pm.getLaunchIntentForPackage(pkg);
                if (i != null) {
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    DiagnosticLogger.log("INPUTS", "Launched package: " + pkg);
                    return new Result(true, "تم فتح " + pkg);
                }
            } catch (Exception e) {
                DiagnosticLogger.log("INPUTS", "Pkg failed " + pkg + ": " + e.getMessage());
            }
        }

        DiagnosticLogger.log("INPUTS", "No CVTE/MStar source intent resolved; user can use physical SOURCE button.");
        return new Result(false, "لم يُعثر على نافذة مداخل برمجية. استخدم زر SOURCE في ريموت JAC مباشرةً لتبديل HDMI/AV.");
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
