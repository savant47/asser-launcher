package com.asser.launcher.util;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;

/**
 * Installs APKs cleanly on Android 4.4.4 (file:// URI) through Android 14 (ApkFileProvider content://).
 * Supports optional silent root install (`su -c pm install -r`) with safe fallback to ACTION_VIEW.
 */
public final class InstallerHelper {
    private static final String APK_MIME = "application/vnd.android.package-archive";

    private InstallerHelper() {
    }

    public static File prepareApkDestination(Context ctx, String rawName) {
        String safe = sanitizeFileName(rawName);
        if (!safe.endsWith(".apk")) {
            safe = safe + ".apk";
        }
        if (Build.VERSION.SDK_INT >= 24) {
            return new File(ApkFileProvider.getApkCacheDir(ctx), safe);
        }
        File ext = ctx.getExternalCacheDir();
        if (ext != null && (ext.exists() || ext.mkdirs())) {
            return new File(ext, safe);
        }
        return new File(ApkFileProvider.getApkCacheDir(ctx), safe);
    }

    public static String sanitizeFileName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return "app.apk";
        }
        return name.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    public static boolean tryRootInstall(File apkFile) {
        if (apkFile == null || !apkFile.exists()) {
            return false;
        }
        Process p = null;
        try {
            String path = apkFile.getAbsolutePath().replace("'", "'\\''");
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", "pm install -r '" + path + "'"});
            BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder out = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) {
                out.append(line).append(' ');
            }
            br.close();
            int exit = p.waitFor();
            String res = out.toString();
            if (exit == 0 && res.contains("Success")) {
                DiagnosticLogger.log("INSTALL", "Root pm install succeeded: " + apkFile.getName());
                return true;
            }
            DiagnosticLogger.log("INSTALL", "Root pm install fallback (exit=" + exit + "): " + res);
        } catch (Exception e) {
            DiagnosticLogger.log("INSTALL", "Root not available: " + e.getMessage());
        } finally {
            if (p != null) {
                p.destroy();
            }
        }
        return false;
    }

    public static void launchSystemInstaller(final Context ctx, final File apkFile) {
        if (apkFile == null || !apkFile.exists()) {
            DiagnosticLogger.log("INSTALL", "APK file missing for installer");
            return;
        }
        final Context appCtx = ctx.getApplicationContext();
        new Handler(Looper.getMainLooper()).post(new Runnable() {
            @Override
            public void run() {
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    Uri uri;
                    if (Build.VERSION.SDK_INT >= 24) {
                        uri = ApkFileProvider.uriForFile(apkFile);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    } else {
                        // Ensure world-readable on API 19-23 when stored inside internal cache
                        //noinspection ResultOfMethodCallIgnored
                        apkFile.setReadable(true, false);
                        uri = Uri.fromFile(apkFile);
                    }
                    intent.setDataAndType(uri, APK_MIME);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    appCtx.startActivity(intent);
                    DiagnosticLogger.log("INSTALL", "Opened system installer for " + apkFile.getName());
                } catch (Exception e) {
                    DiagnosticLogger.log("INSTALL", "Failed to open installer: " + e.getMessage());
                }
            }
        });
    }

    public static void installApk(Context ctx, File apkFile, boolean allowRoot) {
        if (allowRoot && tryRootInstall(apkFile)) {
            return;
        }
        launchSystemInstaller(ctx, apkFile);
    }

    public static void openExternalUrl(Context ctx, String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
            DiagnosticLogger.log("URL", "Opened externally: " + url);
        } catch (Exception e) {
            DiagnosticLogger.log("URL", "Failed to open URL: " + e.getMessage());
        }
    }
}
