package com.asser.launcher.clock;

import android.app.AppOpsManager;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

import com.asser.launcher.R;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.Prefs;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Permanent ultra-light top-right floating clock overlay (<2MB RAM).
 * Updates strictly once per minute via ACTION_TIME_TICK (zero polling).
 * Includes KitKat AppOps check and overlay window-type fallbacks for CVTE_MSD338 ROMs.
 */
public final class FloatingClockService extends Service {
    public static final String ACTION_REFRESH = "com.asser.launcher.ACTION_CLOCK_REFRESH";
    public static final String ACTION_CLOCK_ERROR = "com.asser.launcher.ACTION_CLOCK_ERROR";
    private static final int OP_SYSTEM_ALERT_WINDOW = 24;

    private static volatile boolean overlayActive = false;
    private static volatile String lastStatus = "idle";
    private static volatile boolean overlayBlocked = false;

    private WindowManager windowManager;
    private TextView clockView;
    private boolean viewAdded = false;
    private BroadcastReceiver tickReceiver;

    public static boolean isOverlayActive() {
        return overlayActive;
    }

    public static boolean isOverlayBlocked() {
        return overlayBlocked;
    }

    public static String getLastStatus() {
        return lastStatus;
    }

    public static boolean canDrawOverlay(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(ctx);
        }
        // Check KitKat (API 19-22) AppOpsManager OP_SYSTEM_ALERT_WINDOW via reflection
        try {
            AppOpsManager ops = (AppOpsManager) ctx.getSystemService(Context.APP_OPS_SERVICE);
            if (ops != null) {
                Method m = AppOpsManager.class.getMethod("checkOpNoThrow", int.class, int.class, String.class);
                Object res = m.invoke(ops, OP_SYSTEM_ALERT_WINDOW, android.os.Process.myUid(), ctx.getPackageName());
                if (res instanceof Integer) {
                    int mode = (Integer) res;
                    DiagnosticLogger.log("CLOCK", "AppOps OP_SYSTEM_ALERT_WINDOW mode=" + mode);
                    return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT;
                }
            }
        } catch (Exception e) {
            DiagnosticLogger.log("CLOCK", "AppOps check unavailable: " + e.getMessage());
        }
        return true;
    }

    public static void openOverlaySettings(Context ctx) {
        try {
            Intent intent;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.getPackageName()));
            } else {
                intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.getPackageName()));
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(intent);
        } catch (Exception e) {
            DiagnosticLogger.log("CLOCK", "openOverlaySettings failed: " + e.getMessage());
        }
    }

    public static void startOrStop(Context ctx, boolean enable) {
        Intent intent = new Intent(ctx, FloatingClockService.class);
        if (enable) {
            try {
                ctx.startService(intent);
            } catch (Exception e) {
                lastStatus = "startService failed: " + e.getMessage();
                DiagnosticLogger.log("CLOCK", lastStatus);
            }
        } else {
            try {
                ctx.stopService(intent);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        if (!Prefs.get(this).isClockEnabled()) {
            stopSelf();
            return;
        }
        setupOverlay();
        registerTickReceiver();
        updateTimeText();
        DiagnosticLogger.log("CLOCK", "FloatingClockService created (active=" + viewAdded + ", status=" + lastStatus + ")");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.get(this).isClockEnabled()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!viewAdded) {
            setupOverlay();
        }
        updateTimeText();
        return START_STICKY;
    }

    private void setupOverlay() {
        if (windowManager == null || viewAdded) {
            return;
        }
        boolean allowed = canDrawOverlay(this);
        if (!allowed) {
            overlayBlocked = true;
            overlayActive = false;
            lastStatus = "overlay_permission_blocked";
            DiagnosticLogger.log("CLOCK", "Blocked by overlay permission / AppOps (SDK " + Build.VERSION.SDK_INT + ")");
            broadcastError(lastStatus);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                return;
            }
            // On KitKat AppOps may report ignored even for system-trusted or TYPE_TOAST; still try fallback below.
        }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        float density = dm.density;
        int padH = Math.round(14f * density);
        int padV = Math.round(6f * density);

        TextView tv = new TextView(this);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(padH, padV, padH, padV);
        tv.setBackgroundResource(R.drawable.clock_pill_bg);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);
        if (Build.VERSION.SDK_INT >= 21) {
            tv.setElevation(8f * density);
        }

        int[] candidateTypes;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            candidateTypes = new int[]{WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY};
        } else {
            //noinspection deprecation
            candidateTypes = new int[]{
                    WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY,
                    WindowManager.LayoutParams.TYPE_PHONE,
                    WindowManager.LayoutParams.TYPE_TOAST
            };
        }

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

        StringBuilder errs = new StringBuilder();
        for (int overlayType : candidateTypes) {
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    flags,
                    PixelFormat.TRANSLUCENT
            );
            // Strictly pinned to TOP-RIGHT with overscan-safe margins regardless of RTL
            params.gravity = Gravity.TOP | Gravity.RIGHT;
            params.x = Math.round(24f * density);
            params.y = Math.round(20f * density);

            try {
                windowManager.addView(tv, params);
                clockView = tv;
                viewAdded = true;
                overlayActive = true;
                overlayBlocked = false;
                lastStatus = "ok_type_" + overlayType;
                DiagnosticLogger.log("CLOCK", "addView OK type=" + overlayType
                        + " pos=(TR " + params.x + "," + params.y + ")"
                        + " screen=" + dm.widthPixels + "x" + dm.heightPixels);
                return;
            } catch (Exception e) {
                errs.append("type ").append(overlayType).append(": ").append(e.getClass().getSimpleName())
                        .append("(").append(e.getMessage()).append("); ");
                DiagnosticLogger.log("CLOCK", "addView FAIL type=" + overlayType + " err=" + e.getMessage());
            }
        }

        overlayActive = false;
        overlayBlocked = true;
        lastStatus = errs.length() > 0 ? errs.toString() : "addView_failed";
        broadcastError(lastStatus);
    }

    private void broadcastError(String msg) {
        Intent i = new Intent(ACTION_CLOCK_ERROR);
        i.setPackage(getPackageName());
        i.putExtra("error", msg);
        sendBroadcast(i);
    }

    private void registerTickReceiver() {
        if (tickReceiver != null) {
            return;
        }
        tickReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                updateTimeText();
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_TIME_TICK);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(ACTION_REFRESH);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(tickReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(tickReceiver, filter);
        }
    }

    private void updateTimeText() {
        if (clockView == null) {
            return;
        }
        boolean use24h = Prefs.get(this).isClock24h();
        String pattern = use24h ? "HH:mm" : "hh:mm";
        SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.US);
        clockView.setText(fmt.format(new Date()));
    }

    @Override
    public void onDestroy() {
        overlayActive = false;
        if (tickReceiver != null) {
            try {
                unregisterReceiver(tickReceiver);
            } catch (Exception ignored) {
            }
            tickReceiver = null;
        }
        if (viewAdded && windowManager != null && clockView != null) {
            try {
                windowManager.removeView(clockView);
            } catch (Exception ignored) {
            }
            viewAdded = false;
            clockView = null;
        }
        DiagnosticLogger.log("CLOCK", "FloatingClockService stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
