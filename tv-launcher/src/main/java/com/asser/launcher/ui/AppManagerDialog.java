package com.asser.launcher.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import com.asser.launcher.cleaner.BackgroundBlockerAndCleaner;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.NetUtil;
import com.asser.launcher.util.Prefs;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * In-launcher app management helper (user & system/stock apps):
 * launch, pin, hide, uninstall, optional root disable/enable, and ADB commands with safety warnings.
 */
public final class AppManagerDialog {
    private static final class Entry {
        final String label;
        final String pkg;
        final boolean isSystem;
        final boolean isStock;
        final boolean isEnabled;

        Entry(String label, String pkg, boolean isSystem, boolean isStock, boolean isEnabled) {
            this.label = label;
            this.pkg = pkg;
            this.isSystem = isSystem;
            this.isStock = isStock;
            this.isEnabled = isEnabled;
        }
    }

    private AppManagerDialog() {
    }

    public static void show(final Context ctx, final Dialogs.OnStateChanged onChanged) {
        final PackageManager pm = ctx.getPackageManager();
        final Prefs prefs = Prefs.get(ctx);
        final String myPkg = ctx.getPackageName();
        final List<String> stockLaunchers = BackgroundBlockerAndCleaner.detectStockLaunchers(ctx);

        new Thread(new Runnable() {
            @Override
            public void run() {
                List<ApplicationInfo> installed = pm.getInstalledApplications(0);
                final List<Entry> entries = new ArrayList<Entry>();
                for (ApplicationInfo ai : installed) {
                    if (ai == null || ai.packageName == null || myPkg.equals(ai.packageName)) {
                        continue;
                    }
                    boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                    boolean stock = stockLaunchers.contains(ai.packageName) || BackgroundBlockerAndCleaner.isStockMatch(ai.packageName);
                    if (sys && !stock && !ai.packageName.startsWith("com.android.browser") && !ai.packageName.startsWith("com.google.")) {
                        // Keep list focused on user apps, stock/vendor launchers, and bloat candidates
                        continue;
                    }
                    CharSequence cs = pm.getApplicationLabel(ai);
                    String label = cs != null ? cs.toString() : ai.packageName;
                    entries.add(new Entry(label, ai.packageName, sys, stock, ai.enabled));
                }
                final Collator col = Collator.getInstance(Locale.getDefault());
                Collections.sort(entries, new Comparator<Entry>() {
                    @Override
                    public int compare(Entry a, Entry b) {
                        if (a.isStock != b.isStock) return a.isStock ? -1 : 1;
                        if (a.isSystem != b.isSystem) return a.isSystem ? 1 : -1;
                        return col.compare(a.label, b.label);
                    }
                });

                if (ctx instanceof Activity) {
                    ((Activity) ctx).runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            showListDialog(ctx, entries, prefs, onChanged);
                        }
                    });
                }
            }
        }, "AsserAppMgrLoad").start();
    }

    private static void showListDialog(final Context ctx, final List<Entry> entries, final Prefs prefs,
                                       final Dialogs.OnStateChanged onChanged) {
        if (entries.isEmpty()) {
            Toast.makeText(ctx, "لا توجد تطبيقات لإدارتها.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            StringBuilder tags = new StringBuilder();
            if (e.isStock) tags.append(" [نظام/لانشر]");
            else if (e.isSystem) tags.append(" [نظام]");
            if (!e.isEnabled) tags.append(" [معطل]");
            if (prefs.isPinned(e.pkg)) tags.append(" ★");
            if (prefs.isHidden(e.pkg)) tags.append(" [مخفي]");
            labels[i] = e.label + tags;
        }

        new AlertDialog.Builder(ctx)
                .setTitle("إدارة التطبيقات (" + entries.size() + ")")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showActionsForApp(ctx, entries.get(which), prefs, onChanged);
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private static void showActionsForApp(final Context ctx, final Entry e, final Prefs prefs,
                                          final Dialogs.OnStateChanged onChanged) {
        final boolean hasRoot = BackgroundBlockerAndCleaner.isRootAvailable();
        String[] actions = {
                "تشغيل التطبيق",
                prefs.isPinned(e.pkg) ? "إلغاء التثبيت من المفضلة" : "تثبيت في المفضلة ★",
                prefs.isHidden(e.pkg) ? "إظهار في الشاشة الرئيسية" : "إخفاء من الشاشة الرئيسية",
                e.isSystem ? "إزالة التحديثات / معلومات النظام" : "إلغاء تثبيت التطبيق",
                e.isEnabled ? "تجميد / تعطيل (Root أو ADB — اختياري)" : "إعادة تفعيل (Root أو ADB)",
                "معلومات التطبيق (Settings)"
        };

        new AlertDialog.Builder(ctx)
                .setTitle(e.label + "\n" + e.pkg)
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            Intent launch = ctx.getPackageManager().getLaunchIntentForPackage(e.pkg);
                            if (launch != null) {
                                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                ctx.startActivity(launch);
                            } else {
                                Toast.makeText(ctx, "لا توجد واجهة تشغيل لهذا التطبيق.", Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 1) {
                            prefs.togglePinned(e.pkg);
                            onChanged.onChanged();
                        } else if (which == 2) {
                            prefs.setHidden(e.pkg, !prefs.isHidden(e.pkg));
                            onChanged.onChanged();
                        } else if (which == 3) {
                            if (e.isSystem) {
                                openAppInfo(ctx, e.pkg);
                            } else {
                                try {
                                    ctx.startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + e.pkg)));
                                } catch (Exception ex) {
                                    Toast.makeText(ctx, "تعذر فتح إلغاء التثبيت: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
                                }
                            }
                        } else if (which == 4) {
                            showFreezeHelper(ctx, e, hasRoot);
                        } else if (which == 5) {
                            openAppInfo(ctx, e.pkg);
                        }
                    }
                })
                .setNegativeButton("رجوع", null)
                .show();
    }

    private static void showFreezeHelper(final Context ctx, final Entry e, final boolean hasRoot) {
        final String ip = NetUtil.getLocalIpv4();
        final String adbCmd = e.isEnabled
                ? "adb connect " + ip + ":5555 && adb shell pm disable-user --user 0 " + e.pkg
                : "adb connect " + ip + ":5555 && adb shell pm enable " + e.pkg;

        String warning = e.isStock
                ? "⚠ تنبيه مهم: هذا التطبيق من حزم النظام/اللانشر الأصلي.\nريموت JAC الفعلي يحتوي على زر SOURCE مخصص لتبديل HDMI/AV، لذا تجميد اللانشر الأصلي اختياري وغير إلزامي. تأكد من أن زر SOURCE يعمل قبل التعطيل.\n\n"
                : (e.isSystem
                        ? "⚠ تنبيه: تعطيل تطبيقات النظام قد يؤثر على بعض وظائف التلفاز. يمكنك إعادة تفعيله في أي وقت.\n\n"
                        : "");

        new AlertDialog.Builder(ctx)
                .setTitle((e.isEnabled ? "تجميد / تعطيل: " : "إعادة تفعيل: ") + e.label)
                .setMessage(warning + "أمر ADB عبر Wi-Fi:\n" + adbCmd)
                .setNeutralButton("نسخ أمر ADB", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
                        if (cm != null) {
                            cm.setPrimaryClip(ClipData.newPlainText("ADB Command", adbCmd));
                        }
                        Toast.makeText(ctx, "تم نسخ أمر ADB.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setPositiveButton(hasRoot ? (e.isEnabled ? "تنفيذ بالروت (تعطيل)" : "تنفيذ بالروت (تفعيل)") : "الروت غير متاح", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (!hasRoot) {
                            Toast.makeText(ctx, "استخدم أمر ADB أعلاه (الروت غير متاح).", Toast.LENGTH_LONG).show();
                            return;
                        }
                        new Thread(new Runnable() {
                            @Override
                            public void run() {
                                final String res = e.isEnabled
                                        ? BackgroundBlockerAndCleaner.rootDisablePackage(e.pkg)
                                        : BackgroundBlockerAndCleaner.rootEnablePackage(e.pkg);
                                DiagnosticLogger.log("APPMGR", res);
                                if (ctx instanceof Activity) {
                                    ((Activity) ctx).runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            Toast.makeText(ctx, res, Toast.LENGTH_LONG).show();
                                        }
                                    });
                                }
                            }
                        }, "AsserRootToggle").start();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private static void openAppInfo(Context ctx, String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(ctx, "تعذر فتح معلومات التطبيق.", Toast.LENGTH_SHORT).show();
        }
    }
}
