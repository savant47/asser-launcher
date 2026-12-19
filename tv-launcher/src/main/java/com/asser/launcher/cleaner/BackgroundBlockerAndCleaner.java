package com.asser.launcher.cleaner;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.NetUtil;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Aggressive non-root RAM cleaner, stock TV launcher/emulator detector,
 * root pm disable helper, and ADB over Wi-Fi command builder.
 */
public final class BackgroundBlockerAndCleaner {
    public static final String SELF_PKG = "com.asser.launcher";

    private static final String[] STOCK_PREFIXES = {
            "com.cvte.",
            "com.mstar.",
            "com.android.launcher",
            "com.google.android.leanbacklauncher",
            "com.google.android.tvlauncher",
            "com.droidlogic.launcher",
            "com.hisilicon.launcher",
            "com.realtek.launcher",
            "com.softwinner.launcher"
    };

    private static final Set<String> KEEP_ALIVE_PKGS = new HashSet<String>();
    static {
        KEEP_ALIVE_PKGS.add(SELF_PKG);
        KEEP_ALIVE_PKGS.add("com.android.systemui");
        KEEP_ALIVE_PKGS.add("com.android.inputmethod.latin");
        KEEP_ALIVE_PKGS.add("android");
        KEEP_ALIVE_PKGS.add("com.android.settings");
    }

    private BackgroundBlockerAndCleaner() {
    }

    public static final class CleanResult {
        public final int killedCount;
        public final long freeBeforeMb;
        public final long freeAfterMb;
        public final long totalMb;

        public CleanResult(int killedCount, long freeBeforeMb, long freeAfterMb, long totalMb) {
            this.killedCount = killedCount;
            this.freeBeforeMb = freeBeforeMb;
            this.freeAfterMb = freeAfterMb;
            this.totalMb = totalMb;
        }

        public long freedMb() {
            return Math.max(0L, freeAfterMb - freeBeforeMb);
        }
    }

    public static final class MemStats {
        public final long freeMb;
        public final long totalMb;

        public MemStats(long freeMb, long totalMb) {
            this.freeMb = freeMb;
            this.totalMb = totalMb;
        }
    }

    public static MemStats getMemoryStats(Context ctx) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am == null) {
            return new MemStats(0L, 0L);
        }
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        long freeMb = mi.availMem / (1024L * 1024L);
        long totalMb = mi.totalMem / (1024L * 1024L);
        return new MemStats(freeMb, totalMb);
    }

    public static CleanResult cleanBackgroundProcesses(Context ctx) {
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        MemStats before = getMemoryStats(ctx);
        if (am == null) {
            return new CleanResult(0, before.freeMb, before.freeMb, before.totalMb);
        }

        Set<String> targets = new LinkedHashSet<String>();
        targets.addAll(detectStockLaunchers(ctx));
        targets.addAll(detectVendorHelpers(ctx));

        // Add all running app processes (KitKat API 19 returns full list here)
        try {
            List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
            if (procs != null) {
                for (ActivityManager.RunningAppProcessInfo info : procs) {
                    if (info.pkgList != null) {
                        for (String pkg : info.pkgList) {
                            if (shouldKill(pkg)) {
                                targets.add(pkg);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        // Also sweep non-essential installed user apps
        try {
            PackageManager pm = ctx.getPackageManager();
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            for (ApplicationInfo app : apps) {
                String pkg = app.packageName;
                boolean isSystem = (app.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                if ((!isSystem || isStockMatch(pkg)) && shouldKill(pkg)) {
                    targets.add(pkg);
                }
            }
        } catch (Exception ignored) {
        }

        int killed = 0;
        for (String pkg : targets) {
            try {
                am.killBackgroundProcesses(pkg);
                killed++;
            } catch (Exception ignored) {
            }
        }

        System.gc();
        MemStats after = getMemoryStats(ctx);
        DiagnosticLogger.log("CLEAN", "Killed " + killed + " pkgs | RAM " + before.freeMb + "->" + after.freeMb + "MB / " + after.totalMb + "MB");
        return new CleanResult(killed, before.freeMb, after.freeMb, after.totalMb);
    }

    private static boolean shouldKill(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return false;
        }
        return !KEEP_ALIVE_PKGS.contains(pkg);
    }

    public static boolean isStockMatch(String pkg) {
        if (pkg == null || pkg.equals(SELF_PKG)) {
            return false;
        }
        for (String prefix : STOCK_PREFIXES) {
            if (pkg.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    public static List<String> detectStockLaunchers(Context ctx) {
        Set<String> found = new LinkedHashSet<String>();
        PackageManager pm = ctx.getPackageManager();

        // Any other CATEGORY_HOME receiver
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            List<ResolveInfo> list = pm.queryIntentActivities(home, 0);
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo != null) {
                        String pkg = ri.activityInfo.packageName;
                        if (pkg != null && !SELF_PKG.equals(pkg)) {
                            found.add(pkg);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }

        // Known CVTE / MStar / Android stock launcher packages
        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            for (ApplicationInfo app : apps) {
                String pkg = app.packageName;
                if (pkg != null && !SELF_PKG.equals(pkg) &&
                        (pkg.startsWith("com.android.launcher")
                                || pkg.contains("launcher")
                                || pkg.startsWith("com.cvte.tv.home")
                                || pkg.startsWith("com.mstar.tv.home"))) {
                    found.add(pkg);
                }
            }
        } catch (Exception ignored) {
        }

        List<String> sorted = new ArrayList<String>(found);
        Collections.sort(sorted);
        return sorted;
    }

    public static List<String> detectVendorHelpers(Context ctx) {
        Set<String> found = new LinkedHashSet<String>();
        PackageManager pm = ctx.getPackageManager();
        try {
            List<ApplicationInfo> apps = pm.getInstalledApplications(0);
            for (ApplicationInfo app : apps) {
                String pkg = app.packageName;
                if (pkg != null && (pkg.startsWith("com.cvte.") || pkg.startsWith("com.mstar."))) {
                    found.add(pkg);
                }
            }
        } catch (Exception ignored) {
        }
        List<String> sorted = new ArrayList<String>(found);
        Collections.sort(sorted);
        return sorted;
    }

    public static List<String> listRunningPackages(Context ctx) {
        Set<String> found = new LinkedHashSet<String>();
        ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
        if (am != null) {
            try {
                List<ActivityManager.RunningAppProcessInfo> procs = am.getRunningAppProcesses();
                if (procs != null) {
                    for (ActivityManager.RunningAppProcessInfo info : procs) {
                        if (info.pkgList != null) {
                            for (String pkg : info.pkgList) {
                                if (pkg != null && !SELF_PKG.equals(pkg)) {
                                    found.add(pkg);
                                }
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        List<String> sorted = new ArrayList<String>(found);
        Collections.sort(sorted);
        return sorted;
    }

    public static boolean isRootAvailable() {
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su"};
        for (String p : paths) {
            if (new File(p).exists()) {
                return true;
            }
        }
        return false;
    }

    public static String rootDisablePackage(String pkg) {
        if (pkg == null || pkg.isEmpty() || SELF_PKG.equals(pkg)) {
            return "لا يمكن تعطيل هذا التطبيق.";
        }
        Process p = null;
        try {
            String safe = pkg.replaceAll("[^a-zA-Z0-9._]", "");
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "pm disable " + safe});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                out.append(line).append(' ');
            }
            br.close();
            int exit = p.waitFor();
            String msg = out.toString().trim();
            DiagnosticLogger.log("FREEZE", "su pm disable " + safe + " exit=" + exit + " " + msg);
            if (exit == 0) {
                return "تم تجميد " + safe + " بنجاح.";
            }
            return "فشل التجميد (" + exit + "): " + msg;
        } catch (Exception e) {
            DiagnosticLogger.log("FREEZE", "Root disable error: " + e.getMessage());
            return "الروت غير متاح أو تم الرفض: " + e.getMessage();
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    public static String rootEnablePackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return "اسم الحزمة فارغ.";
        }
        Process p = null;
        try {
            String safe = pkg.replaceAll("[^a-zA-Z0-9._]", "");
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "pm enable " + safe});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                out.append(line).append(' ');
            }
            br.close();
            int exit = p.waitFor();
            String msg = out.toString().trim();
            DiagnosticLogger.log("FREEZE", "su pm enable " + safe + " exit=" + exit + " " + msg);
            if (exit == 0) {
                return "تم تفعيل " + safe + " بنجاح.";
            }
            return "فشل التفعيل (" + exit + "): " + msg;
        } catch (Exception e) {
            DiagnosticLogger.log("FREEZE", "Root enable error: " + e.getMessage());
            return "الروت غير متاح أو تم الرفض: " + e.getMessage();
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
    }

    public static String buildAdbCommands(Context ctx, List<String> packages) {
        String ip = NetUtil.getLocalIpv4();
        StringBuilder sb = new StringBuilder();
        sb.append("adb connect ").append(ip).append(":5555\n");
        if (packages != null) {
            for (String pkg : packages) {
                if (pkg != null && !SELF_PKG.equals(pkg)) {
                    sb.append("adb shell pm disable-user --user 0 ").append(pkg).append('\n');
                }
            }
        }
        return sb.toString().trim();
    }
}
