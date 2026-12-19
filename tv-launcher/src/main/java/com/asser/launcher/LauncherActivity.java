package com.asser.launcher;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.asser.launcher.cleaner.BackgroundBlockerAndCleaner;
import com.asser.launcher.clock.FloatingClockService;
import com.asser.launcher.lan.LanReceiverService;
import com.asser.launcher.lan.RemoteKeyDispatcher;
import com.asser.launcher.store.GitHubAppStore;
import com.asser.launcher.ui.AppGridAdapter;
import com.asser.launcher.ui.Dialogs;
import com.asser.launcher.util.AppInfo;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.IconCache;
import com.asser.launcher.util.InputsHelper;
import com.asser.launcher.util.NetUtil;
import com.asser.launcher.util.Prefs;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Ultra-light default TV Home Screen for JAC Android 4.4.4 KitKat (CVTE_MSD338_512M).
 * Zero GMS, zero AndroidX, zero animations, Arabic RTL D-pad navigation.
 */
public final class LauncherActivity extends Activity {
    private Prefs prefs;
    private IconCache iconCache;
    private GitHubAppStore store;
    private AppGridAdapter adapter;
    private final ExecutorService bgExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private LinearLayout rootLayout;
    private LinearLayout topBar;
    private LinearLayout actionBar;
    private TextView titleTv;
    private TextView headerClockTv;
    private TextView ramTv;
    private TextView ipTv;
    private View statusDot;
    private GridView gridView;
    private Button btnStore;
    private Button btnClean;
    private Button btnInputs;
    private Button btnSettings;
    private Button[] topBarBtns;

    private BroadcastReceiver lanStatusReceiver;
    private BroadcastReceiver pkgReceiver;
    private BroadcastReceiver remoteKeyReceiver;
    private BroadcastReceiver clockErrorReceiver;
    private BroadcastReceiver authErrorReceiver;
    private BroadcastReceiver clockTickReceiver;
    private boolean clockPromptShownThisSession = false;
    private static final int NUM_COLUMNS = 5;
    private static final long UPDATE_CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        NetUtil.preferIpv4();
        super.onCreate(savedInstanceState);
        prefs = Prefs.get(this);
        iconCache = new IconCache(this);
        store = new GitHubAppStore();

        buildUi();
        applyTheme();
        updateHeaderClock();
        registerReceivers();

        if (prefs.isClockEnabled()) {
            FloatingClockService.startOrStop(this, true);
        }
        if (prefs.isLanEnabled()) {
            LanReceiverService.startOrStop(this, true);
        }

        loadAppsAsync();
        DiagnosticLogger.log("UI", "LauncherActivity created (SDK " + Build.VERSION.SDK_INT + ")");

        if (!prefs.isBootstrapShown()) {
            mainHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) {
                        Dialogs.showEssentialBootstrapPrompt(LauncherActivity.this, store, true);
                    }
                }
            }, 900L);
        }

        scheduleAutoUpdateCheck();
    }

    private void scheduleAutoUpdateCheck() {
        long now = System.currentTimeMillis();
        if (now - prefs.getLastUpdateCheckMs() < UPDATE_CHECK_INTERVAL_MS) {
            return;
        }
        mainHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) {
                    return;
                }
                prefs.setLastUpdateCheckMs(System.currentTimeMillis());
                store.checkSelfUpdate(new GitHubAppStore.UpdateCallback() {
                    @Override
                    public void onUpdateAvailable(String latestTag, String apkUrl) {
                        if (!isFinishing()) {
                            Dialogs.showUpdateAvailableDialog(LauncherActivity.this, store, latestTag, apkUrl);
                        }
                    }

                    @Override
                    public void onUpToDate(String currentVersion) {
                        DiagnosticLogger.log("UPDATE", "Up to date v" + currentVersion);
                    }

                    @Override
                    public void onError(String message) {
                        // Silent background auto-check error
                    }
                });
            }
        }, 4000L);
    }

    private void buildUi() {
        float d = getResources().getDisplayMetrics().density;
        int pad = Math.round(14f * d);
        int gap = Math.round(8f * d);

        rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        rootLayout.setPadding(pad, pad, pad, pad);

        // Top Header Row 1: Title, Connection Dot, RAM, IP, and fallback Clock (hidden when FloatingClockService is active)
        topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(gap, gap / 2, gap, gap / 2);

        titleTv = new TextView(this);
        titleTv.setText("Asser Launcher");
        titleTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(titleTv);

        statusDot = new View(this);
        int dotSize = Math.round(12f * d);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSize, dotSize);
        dotLp.setMargins(gap, 0, gap, 0);
        topBar.addView(statusDot, dotLp);

        ramTv = new TextView(this);
        ramTv.setText("RAM: -- MB");
        ramTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        ramTv.setPadding(gap, 0, gap, 0);
        topBar.addView(ramTv);

        ipTv = new TextView(this);
        ipTv.setText("IP: --");
        ipTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        ipTv.setPadding(gap, 0, gap, 0);
        topBar.addView(ipTv);

        // Flexible spacer pushes in-launcher clock cleanly to the opposite corner
        View spacer = new View(this);
        topBar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // In-launcher always-visible fallback clock + Arabic day + date
        headerClockTv = new TextView(this);
        headerClockTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        headerClockTv.setTypeface(Typeface.DEFAULT_BOLD);
        headerClockTv.setPadding(gap, 0, gap, 0);
        headerClockTv.setSingleLine(true);
        topBar.addView(headerClockTv);

        rootLayout.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Top Header Row 2: Dedicated action bar so all 4 buttons have room on 1280x720
        actionBar = new LinearLayout(this);
        actionBar.setOrientation(LinearLayout.HORIZONTAL);
        actionBar.setGravity(Gravity.CENTER_VERTICAL);
        actionBar.setPadding(gap / 2, gap / 2, gap / 2, gap);

        btnStore = makeTopButton("المتجر الخفيف", gap);
        btnClean = makeTopButton("تنظيف الرام", gap);
        btnInputs = makeTopButton("مداخل/السورس", gap);
        btnSettings = makeTopButton("الإعدادات والسجل", gap);

        btnStore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DiagnosticLogger.log("CLICK", "Store");
                Dialogs.showStoreDialog(LauncherActivity.this, store);
            }
        });
        btnClean.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DiagnosticLogger.log("CLICK", "Clean RAM");
                runCleanerAsync(true);
            }
        });
        btnInputs.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DiagnosticLogger.log("CLICK", "Source/TV one-tap");
                InputsHelper.Result res = InputsHelper.tryOpenSourceOrStockTv(LauncherActivity.this);
                if (res.launched) {
                    Toast.makeText(LauncherActivity.this, res.detail, Toast.LENGTH_SHORT).show();
                } else {
                    Dialogs.showInputsSettingsDialog(LauncherActivity.this, new Dialogs.OnStateChanged() {
                        @Override
                        public void onChanged() {
                            applyTheme();
                            updateHeaderClock();
                            updateStatusBar();
                            loadAppsAsync();
                        }
                    });
                }
            }
        });
        btnInputs.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                Dialogs.showInputsSettingsDialog(LauncherActivity.this, new Dialogs.OnStateChanged() {
                    @Override
                    public void onChanged() {
                        applyTheme();
                        updateHeaderClock();
                        updateStatusBar();
                        loadAppsAsync();
                    }
                });
                return true;
            }
        });
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DiagnosticLogger.log("CLICK", "Settings/Logs");
                Dialogs.showSettingsDialog(LauncherActivity.this, store, new Dialogs.OnStateChanged() {
                    @Override
                    public void onChanged() {
                        applyTheme();
                        updateHeaderClock();
                        updateStatusBar();
                        loadAppsAsync();
                    }
                });
            }
        });

        btnStore.setId(View.generateViewId());
        btnClean.setId(View.generateViewId());
        btnInputs.setId(View.generateViewId());
        btnSettings.setId(View.generateViewId());
        topBarBtns = new Button[]{btnStore, btnClean, btnInputs, btnSettings};

        actionBar.addView(btnStore);
        actionBar.addView(btnClean);
        actionBar.addView(btnInputs);
        actionBar.addView(btnSettings);

        rootLayout.addView(actionBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Virtualized App GridView — horizontal D-pad handled deterministically in dispatchKeyEvent()
        gridView = new GridView(this);
        gridView.setId(View.generateViewId());
        gridView.setNumColumns(NUM_COLUMNS);
        gridView.setHorizontalSpacing(Math.round(12f * d));
        gridView.setVerticalSpacing(Math.round(12f * d));
        gridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gridView.setDrawSelectorOnTop(false);
        gridView.setSelector(android.R.color.transparent);
        gridView.setCacheColorHint(Color.TRANSPARENT);
        gridView.setFocusable(true);

        adapter = new AppGridAdapter(this, iconCache);
        gridView.setAdapter(adapter);

        gridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                AppInfo info = adapter.getItem(position);
                DiagnosticLogger.log("LAUNCH", info.packageName);
                launchApp(info.packageName);
            }
        });

        gridView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                AppInfo info = adapter.getItem(position);
                showAppOptions(info);
                return true;
            }
        });

        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
        );
        glp.topMargin = gap;
        rootLayout.addView(gridView, glp);

        setContentView(rootLayout);
    }

    private Button makeTopButton(String text, int gap) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setSingleLine(true);
        b.setFocusable(true);
        int ph = Math.round(12f * getResources().getDisplayMetrics().density);
        int pv = Math.round(6f * getResources().getDisplayMetrics().density);
        b.setPadding(ph, pv, ph, pv);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.setMargins(gap / 2, 0, gap / 2, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private void applyTheme() {
        boolean dark = prefs.isDarkTheme();
        int bg = Color.parseColor(dark ? "#0D1117" : "#F1F5F9");
        int fg = Color.parseColor(dark ? "#E6EDF3" : "#0F172A");
        int sub = Color.parseColor(dark ? "#8B949E" : "#475569");
        int btnBg = dark ? R.drawable.tv_btn_dark : R.drawable.tv_btn_light;

        rootLayout.setBackgroundColor(bg);
        titleTv.setTextColor(fg);
        headerClockTv.setTextColor(dark ? Color.parseColor("#38BDF8") : Color.parseColor("#0284C7"));
        ramTv.setTextColor(sub);
        ipTv.setTextColor(sub);

        Button[] btns = {btnStore, btnClean, btnInputs, btnSettings};
        for (Button b : btns) {
            b.setBackgroundResource(btnBg);
            b.setTextColor(fg);
        }
        adapter.setDarkTheme(dark);
    }

    private void updateHeaderClock() {
        if (headerClockTv == null) {
            return;
        }
        boolean floatingEnabled = prefs.isClockEnabled();
        boolean floatingActive = floatingEnabled && FloatingClockService.isOverlayActive();
        // Show the in-launcher fallback clock ONLY when FloatingClockService is disabled or failed to attach
        headerClockTv.setVisibility(floatingActive ? View.GONE : View.VISIBLE);
        if (!floatingActive) {
            headerClockTv.setText(FloatingClockService.formatClockTime(prefs.isClock24h())
                    + "  •  " + FloatingClockService.formatArabicDayAndDate());
        }
        applyClockReservePadding(floatingEnabled);
    }

    /** Reserves empty space on the physical RIGHT edge so the Gravity.TOP|RIGHT floating clock pill never overlaps text/buttons. */
    private void applyClockReservePadding(boolean reserveForFloatingClock) {
        if (topBar == null || actionBar == null) {
            return;
        }
        float d = getResources().getDisplayMetrics().density;
        int gap = Math.round(8f * d);
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        int rightReserve = reserveForFloatingClock
                ? Math.min(Math.round(190f * d), widthPx / 4)
                : gap;
        topBar.setPadding(gap, gap / 2, rightReserve, gap / 2);
        actionBar.setPadding(gap / 2, gap / 2, reserveForFloatingClock ? rightReserve : (gap / 2), gap);
    }

    private boolean isLayoutRtl() {
        if (Build.VERSION.SDK_INT >= 17) {
            if (rootLayout != null && rootLayout.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
                return true;
            }
            return TextUtils.getLayoutDirectionFromLocale(Locale.getDefault()) == View.LAYOUT_DIRECTION_RTL;
        }
        return false;
    }

    /** Detects actual rendered horizontal direction from real GridView child X coordinates (immune to KitKat quirks). */
    private boolean isGridVisuallyRtl() {
        if (gridView != null && gridView.getChildCount() >= 2) {
            View c0 = gridView.getChildAt(0);
            View c1 = gridView.getChildAt(1);
            if (c0 != null && c1 != null && Math.abs(c0.getTop() - c1.getTop()) < 20 && c0.getLeft() != c1.getLeft()) {
                return c0.getLeft() > c1.getLeft();
            }
        }
        return isLayoutRtl();
    }

    private boolean isTopBarVisuallyRtl() {
        if (topBarBtns != null && topBarBtns.length >= 2) {
            int l0 = topBarBtns[0].getLeft();
            int l1 = topBarBtns[1].getLeft();
            if (l0 != l1) {
                return l0 > l1;
            }
        }
        return isLayoutRtl();
    }

    private int focusedTopBarIndex() {
        View f = getCurrentFocus();
        if (f == null || topBarBtns == null) {
            return -1;
        }
        for (int i = 0; i < topBarBtns.length; i++) {
            if (topBarBtns[i] == f) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getAction() == KeyEvent.ACTION_DOWN && handleNavKey(event.getKeyCode())) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    private boolean handleNavKey(int keyCode) {
        if (keyCode != KeyEvent.KEYCODE_DPAD_LEFT
                && keyCode != KeyEvent.KEYCODE_DPAD_RIGHT
                && keyCode != KeyEvent.KEYCODE_DPAD_UP
                && keyCode != KeyEvent.KEYCODE_DPAD_DOWN) {
            return false;
        }

        // 1) Focus is on top bar: navigate freely across ALL 4 buttons without stalling
        int topIdx = focusedTopBarIndex();
        if (topIdx >= 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                boolean rtl = isTopBarVisuallyRtl();
                int delta = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) ? (rtl ? 1 : -1) : (rtl ? -1 : 1);
                int next = Math.max(0, Math.min(topBarBtns.length - 1, topIdx + delta));
                if (next != topIdx) {
                    topBarBtns[next].requestFocus();
                }
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                if (adapter.getCount() > 0) {
                    int target = Math.min(topIdx, adapter.getCount() - 1);
                    gridView.requestFocus();
                    gridView.setSelection(target);
                }
                return true;
            }
            return true;
        }

        // 2) Focus is on apps grid (or no focus yet): deterministic visual horizontal movement
        int count = adapter.getCount();
        if (count <= 0) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP && topBarBtns != null && topBarBtns.length > 0) {
                topBarBtns[0].requestFocus();
                return true;
            }
            return false;
        }

        int pos = gridView.getSelectedItemPosition();
        if (pos == AdapterView.INVALID_POSITION || !gridView.hasFocus()) {
            gridView.requestFocus();
            gridView.setSelection(pos == AdapterView.INVALID_POSITION ? 0 : pos);
            return true;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            boolean rtl = isGridVisuallyRtl();
            // Right ALWAYS moves visually RIGHT; Left ALWAYS moves visually LEFT.
            int delta = (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) ? (rtl ? 1 : -1) : (rtl ? -1 : 1);
            int rowStart = (pos / NUM_COLUMNS) * NUM_COLUMNS;
            int rowEnd = Math.min(count - 1, rowStart + NUM_COLUMNS - 1);
            int target = pos + delta;
            if (target < rowStart) {
                target = rowStart;
            } else if (target > rowEnd) {
                target = rowEnd;
            }
            if (target != pos) {
                gridView.setSelection(target);
            }
            return true;
        }

        if (keyCode == KeyEvent.KEYCODE_DPAD_UP && pos < NUM_COLUMNS) {
            int topTarget = Math.min(pos, topBarBtns.length - 1);
            topBarBtns[topTarget].requestFocus();
            return true;
        }

        return false;
    }

    public void handleRemoteScroll(float dy) {
        if (gridView != null) {
            int px = Math.round(dy * getResources().getDisplayMetrics().density * 2.5f);
            gridView.smoothScrollBy(px, 120);
        }
    }

    private void registerReceivers() {
        lanStatusReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateStatusBar();
            }
        };
        IntentFilter lf = new IntentFilter(LanReceiverService.ACTION_STATUS_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(lanStatusReceiver, lf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(lanStatusReceiver, lf);
        }

        pkgReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                loadAppsAsync();
            }
        };
        IntentFilter pf = new IntentFilter();
        pf.addAction(Intent.ACTION_PACKAGE_ADDED);
        pf.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pf.addDataScheme("package");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(pkgReceiver, pf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(pkgReceiver, pf);
        }

        remoteKeyReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int kc = intent.getIntExtra(RemoteKeyDispatcher.EXTRA_KEYCODE, KeyEvent.KEYCODE_UNKNOWN);
                if (kc == KeyEvent.KEYCODE_UNKNOWN) {
                    return;
                }
                if (handleNavKey(kc)) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, kc, 0));
                dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, kc, 0));
            }
        };
        IntentFilter rf = new IntentFilter(RemoteKeyDispatcher.ACTION_REMOTE_KEY);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(remoteKeyReceiver, rf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(remoteKeyReceiver, rf);
        }

        clockErrorReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateHeaderClock();
                String err = intent.getStringExtra("error");
                if (!clockPromptShownThisSession && !isFinishing()) {
                    clockPromptShownThisSession = true;
                    Dialogs.showOverlayBlockedPrompt(LauncherActivity.this, err != null ? err : "Permission denied");
                }
            }
        };
        IntentFilter cf = new IntentFilter(FloatingClockService.ACTION_CLOCK_ERROR);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(clockErrorReceiver, cf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(clockErrorReceiver, cf);
        }

        authErrorReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String reason = intent.getStringExtra("reason");
                String fromIp = intent.getStringExtra("fromIp");
                Toast.makeText(
                        LauncherActivity.this,
                        "رفض اتصال هاتف (" + (fromIp != null ? fromIp : "?") + "): " + (reason != null ? reason : "Token mismatch"),
                        Toast.LENGTH_SHORT
                ).show();
            }
        };
        IntentFilter af = new IntentFilter(LanReceiverService.ACTION_AUTH_ERROR);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(authErrorReceiver, af, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(authErrorReceiver, af);
        }

        clockTickReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateHeaderClock();
            }
        };
        IntentFilter tf = new IntentFilter();
        tf.addAction(Intent.ACTION_TIME_TICK);
        tf.addAction(Intent.ACTION_TIME_CHANGED);
        tf.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        tf.addAction(FloatingClockService.ACTION_REFRESH);
        tf.addAction(FloatingClockService.ACTION_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(clockTickReceiver, tf, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(clockTickReceiver, tf);
        }
    }

    private void updateStatusBar() {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final BackgroundBlockerAndCleaner.MemStats mem = BackgroundBlockerAndCleaner.getMemoryStats(LauncherActivity.this);
                final String ip = NetUtil.getLocalIpv4();
                final boolean active = LanReceiverService.isRunning();
                final boolean recent = LanReceiverService.hasRecentClient();
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        ramTv.setText("RAM: " + mem.freeMb + " MB");
                        ipTv.setText(ip);
                        GradientDrawable dot = new GradientDrawable();
                        dot.setShape(GradientDrawable.OVAL);
                        if (!active) {
                            dot.setColor(Color.parseColor("#6E7681"));
                        } else if (recent) {
                            dot.setColor(Color.parseColor("#22C55E"));
                        } else {
                            dot.setColor(Color.parseColor("#38BDF8"));
                        }
                        if (Build.VERSION.SDK_INT >= 16) {
                            statusDot.setBackground(dot);
                        } else {
                            //noinspection deprecation
                            statusDot.setBackgroundDrawable(dot);
                        }
                    }
                });
            }
        });
    }

    private void loadAppsAsync() {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                long t0 = System.nanoTime();
                PackageManager pm = getPackageManager();
                Intent main = new Intent(Intent.ACTION_MAIN);
                main.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> resolved = pm.queryIntentActivities(main, 0);

                Set<String> seen = new HashSet<String>();
                Set<String> pinnedSet = prefs.getPinned();
                Set<String> hiddenSet = prefs.getHidden();
                final List<AppInfo> list = new ArrayList<AppInfo>();
                String myPkg = getPackageName();

                if (resolved != null) {
                    for (ResolveInfo ri : resolved) {
                        if (ri.activityInfo == null) {
                            continue;
                        }
                        String pkg = ri.activityInfo.packageName;
                        if (pkg == null || pkg.equals(myPkg) || seen.contains(pkg)) {
                            continue;
                        }
                        seen.add(pkg);
                        if (hiddenSet.contains(pkg)) {
                            continue;
                        }
                        CharSequence cs = ri.loadLabel(pm);
                        String label = cs != null ? cs.toString() : pkg;
                        list.add(new AppInfo(label, pkg, pinnedSet.contains(pkg), false));
                    }
                }

                final Collator collator = Collator.getInstance(Locale.getDefault());
                Collections.sort(list, new Comparator<AppInfo>() {
                    @Override
                    public int compare(AppInfo a, AppInfo b) {
                        if (a.pinned != b.pinned) {
                            return a.pinned ? -1 : 1;
                        }
                        return collator.compare(a.label, b.label);
                    }
                });
                DiagnosticLogger.logSlowOp("loadApps", t0);

                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        adapter.setItems(list);
                    }
                });
            }
        });
    }

    private void runCleanerAsync(final boolean showToast) {
        bgExecutor.execute(new Runnable() {
            @Override
            public void run() {
                final BackgroundBlockerAndCleaner.CleanResult res = BackgroundBlockerAndCleaner.cleanBackgroundProcesses(LauncherActivity.this);
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        ramTv.setText("RAM: " + res.freeAfterMb + " MB");
                        if (showToast) {
                            Toast.makeText(
                                    LauncherActivity.this,
                                    "تم إغلاق " + res.killedCount + " عملية | المتاح: " + res.freeAfterMb + " MB (تم تحرير +" + res.freedMb() + " MB)",
                                    Toast.LENGTH_SHORT
                            ).show();
                        }
                    }
                });
            }
        });
    }

    private void launchApp(String pkg) {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
            } else {
                Toast.makeText(this, "تعذر فتح التطبيق.", Toast.LENGTH_SHORT).show();
            }
        } catch (Exception e) {
            DiagnosticLogger.log("LAUNCH", "Error " + pkg + ": " + e.getMessage());
            Toast.makeText(this, "خطأ أثناء التشغيل: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showAppOptions(final AppInfo info) {
        String[] options = {
                info.pinned ? "إلغاء التثبيت من المفضلة" : "تثبيت في أعلى المفضلة ★",
                "إخفاء من الشاشة الرئيسية",
                "معلومات التطبيق",
                "إلغاء تثبيت التطبيق"
        };
        new AlertDialog.Builder(this)
                .setTitle(info.label)
                .setItems(options, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (which == 0) {
                            prefs.togglePinned(info.packageName);
                            DiagnosticLogger.log("PIN", "Toggled " + info.packageName);
                            loadAppsAsync();
                        } else if (which == 1) {
                            prefs.setHidden(info.packageName, true);
                            DiagnosticLogger.log("HIDE", "Hidden " + info.packageName);
                            loadAppsAsync();
                        } else if (which == 2) {
                            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + info.packageName));
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            startActivity(i);
                        } else if (which == 3) {
                            Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + info.packageName));
                            startActivity(i);
                        }
                    }
                })
                .setNegativeButton("إغلاق", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        RemoteKeyDispatcher.setForegroundActivity(this);
        updateHeaderClock();
        updateStatusBar();
        if (prefs.isClockEnabled()) {
            FloatingClockService.reassert(this);
        }
        runCleanerAsync(false);
    }

    @Override
    protected void onPause() {
        RemoteKeyDispatcher.clearForegroundActivity(this);
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        // Default TV Home Screen never exits on BACK
    }

    @Override
    protected void onDestroy() {
        if (lanStatusReceiver != null) {
            try {
                unregisterReceiver(lanStatusReceiver);
            } catch (Exception ignored) {
            }
        }
        if (pkgReceiver != null) {
            try {
                unregisterReceiver(pkgReceiver);
            } catch (Exception ignored) {
            }
        }
        if (remoteKeyReceiver != null) {
            try {
                unregisterReceiver(remoteKeyReceiver);
            } catch (Exception ignored) {
            }
        }
        if (clockErrorReceiver != null) {
            try {
                unregisterReceiver(clockErrorReceiver);
            } catch (Exception ignored) {
            }
        }
        if (authErrorReceiver != null) {
            try {
                unregisterReceiver(authErrorReceiver);
            } catch (Exception ignored) {
            }
        }
        if (clockTickReceiver != null) {
            try {
                unregisterReceiver(clockTickReceiver);
            } catch (Exception ignored) {
            }
        }
        bgExecutor.shutdownNow();
        store.shutdown();
        iconCache.shutdown();
        super.onDestroy();
    }
}
