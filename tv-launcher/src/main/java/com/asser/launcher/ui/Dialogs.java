package com.asser.launcher.ui;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.asser.launcher.BuildConfig;
import com.asser.launcher.cleaner.BackgroundBlockerAndCleaner;
import com.asser.launcher.clock.FloatingClockService;
import com.asser.launcher.cursor.FloatingCursorService;
import com.asser.launcher.lan.LanReceiverService;
import com.asser.launcher.lan.RemoteAccessibilityService;
import com.asser.launcher.store.GitHubAppStore;
import com.asser.launcher.store.StoreApp;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.InputsHelper;
import com.asser.launcher.util.InstallerHelper;
import com.asser.launcher.util.NetUtil;
import com.asser.launcher.util.Prefs;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Focused D-pad-friendly dialog builders for Store, Bootstrap, Stock Launcher Freeze, Inputs, and Settings.
 */
public final class Dialogs {
    public interface OnStateChanged {
        void onChanged();
    }

    private Dialogs() {
    }

    public static void showEssentialBootstrapPrompt(final Context ctx, final GitHubAppStore store, final boolean markShown) {
        if (markShown) {
            Prefs.get(ctx).setBootstrapShown(true);
        }
        new AlertDialog.Builder(ctx)
                .setTitle("تثبيت التطبيقات الأساسية")
                .setMessage("هل تريد تحميل وتثبيت التطبيقات الأساسية المتوافقة مع Android 4.4.4 الآن؟\n\nسيبدأ التثبيت بـ F-Droid Classic (متجر التطبيقات المفتوحة المصدر)، ثم باقي الأدوات الخفيفة بالتتابع.")
                .setPositiveButton("تثبيت الآن", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        fetchAndInstallEssentials(ctx, store);
                    }
                })
                .setNeutralButton("فتح المتجر", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        showStoreDialog(ctx, store);
                    }
                })
                .setNegativeButton("لاحقاً", null)
                .show();
    }

    private static void fetchAndInstallEssentials(final Context ctx, final GitHubAppStore store) {
        final ProgressDialog loading = ProgressDialog.show(ctx, "المتجر الخفيف", "جاري جلب قائمة التطبيقات الأساسية...", true, true);
        store.fetchCatalog(new GitHubAppStore.CatalogCallback() {
            @Override
            public void onLoaded(List<StoreApp> apps) {
                loading.dismiss();
                List<StoreApp> essentials = new ArrayList<StoreApp>();
                for (StoreApp a : apps) {
                    if (a.essential) {
                        essentials.add(a);
                    }
                }
                if (essentials.isEmpty()) {
                    Toast.makeText(ctx, "لا توجد تطبيقات أساسية في القائمة.", Toast.LENGTH_SHORT).show();
                    return;
                }
                installSequential(ctx, store, essentials, 0);
            }

            @Override
            public void onError(String message) {
                loading.dismiss();
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void installSequential(final Context ctx, final GitHubAppStore store, final List<StoreApp> queue, final int idx) {
        if (idx >= queue.size()) {
            Toast.makeText(ctx, "اكتملت قائمة التطبيقات الأساسية.", Toast.LENGTH_LONG).show();
            return;
        }
        final StoreApp app = queue.get(idx);
        new AlertDialog.Builder(ctx)
                .setTitle("تطبيق أساسي (" + (idx + 1) + "/" + queue.size() + "): " + app.name)
                .setMessage(app.description + "\n\nالإصدار: " + app.version)
                .setPositiveButton("تحميل وتثبيت", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        downloadAndInstallApp(ctx, store, app, new Runnable() {
                            @Override
                            public void run() {
                                if (idx + 1 < queue.size()) {
                                    installSequential(ctx, store, queue, idx + 1);
                                }
                            }
                        });
                    }
                })
                .setNeutralButton("تخطي للتالي", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        installSequential(ctx, store, queue, idx + 1);
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    public static void showStoreDialog(final Context ctx, final GitHubAppStore store) {
        final ProgressDialog loading = ProgressDialog.show(ctx, "المتجر الخفيف", "جاري الاتصال بـ GitHub (TLS 1.2)...", true, true);
        store.fetchCatalog(new GitHubAppStore.CatalogCallback() {
            @Override
            public void onLoaded(final List<StoreApp> apps) {
                loading.dismiss();
                if (apps.isEmpty()) {
                    Toast.makeText(ctx, "القائمة فارغة.", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] labels = new String[apps.size() + 2];
                for (int i = 0; i < apps.size(); i++) {
                    StoreApp a = apps.get(i);
                    String star = a.essential ? "★ " : "";
                    labels[i] = star + a.name + "  [" + a.version + "]";
                }
                labels[apps.size()] = "⬇ تثبيت التطبيقات الأساسية بالتتابع";
                labels[apps.size() + 1] = "↻ فحص تحديث Asser Launcher";

                new AlertDialog.Builder(ctx)
                        .setTitle("المتجر الخفيف (Zero-GMS)")
                        .setItems(labels, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                if (which == apps.size()) {
                                    List<StoreApp> ess = new ArrayList<StoreApp>();
                                    for (StoreApp a : apps) {
                                        if (a.essential) {
                                            ess.add(a);
                                        }
                                    }
                                    installSequential(ctx, store, ess, 0);
                                } else if (which == apps.size() + 1) {
                                    checkForUpdate(ctx, store);
                                } else {
                                    final StoreApp chosen = apps.get(which);
                                    new AlertDialog.Builder(ctx)
                                            .setTitle(chosen.name)
                                            .setMessage(chosen.description + "\n\nالحزمة: " + chosen.packageName + "\nالرابط: " + chosen.apkUrl)
                                            .setPositiveButton("تحميل وتثبيت", new DialogInterface.OnClickListener() {
                                                @Override
                                                public void onClick(DialogInterface d, int w) {
                                                    downloadAndInstallApp(ctx, store, chosen, null);
                                                }
                                            })
                                            .setNegativeButton("إلغاء", null)
                                            .show();
                                }
                            }
                        })
                        .setNegativeButton("إغلاق", null)
                        .show();
            }

            @Override
            public void onError(String message) {
                loading.dismiss();
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private static void downloadAndInstallApp(final Context ctx, GitHubAppStore store, final StoreApp app, final Runnable onDone) {
        final ProgressDialog pd = new ProgressDialog(ctx);
        pd.setTitle("جاري تحميل " + app.name);
        pd.setMessage("بدء الاتصال...");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();

        store.downloadApk(ctx, app, new GitHubAppStore.DownloadCallback() {
            @Override
            public void onProgress(int percent, long downloadedKb, long totalKb, int speedKbps) {
                if (percent >= 0) {
                    pd.setIndeterminate(false);
                    pd.setProgress(percent);
                    pd.setMessage(downloadedKb + " / " + totalKb + " KB  (" + speedKbps + " KB/s)");
                } else {
                    pd.setIndeterminate(true);
                    pd.setMessage(downloadedKb + " KB  (" + speedKbps + " KB/s)");
                }
            }

            @Override
            public void onComplete(File apkFile) {
                pd.dismiss();
                InstallerHelper.installApk(ctx, apkFile, BackgroundBlockerAndCleaner.isRootAvailable());
                if (onDone != null) {
                    onDone.run();
                }
            }

            @Override
            public void onOpenWeb(String url) {
                pd.dismiss();
                Toast.makeText(ctx, "هذا التطبيق يُحمّل من صفحة ويب / F-Droid.", Toast.LENGTH_LONG).show();
                InstallerHelper.openExternalUrl(ctx, url);
                if (onDone != null) {
                    onDone.run();
                }
            }

            @Override
            public void onError(String message) {
                pd.dismiss();
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show();
                if (onDone != null) {
                    onDone.run();
                }
            }
        });
    }

    public static void showUpdateAvailableDialog(final Context ctx, final GitHubAppStore store,
                                                 final String latestTag, final String apkUrl) {
        final StoreApp selfApp = new StoreApp(
                "asser-launcher-update",
                "Asser Launcher " + latestTag,
                BuildConfig.APPLICATION_ID,
                latestTag,
                "System",
                false,
                19,
                "تحديث جديد متاح على GitHub Releases.",
                apkUrl
        );
        new AlertDialog.Builder(ctx)
                .setTitle("يتوفر تحديث: " + latestTag)
                .setMessage("الإصدار الحالي: v" + BuildConfig.VERSION_NAME + "\nالإصدار الجديد: " + latestTag)
                .setPositiveButton("تحديث الآن", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        downloadAndInstallApp(ctx, store, selfApp, null);
                    }
                })
                .setNegativeButton("لاحقاً", null)
                .show();
    }

    private static void checkForUpdate(final Context ctx, final GitHubAppStore store) {
        final ProgressDialog pd = ProgressDialog.show(ctx, "التحديث التلقائي", "جاري التحقق من GitHub Releases...", true, true);
        store.checkSelfUpdate(new GitHubAppStore.UpdateCallback() {
            @Override
            public void onUpdateAvailable(String latestTag, String apkUrl) {
                pd.dismiss();
                showUpdateAvailableDialog(ctx, store, latestTag, apkUrl);
            }

            @Override
            public void onUpToDate(String currentVersion) {
                pd.dismiss();
                Toast.makeText(ctx, "لديك أحدث إصدار (v" + currentVersion + ")", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onError(String message) {
                pd.dismiss();
                Toast.makeText(ctx, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    public static void showStockFreezeDialog(final Context ctx) {
        final List<String> launchers = BackgroundBlockerAndCleaner.detectStockLaunchers(ctx);
        final List<String> vendor = BackgroundBlockerAndCleaner.detectVendorHelpers(ctx);
        final List<String> running = BackgroundBlockerAndCleaner.listRunningPackages(ctx);
        final boolean hasRoot = BackgroundBlockerAndCleaner.isRootAvailable();

        StringBuilder msg = new StringBuilder();
        msg.append("⚠ تنبيه أمان (CVTE_MSD338): هذا الإجراء اختياري تماماً وغير إلزامي.\nريموت JAC الفعلي يحتوي على زر SOURCE مخصص لتبديل HDMI/AV مباشرةً؛ تأكد أنه يعمل قبل أي تعطيل.\n\n");
        msg.append("• اللانشر الأصلي المكتشف (").append(launchers.size()).append("):\n");
        if (launchers.isEmpty()) {
            msg.append("  (لا يوجد لانشر آخر)\n");
        } else {
            for (String p : launchers) {
                msg.append("  - ").append(p).append('\n');
            }
        }
        msg.append("\n• خدمات النظام/المحاكيات المكتشفة (").append(vendor.size()).append("):\n");
        int maxV = Math.min(vendor.size(), 10);
        for (int i = 0; i < maxV; i++) {
            msg.append("  - ").append(vendor.get(i)).append('\n');
        }
        if (vendor.size() > maxV) {
            msg.append("  ... و ").append(vendor.size() - maxV).append(" أخرى\n");
        }
        msg.append("\n• تطبيقات تعمل بالخلفية الآن: ").append(running.size()).append("\n\n");
        msg.append("أوامر ADB عبر Wi-Fi للتجميد الدائم (0 MB RAM):\n");
        final String adbCmds = BackgroundBlockerAndCleaner.buildAdbCommands(ctx, launchers);
        msg.append(adbCmds);

        ScrollView sv = new ScrollView(ctx);
        TextView tv = new TextView(ctx);
        tv.setText(msg.toString());
        tv.setPadding(28, 20, 28, 20);
        tv.setTextSize(14f);
        sv.addView(tv);

        AlertDialog.Builder b = new AlertDialog.Builder(ctx)
                .setTitle("حجب وتجميد اللانشر الأصلي والنظام")
                .setView(sv)
                .setNeutralButton("نسخ أوامر ADB", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        copyText(ctx, "ADB Commands", adbCmds);
                        Toast.makeText(ctx, "تم نسخ أوامر ADB.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("إغلاق", null);

        if (!launchers.isEmpty()) {
            b.setPositiveButton(hasRoot ? "تجميد بالروت (pm disable)" : "فحص الروت والتجميد", new DialogInterface.OnClickListener() {
                @Override
                public void onClick(DialogInterface dialog, int which) {
                    if (!hasRoot) {
                        Toast.makeText(ctx, "الروت (su) غير متوفر. استخدم أوامر ADB عبر Wi-Fi.", Toast.LENGTH_LONG).show();
                        return;
                    }
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            final StringBuilder res = new StringBuilder();
                            for (String pkg : launchers) {
                                res.append(BackgroundBlockerAndCleaner.rootDisablePackage(pkg)).append('\n');
                            }
                            if (ctx instanceof android.app.Activity) {
                                ((android.app.Activity) ctx).runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        Toast.makeText(ctx, res.toString().trim(), Toast.LENGTH_LONG).show();
                                    }
                                });
                            }
                        }
                    }, "AsserRootFreeze").start();
                }
            });
        }
        b.show();
    }

    public static void showInputsSettingsDialog(final Context ctx, final OnStateChanged onChanged) {
        String[] items = {
                "فتح السورس / التلفاز الأصلي (HDMI/AV)",
                "إعدادات النظام (Settings)",
                "إعدادات الشبكة / Wi-Fi",
                "إدارة التطبيقات (حذف/تعطيل)",
                "تجميد اللانشر الأصلي (اختياري)"
        };
        new AlertDialog.Builder(ctx)
                .setTitle("مداخل / السورس وإعدادات التلفاز")
                .setMessage("لتبديل مداخل HDMI / AV / ATV اضغط الخيار الأول لفتح واجهة التلفاز الأصلي، أو استخدم زر SOURCE في ريموت JAC.")
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            InputsHelper.Result res = InputsHelper.tryOpenSourceOrStockTv(ctx);
                            Toast.makeText(ctx, res.detail, Toast.LENGTH_LONG).show();
                        } else if (which == 1) {
                            if (!InputsHelper.openSettingsSafe(ctx, Settings.ACTION_SETTINGS)) {
                                Toast.makeText(ctx, "تعذر فتح إعدادات النظام.", Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 2) {
                            if (!InputsHelper.openSettingsSafe(ctx, Settings.ACTION_WIFI_SETTINGS)) {
                                Toast.makeText(ctx, "تعذر فتح إعدادات Wi-Fi.", Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 3) {
                            AppManagerDialog.show(ctx, onChanged);
                        } else if (which == 4) {
                            showStockFreezeDialog(ctx);
                        }
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    public static void showClockLayerPicker(final Context ctx, final OnStateChanged onChanged) {
        final Prefs prefs = Prefs.get(ctx);
        final int[] types = {
                FloatingClockService.TYPE_AUTO,
                FloatingClockService.TYPE_ALERT,
                FloatingClockService.TYPE_PHONE_WIN,
                FloatingClockService.TYPE_OVERLAY
        };
        String[] labels = new String[types.length];
        int current = prefs.getClockWindowType();
        for (int i = 0; i < types.length; i++) {
            labels[i] = FloatingClockService.formatTypeName(types[i]) + (types[i] == current ? "  ✓" : "");
        }
        new AlertDialog.Builder(ctx)
                .setTitle("اختبار / تبديل نوع طبقة الساعة")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        int chosen = types[which];
                        prefs.setClockWindowType(chosen);
                        prefs.setClockEnabled(true);
                        FloatingClockService.reassert(ctx);
                        DiagnosticLogger.log("CLOCK", "User switched preferred window type -> " + chosen);
                        Toast.makeText(ctx, "تم التبديل إلى: " + FloatingClockService.formatTypeName(chosen), Toast.LENGTH_LONG).show();
                        onChanged.onChanged();
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    public static void showOverlayBlockedPrompt(final Context ctx, String detail) {
        new AlertDialog.Builder(ctx)
                .setTitle("صلاحية الساعة العائمة محجوبة")
                .setMessage("تعذر إظهار الساعة العائمة فوق التطبيقات على هذا الجهاز.\n\nالسبب: " + detail + "\n\nهل تريد فتح إعدادات الصلاحيات الآن؟")
                .setPositiveButton("فتح الإعدادات", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        FloatingClockService.openOverlaySettings(ctx);
                    }
                })
                .setNegativeButton("لاحقاً", null)
                .show();
    }

    public static void showSettingsDialog(final Context ctx, final GitHubAppStore store, final OnStateChanged onChanged) {
        final Prefs prefs = Prefs.get(ctx);
        String emailLabel = prefs.getEmail().isEmpty()
                ? "(غير مضبوط)"
                : prefs.getEmail() + " [#" + prefs.getTokenPrefix() + "]";
        String clockState = !prefs.isClockEnabled()
                ? "متوقفة"
                : (FloatingClockService.isOverlayActive()
                        ? "مفعلة ✓ (type=" + FloatingClockService.getActiveWindowType() + ")"
                        : "محجوبة! (" + FloatingClockService.getLastStatus() + ")");
        String[] items = {
                "بريد الربط (LAN Token): " + emailLabel,
                "الساعة العائمة أعلى اليمين: " + clockState,
                "اختبار/تبديل نوع طبقة الساعة (" + FloatingClockService.formatTypeName(prefs.getClockWindowType()) + ")",
                "صيغة الساعة: " + (prefs.isClock24h() ? "24 ساعة" : "12 ساعة"),
                "مؤشر الماوس العائم: " + (FloatingCursorService.isActive() ? "ظاهر" : "مخفي"),
                "استقبال ريموت الهاتف (LAN): " + (prefs.isLanEnabled() ? "مفعل (" + NetUtil.getLocalIpv4() + ":47992)" : "متوقف"),
                "المظهر: " + (prefs.isDarkTheme() ? "داكن (TV Dark)" : "فاتح (Light)"),
                "خدمة إمكانية الوصول (رجوع/رئيسية/لمس): " + (RemoteAccessibilityService.isRunning() ? "مفعلة ✓" : "غير مفعلة"),
                "إدارة التطبيقات (حذف/تثبيت/تجميد)",
                "حجب وتجميد اللانشر الأصلي (اختياري)",
                "تثبيت التطبيقات الأساسية (F-Droid Classic)",
                "فحص تحديث Asser Launcher (GitHub)",
                "إظهار جميع التطبيقات المخفية",
                "عرض سجل التشخيص (" + DiagnosticLogger.count() + " سطر)"
        };

        new AlertDialog.Builder(ctx)
                .setTitle("الإعدادات والسجل — v" + BuildConfig.VERSION_NAME)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            showEmailDialog(ctx, onChanged);
                        } else if (which == 1) {
                            if (prefs.isClockEnabled() && !FloatingClockService.isOverlayActive()) {
                                FloatingClockService.openOverlaySettings(ctx);
                                return;
                            }
                            boolean next = !prefs.isClockEnabled();
                            prefs.setClockEnabled(next);
                            if (next && !FloatingClockService.canDrawOverlay(ctx)) {
                                showOverlayBlockedPrompt(ctx, "يجب السماح بالظهور فوق التطبيقات");
                            }
                            FloatingClockService.startOrStop(ctx, next);
                            onChanged.onChanged();
                        } else if (which == 2) {
                            showClockLayerPicker(ctx, onChanged);
                        } else if (which == 3) {
                            prefs.setClock24h(!prefs.isClock24h());
                            Intent refresh = new Intent(FloatingClockService.ACTION_REFRESH);
                            refresh.setPackage(ctx.getPackageName());
                            ctx.sendBroadcast(refresh);
                            onChanged.onChanged();
                        } else if (which == 4) {
                            FloatingCursorService.setEnabled(ctx, !FloatingCursorService.isActive());
                            onChanged.onChanged();
                        } else if (which == 5) {
                            boolean next = !prefs.isLanEnabled();
                            prefs.setLanEnabled(next);
                            LanReceiverService.startOrStop(ctx, next);
                            onChanged.onChanged();
                        } else if (which == 6) {
                            prefs.setDarkTheme(!prefs.isDarkTheme());
                            onChanged.onChanged();
                        } else if (which == 7) {
                            try {
                                Intent i = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                ctx.startActivity(i);
                            } catch (Exception e) {
                                Toast.makeText(ctx, "تعذر فتح إعدادات إمكانية الوصول.", Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 8) {
                            AppManagerDialog.show(ctx, onChanged);
                        } else if (which == 9) {
                            showStockFreezeDialog(ctx);
                        } else if (which == 10) {
                            showEssentialBootstrapPrompt(ctx, store, false);
                        } else if (which == 11) {
                            checkForUpdate(ctx, store);
                        } else if (which == 12) {
                            prefs.clearHidden();
                            Toast.makeText(ctx, "تم إظهار جميع التطبيقات.", Toast.LENGTH_SHORT).show();
                            onChanged.onChanged();
                        } else if (which == 13) {
                            showLogDialog(ctx);
                        }
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private static void showEmailDialog(final Context ctx, final OnStateChanged onChanged) {
        final Prefs prefs = Prefs.get(ctx);
        LinearLayout layout = new LinearLayout(ctx);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(32, 20, 32, 8);

        final EditText input = new EditText(ctx);
        input.setHint("example@domain.com");
        input.setInputType(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        input.setText(prefs.getEmail());
        layout.addView(input);

        TextView note = new TextView(ctx);
        note.setText("أدخل نفس البريد في تطبيق الهاتف لحماية الاتصال عبر SHA-256 (بدون أي خدمات جوجل).");
        note.setTextSize(12f);
        note.setPadding(0, 12, 0, 0);
        layout.addView(note);

        new AlertDialog.Builder(ctx)
                .setTitle("بريد ربط الهاتف (X-Account-Token)")
                .setView(layout)
                .setPositiveButton("حفظ", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String email = input.getText().toString().trim();
                        prefs.setEmail(email);
                        DiagnosticLogger.log("AUTH", "Updated LAN account email (prefix=#" + prefs.getTokenPrefix() + ")");
                        Toast.makeText(ctx, "تم الحفظ | بصمة المفتاح: #" + prefs.getTokenPrefix(), Toast.LENGTH_LONG).show();
                        onChanged.onChanged();
                    }
                })
                .setNegativeButton("إلغاء", null)
                .show();
    }

    private static void showLogDialog(final Context ctx) {
        final String logs = DiagnosticLogger.dump();
        ScrollView sv = new ScrollView(ctx);
        TextView tv = new TextView(ctx);
        tv.setText(logs.isEmpty() ? "(السجل فارغ)" : logs);
        tv.setTextSize(11f);
        tv.setPadding(24, 18, 24, 18);
        sv.addView(tv);

        new AlertDialog.Builder(ctx)
                .setTitle("سجل التشخيص (آخر 200 حدث)")
                .setView(sv)
                .setPositiveButton("نسخ السجل", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        copyText(ctx, "Asser Launcher Log", logs);
                        Toast.makeText(ctx, "تم نسخ السجل.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNeutralButton("مسح", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        DiagnosticLogger.clear();
                        Toast.makeText(ctx, "تم مسح السجل.", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    private static void copyText(Context ctx, String label, String text) {
        ClipboardManager cm = (ClipboardManager) ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
        }
    }
}
