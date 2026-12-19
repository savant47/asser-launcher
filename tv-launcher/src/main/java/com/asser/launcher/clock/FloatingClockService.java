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
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.asser.launcher.R;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.Prefs;

import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Permanent ultra-light top-right floating clock + Arabic day + date overlay (<2MB RAM).
 * On API 19-25 (CVTE_MSD338), prefers TYPE_SYSTEM_ALERT (2003) -> TYPE_PHONE (2002) -> TYPE_SYSTEM_OVERLAY (2006)
 * because type=2006 can addView OK yet render invisible on CVTE firmware.
 */
public final class FloatingClockService extends Service {
    public static final String ACTION_REFRESH = "com.asser.launcher.ACTION_CLOCK_REFRESH";
    public static final String ACTION_REASSERT = "com.asser.launcher.ACTION_CLOCK_REASSERT";
    public static final String ACTION_CLOCK_ERROR = "com.asser.launcher.ACTION_CLOCK_ERROR";
    public static final String ACTION_STATE_CHANGED = "com.asser.launcher.ACTION_CLOCK_STATE";
    private static final int OP_SYSTEM_ALERT_WINDOW = 24;

    public static final int TYPE_AUTO = 0;
    public static final int TYPE_ALERT = 2003;   // TYPE_SYSTEM_ALERT
    public static final int TYPE_PHONE_WIN = 2002; // TYPE_PHONE
    public static final int TYPE_OVERLAY = 2006; // TYPE_SYSTEM_OVERLAY

    private static volatile boolean overlayActive = false;
    private static volatile int activeWindowType = -1;
    private static volatile String lastStatus = "idle";
    private static volatile boolean overlayBlocked = false;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private LinearLayout clockContainer;
    private TextView timeView;
    private TextView dateView;
    private boolean viewAdded = false;
    private BroadcastReceiver tickReceiver;

    public static boolean isOverlayActive() {
        return overlayActive;
    }

    public static int getActiveWindowType() {
        return activeWindowType;
    }

    public static boolean isOverlayBlocked() {
        return overlayBlocked;
    }

    public static String getLastStatus() {
        return lastStatus;
    }

    public static String formatTypeName(int type) {
        if (type == TYPE_AUTO) return "تلقائي (2003→2002→2006)";
        if (type == TYPE_ALERT) return "2003 (SYSTEM_ALERT)";
        if (type == TYPE_PHONE_WIN) return "2002 (PHONE)";
        if (type == TYPE_OVERLAY) return "2006 (SYSTEM_OVERLAY)";
        return String.valueOf(type);
    }

    public static String formatClockTime(boolean use24h) {
        String pattern = use24h ? "HH:mm" : "hh:mm";
        return new SimpleDateFormat(pattern, Locale.US).format(new Date());
    }

    public static String formatArabicDayAndDate() {
        Date now = new Date();
        String dayAr = new SimpleDateFormat("EEEE", new Locale("ar")).format(now);
        String dateNum = new SimpleDateFormat("yyyy/MM/dd", Locale.US).format(now);
        return dayAr + "  " + dateNum;
    }

    public static boolean canDrawOverlay(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(ctx);
        }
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

    public static void reassert(Context ctx) {
        if (!Prefs.get(ctx).isClockEnabled()) {
            return;
        }
        Intent intent = new Intent(ctx, FloatingClockService.class);
        intent.setAction(ACTION_REASSERT);
        try {
            ctx.startService(intent);
        } catch (Exception e) {
            DiagnosticLogger.log("CLOCK", "reassert startService failed: " + e.getMessage());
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
        DiagnosticLogger.log("CLOCK", "Created (active=" + viewAdded + ", type=" + activeWindowType + ", status=" + lastStatus + ")");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.get(this).isClockEnabled()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_REASSERT.equals(action) || !viewAdded) {
            removeOverlayView();
            setupOverlay();
        }
        updateTimeText();
        return START_STICKY;
    }

    private int[] buildCandidateTypes() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return new int[]{WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY};
        }
        int preferred = Prefs.get(this).getClockWindowType();
        //noinspection deprecation
        int[] defaults = new int[]{
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,   // 2003 — renders reliably on CVTE_MSD338
                WindowManager.LayoutParams.TYPE_PHONE,          // 2002
                WindowManager.LayoutParams.TYPE_SYSTEM_OVERLAY  // 2006
        };
        if (preferred == TYPE_AUTO) {
            return defaults;
        }
        List<Integer> ordered = new ArrayList<Integer>();
        ordered.add(preferred);
        for (int t : defaults) {
            if (t != preferred) {
                ordered.add(t);
            }
        }
        int[] out = new int[ordered.size()];
        for (int i = 0; i < ordered.size(); i++) {
            out[i] = ordered.get(i);
        }
        return out;
    }

    private void setupOverlay() {
        if (windowManager == null || viewAdded) {
            return;
        }
        boolean allowed = canDrawOverlay(this);
        if (!allowed) {
            overlayBlocked = true;
            overlayActive = false;
            activeWindowType = -1;
            lastStatus = "overlay_permission_blocked";
            DiagnosticLogger.log("CLOCK", "Blocked by overlay permission / AppOps (SDK " + Build.VERSION.SDK_INT + ")");
            broadcastError(lastStatus);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                return;
            }
        }

        DisplayMetrics dm = getResources().getDisplayMetrics();
        float density = dm.density;
        int padH = Math.round(14f * density);
        int padV = Math.round(7f * density);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(padH, padV, padH, padV);
        box.setBackgroundResource(R.drawable.clock_pill_bg);
        if (Build.VERSION.SDK_INT >= 21) {
            box.setElevation(10f * density);
        }

        TextView tvTime = new TextView(this);
        tvTime.setTextColor(Color.WHITE);
        tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f);
        tvTime.setTypeface(Typeface.DEFAULT_BOLD);
        tvTime.setIncludeFontPadding(false);
        tvTime.setSingleLine(true);
        tvTime.setGravity(Gravity.CENTER);
        tvTime.setText(formatClockTime(Prefs.get(this).isClock24h()));
        box.addView(tvTime);

        TextView tvDate = new TextView(this);
        tvDate.setTextColor(Color.parseColor("#E6EDF3"));
        tvDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        tvDate.setTypeface(Typeface.DEFAULT_BOLD);
        tvDate.setIncludeFontPadding(false);
        tvDate.setSingleLine(true);
        tvDate.setGravity(Gravity.CENTER);
        tvDate.setText(formatArabicDayAndDate());
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        dlp.topMargin = Math.round(2f * density);
        box.addView(tvDate, dlp);

        int[] candidateTypes = buildCandidateTypes();
        // Explicitly NO FLAG_LAYOUT_NO_LIMITS so CVTE compositor never clips off-screen
        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;

        StringBuilder errs = new StringBuilder();
        for (final int overlayType : candidateTypes) {
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType,
                    flags,
                    PixelFormat.TRANSLUCENT
            );
            // Strictly pinned to TOP-RIGHT (explicit pixel offsets x=24, y=20)
            params.gravity = Gravity.TOP | Gravity.RIGHT;
            params.x = 24;
            params.y = 20;

            try {
                windowManager.addView(box, params);
                clockContainer = box;
                timeView = tvTime;
                dateView = tvDate;
                viewAdded = true;
                overlayActive = true;
                overlayBlocked = false;
                activeWindowType = overlayType;
                lastStatus = "ok_type_" + overlayType;
                box.setVisibility(View.VISIBLE);
                DiagnosticLogger.log("CLOCK", "addView OK type=" + overlayType
                        + " pos=(TR x=24,y=20)"
                        + " screen=" + dm.widthPixels + "x" + dm.heightPixels
                        + " vis=" + box.getVisibility());
                broadcastStateChanged(true);
                final View addedView = box;
                mainHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (clockContainer == addedView && viewAdded) {
                            DiagnosticLogger.log("CLOCK", "measure type=" + overlayType
                                    + " measured=" + addedView.getMeasuredWidth() + "x" + addedView.getMeasuredHeight()
                                    + " laid=" + addedView.getWidth() + "x" + addedView.getHeight()
                                    + " vis=" + addedView.getVisibility()
                                    + " winVis=" + addedView.getWindowVisibility());
                        }
                    }
                }, 300L);
                return;
            } catch (Exception e) {
                errs.append("type ").append(overlayType).append(": ")
                        .append(e.getClass().getSimpleName()).append("(").append(e.getMessage()).append("); ");
                DiagnosticLogger.log("CLOCK", "addView FAIL type=" + overlayType + " err=" + e.getMessage());
            }
        }

        overlayActive = false;
        activeWindowType = -1;
        overlayBlocked = true;
        lastStatus = errs.length() > 0 ? errs.toString() : "addView_failed";
        broadcastStateChanged(false);
        broadcastError(lastStatus);
    }

    private void broadcastStateChanged(boolean active) {
        Intent i = new Intent(ACTION_STATE_CHANGED);
        i.setPackage(getPackageName());
        i.putExtra("active", active);
        sendBroadcast(i);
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
        if (timeView != null) {
            timeView.setText(formatClockTime(Prefs.get(this).isClock24h()));
        }
        if (dateView != null) {
            dateView.setText(formatArabicDayAndDate());
        }
    }

    private void removeOverlayView() {
        boolean wasActive = overlayActive;
        if (viewAdded && windowManager != null && clockContainer != null) {
            try {
                windowManager.removeView(clockContainer);
            } catch (Exception ignored) {
            }
        }
        viewAdded = false;
        overlayActive = false;
        activeWindowType = -1;
        clockContainer = null;
        timeView = null;
        dateView = null;
        if (wasActive) {
            broadcastStateChanged(false);
        }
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
        removeOverlayView();
        DiagnosticLogger.log("CLOCK", "FloatingClockService stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
