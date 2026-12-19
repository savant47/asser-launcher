package com.asser.launcher.clock;

import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.TextView;

import com.asser.launcher.R;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.Prefs;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Permanent ultra-light top-right floating clock overlay (<2MB RAM).
 * Updates strictly once per minute via ACTION_TIME_TICK (zero polling).
 */
public final class FloatingClockService extends Service {
    public static final String ACTION_REFRESH = "com.asser.launcher.ACTION_CLOCK_REFRESH";

    private WindowManager windowManager;
    private TextView clockView;
    private boolean viewAdded = false;
    private BroadcastReceiver tickReceiver;

    public static void startOrStop(Context ctx, boolean enable) {
        Intent intent = new Intent(ctx, FloatingClockService.class);
        if (enable) {
            try {
                ctx.startService(intent);
            } catch (Exception e) {
                DiagnosticLogger.log("CLOCK", "startService failed: " + e.getMessage());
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
        DiagnosticLogger.log("CLOCK", "FloatingClockService started");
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            DiagnosticLogger.log("CLOCK", "Overlay permission missing (API 23+)");
            return;
        }

        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(12f * density);
        int padV = Math.round(5f * density);

        TextView tv = new TextView(this);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(padH, padV, padH, padV);
        tv.setBackgroundResource(R.drawable.clock_pill_bg);
        tv.setIncludeFontPadding(false);
        tv.setSingleLine(true);

        int overlayType;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            overlayType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        } else {
            //noinspection deprecation
            overlayType = WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY;
        }

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                flags,
                PixelFormat.TRANSLUCENT
        );
        // Strictly pinned to TOP-RIGHT regardless of RTL layout direction
        params.gravity = Gravity.TOP | Gravity.RIGHT;
        params.x = Math.round(14f * density);
        params.y = Math.round(12f * density);

        try {
            windowManager.addView(tv, params);
            clockView = tv;
            viewAdded = true;
        } catch (Exception e) {
            DiagnosticLogger.log("CLOCK", "addView failed: " + e.getMessage());
        }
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
