package com.asser.launcher.util;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * One-tap HDMI/AV/ATV source switcher & stock CVTE/MStar TV/Home launcher helper.
 * On CVTE_MSD338, source switching lives inside the stock CVTE TV player or stock CATEGORY_HOME launcher.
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

    private static final String[] STOCK_TV_PACKAGES = {
            "com.cvte.tv.tvplayer",
            "com.cvte.tv.tv",
            "com.cvte.tv.home",
            "com.cvte.tv.globalui",
            "com.cvte.tv.input",
            "com.cvte.tv.source",
            "com.mstar.tv.tvplayer.ui",
            "com.mstar.tv.home"
    };

    private static final String[] SKIP_CVTE_KEYWORDS = {
            "media",
            "provision",
            "updater",
            "ota",
            "factory",
            "setting",
            "service",
            "api",
            "store",
            "browser"
    };

    private InputsHelper() {
    }

    public static final class Result {
        public final boolean launched;
        public final String target;
        public final String detail;

        public Result(boolean launched, String detail) {
            this(launched, "", detail);
        }

        public Result(boolean launched, String target, String detail) {
            this.launched = launched;
            this.target = target != null ? target : "";
            this.detail = detail != null ? detail : "";
        }
    }

    /** Probes only genuine explicit TV input-selector actions. */
    public static Result tryOpenTvInputs(Context ctx) {
        PackageManager pm = ctx.getPackageManager();
        for (String action : GENUINE_SOURCE_ACTIONS) {
            try {
                Intent i = new Intent(action);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                if (pm.resolveActivity(i, 0) != null) {
                    ctx.startActivity(i);
                    DiagnosticLogger.log("INPUTS", "Launched input selector: " + action);
                    return new Result(true, action, "تم فتح مداخل التلفاز (" + action + ")");
                }
            } catch (Exception e) {
                DiagnosticLogger.log("INPUTS", "Input action failed " + action + ": " + e.getMessage());
            }
        }
        DiagnosticLogger.log("INPUTS", "No genuine input selector action resolved.");
        return new Result(false, "", "لا توجد واجهة مداخل برمجية مباشرة.");
    }

    /**
     * One-tap source/TV launch:
     * 1) Genuine source Intent action (if firmware exposes one)
     * 2) Known stock CVTE/MStar TV player / source / home package
     * 3) Discovered com.cvte.tv.* / com.mstar.tv.* launchable TV package (skipping com.cvte.tv.media, factory, etc.)
     * 4) Non-self CATEGORY_HOME activity via explicit ComponentName (avoids "Choose Home App" chooser)
     */
    public static Result tryOpenSourceOrStockTv(Context ctx) {
        Result direct = tryOpenTvInputs(ctx);
        if (direct.launched) {
            return direct;
        }

        PackageManager pm = ctx.getPackageManager();
        String selfPkg = ctx.getPackageName();

        // 2) Known prioritized stock TV/Home packages
        for (String pkg : STOCK_TV_PACKAGES) {
            if (selfPkg.equals(pkg)) {
                continue;
            }
            if (tryLaunchPackage(ctx, pm, pkg)) {
                DiagnosticLogger.log("SOURCE", "Launched known stock TV pkg: " + pkg);
                return new Result(true, pkg, "تم فتح السورس / التلفاز (" + pkg + ")");
            }
        }

        // 3) Scan installed com.cvte.tv.* / com.mstar.tv.* packages (preferring tvplayer/home/source/input)
        List<String> preferred = new ArrayList<String>();
        List<String> secondary = new ArrayList<String>();
        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            if (apps != null) {
                for (ApplicationInfo app : apps) {
                    String pkg = app.packageName;
                    if (pkg == null || selfPkg.equals(pkg)) {
                        continue;
                    }
                    String lower = pkg.toLowerCase(Locale.US);
                    if (!lower.startsWith("com.cvte.tv.") && !lower.startsWith("com.mstar.tv.")) {
                        continue;
                    }
                    if (containsSkipKeyword(lower)) {
                        continue;
                    }
                    if (pm.getLaunchIntentForPackage(pkg) == null) {
                        continue;
                    }
                    if (lower.contains("tvplayer") || lower.contains("home")
                            || lower.contains("source") || lower.contains("input")) {
                        preferred.add(pkg);
                    } else {
                        secondary.add(pkg);
                    }
                }
            }
        } catch (Exception e) {
            DiagnosticLogger.log("SOURCE", "Scan error: " + e.getMessage());
        }

        for (String pkg : preferred) {
            if (tryLaunchPackage(ctx, pm, pkg)) {
                DiagnosticLogger.log("SOURCE", "Launched detected CVTE/MStar TV pkg: " + pkg);
                return new Result(true, pkg, "تم فتح السورس / التلفاز (" + pkg + ")");
            }
        }

        // 4) Non-Asser CATEGORY_HOME activity via explicit ComponentName (bypasses Home chooser dialog)
        Result homeRes = tryLaunchStockHome(ctx, pm, selfPkg);
        if (homeRes.launched) {
            return homeRes;
        }

        // 5) Secondary com.cvte.tv.* / com.mstar.tv.* launchable package
        for (String pkg : secondary) {
            if (tryLaunchPackage(ctx, pm, pkg)) {
                DiagnosticLogger.log("SOURCE", "Launched secondary CVTE/MStar pkg: " + pkg);
                return new Result(true, pkg, "تم فتح تطبيق التلفاز (" + pkg + ")");
            }
        }

        DiagnosticLogger.log("SOURCE", "No stock CVTE TV or alternate HOME package found.");
        return new Result(false, "", "لم يتم العثور على تطبيق التلفاز/السورس الأصلي. استخدم زر SOURCE في ريموت JAC.");
    }

    private static Result tryLaunchStockHome(Context ctx, PackageManager pm, String selfPkg) {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = pm.queryIntentActivities(home, 0);
            if (list == null || list.isEmpty()) {
                return new Result(false, "", "");
            }
            ResolveInfo fallback = null;
            for (ResolveInfo ri : list) {
                if (ri == null || ri.activityInfo == null) {
                    continue;
                }
                String pkg = ri.activityInfo.packageName;
                String cls = ri.activityInfo.name;
                if (pkg == null || cls == null || selfPkg.equals(pkg) || "android".equals(pkg)) {
                    continue;
                }
                if (cls.contains("ResolverActivity")) {
                    continue;
                }
                String lower = pkg.toLowerCase(Locale.US);
                if (lower.startsWith("com.cvte.") || lower.startsWith("com.mstar.")) {
                    return startExplicitHome(ctx, pkg, cls);
                }
                if (fallback == null) {
                    fallback = ri;
                }
            }
            if (fallback != null && fallback.activityInfo != null) {
                return startExplicitHome(ctx, fallback.activityInfo.packageName, fallback.activityInfo.name);
            }
        } catch (Exception e) {
            DiagnosticLogger.log("SOURCE", "Stock home query failed: " + e.getMessage());
        }
        return new Result(false, "", "");
    }

    private static Result startExplicitHome(Context ctx, String pkg, String cls) {
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_HOME);
            launch.setClassName(pkg, cls);
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            ctx.startActivity(launch);
            DiagnosticLogger.log("SOURCE", "Launched stock HOME: " + pkg + "/" + cls);
            return new Result(true, pkg, "تم فتح اللانشر الأصلي / السورس (" + pkg + ")");
        } catch (Exception e) {
            DiagnosticLogger.log("SOURCE", "Stock home launch failed " + pkg + ": " + e.getMessage());
            return new Result(false, "", e.getMessage());
        }
    }

    private static boolean tryLaunchPackage(Context ctx, PackageManager pm, String pkg) {
        try {
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null) {
                return false;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(launch);
            return true;
        } catch (Exception e) {
            DiagnosticLogger.log("SOURCE", "Launch failed " + pkg + ": " + e.getMessage());
            return false;
        }
    }

    private static boolean containsSkipKeyword(String lowerPkg) {
        for (String kw : SKIP_CVTE_KEYWORDS) {
            if (lowerPkg.contains(kw)) {
                return true;
            }
        }
        return false;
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
