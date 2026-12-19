package com.asser.launcher.cursor;

import android.app.Activity;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.Toast;

import com.asser.launcher.R;
import com.asser.launcher.clock.FloatingClockService;
import com.asser.launcher.lan.RemoteAccessibilityService;
import com.asser.launcher.lan.RemoteKeyDispatcher;
import com.asser.launcher.util.DiagnosticLogger;

/**
 * On-demand floating mouse cursor overlay for Phone Remote Touch Mouse.
 * Uses START_NOT_STICKY so zero RAM is consumed when inactive on 512MB KitKat hardware.
 */
public final class FloatingCursorService extends Service {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile FloatingCursorService instance;
    private static volatile boolean cursorActive = false;
    private static volatile float cursorX = 400f;
    private static volatile float cursorY = 240f;
    private static volatile int screenW = 1280;
    private static volatile int screenH = 720;

    private WindowManager windowManager;
    private ImageView cursorView;
    private WindowManager.LayoutParams params;
    private boolean viewAdded = false;
    private int cursorSizePx = 24;

    public static final class PointerResult {
        public final boolean dispatched;
        public final String method;
        public final String error;
        public final int x;
        public final int y;
        public final boolean active;

        public PointerResult(boolean dispatched, String method, String error, int x, int y, boolean active) {
            this.dispatched = dispatched;
            this.method = method;
            this.error = error;
            this.x = x;
            this.y = y;
            this.active = active;
        }
    }

    public static boolean isActive() {
        return cursorActive;
    }

    public static void setEnabled(Context ctx, boolean enable) {
        Intent i = new Intent(ctx, FloatingCursorService.class);
        if (enable) {
            try {
                ctx.startService(i);
            } catch (Exception e) {
                DiagnosticLogger.log("CURSOR", "startService failed: " + e.getMessage());
            }
        } else {
            try {
                ctx.stopService(i);
            } catch (Exception ignored) {
            }
        }
    }

    public static PointerResult handleAction(final Context ctx, final String action, float dx, float dy) {
        refreshScreenBounds(ctx);
        if ("hide".equals(action) || "stop".equals(action)) {
            setEnabled(ctx, false);
            return new PointerResult(true, "cursor_stop", "", Math.round(cursorX), Math.round(cursorY), false);
        }
        if ("toggle".equals(action)) {
            boolean next = !cursorActive;
            setEnabled(ctx, next);
            return new PointerResult(true, next ? "cursor_show" : "cursor_hide", "", Math.round(cursorX), Math.round(cursorY), next);
        }
        if ("show".equals(action) || "start".equals(action)) {
            if (!FloatingClockService.canDrawOverlay(ctx) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                return new PointerResult(false, "none", "Overlay permission blocked on TV", Math.round(cursorX), Math.round(cursorY), false);
            }
            setEnabled(ctx, true);
            return new PointerResult(true, "cursor_show", "", Math.round(cursorX), Math.round(cursorY), true);
        }

        if ("move".equals(action)) {
            if (!cursorActive) {
                setEnabled(ctx, true);
            }
            cursorX = clamp(cursorX + dx, 0f, Math.max(1f, screenW - 8f));
            cursorY = clamp(cursorY + dy, 0f, Math.max(1f, screenH - 8f));
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    FloatingCursorService svc = instance;
                    if (svc != null) {
                        svc.updatePosition();
                    }
                }
            });
            return new PointerResult(true, "cursor_move", "", Math.round(cursorX), Math.round(cursorY), true);
        }

        if ("tap".equals(action) || "click".equals(action) || "long_press".equals(action)) {
            final boolean isLong = "long_press".equals(action);
            final float tx = cursorX;
            final float ty = cursorY;

            // 1) Cross-app gesture on Android 7.0+ (API 24+) via RemoteAccessibilityService
            RemoteAccessibilityService a11y = RemoteAccessibilityService.getActive();
            if (Build.VERSION.SDK_INT >= 24 && a11y != null) {
                boolean ok = a11y.dispatchTap(tx, ty, isLong ? 650L : 80L);
                DiagnosticLogger.log("CURSOR", action + " @ (" + Math.round(tx) + "," + Math.round(ty) + ") a11y=" + ok);
                return new PointerResult(ok, "accessibility_gesture", ok ? "" : "Gesture dispatch failed", Math.round(tx), Math.round(ty), cursorActive);
            }

            // 2) Fallback: synthetic MotionEvent on foreground Activity (works in-app on KitKat API 19!)
            final Activity act = RemoteKeyDispatcher.getForegroundActivity();
            if (act != null && !act.isFinishing()) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        final long downTime = SystemClock.uptimeMillis();
                        MotionEvent down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, tx, ty, 0);
                        act.dispatchTouchEvent(down);
                        down.recycle();
                        long delay = isLong ? 650L : 60L;
                        MAIN.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                long upTime = SystemClock.uptimeMillis();
                                MotionEvent up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, tx, ty, 0);
                                act.dispatchTouchEvent(up);
                                up.recycle();
                            }
                        }, delay);
                    }
                });
                DiagnosticLogger.log("CURSOR", action + " @ (" + Math.round(tx) + "," + Math.round(ty) + ") in_app_touch");
                return new PointerResult(true, "activity_touch", "", Math.round(tx), Math.round(ty), cursorActive);
            }

            String err = Build.VERSION.SDK_INT < 24
                    ? "KitKat 4.4 allows cursor tap inside Asser Launcher only (no API 24+ Accessibility gestures)."
                    : "Enable 'تحكم Asser عن بُعد' in TV Accessibility settings for cross-app tap.";
            DiagnosticLogger.log("CURSOR", action + " blocked: " + err);
            showFallbackToast(ctx, err);
            return new PointerResult(false, "none", err, Math.round(tx), Math.round(ty), cursorActive);
        }

        if ("scroll".equals(action)) {
            final float scrollDy = dy;
            RemoteAccessibilityService a11y = RemoteAccessibilityService.getActive();
            if (Build.VERSION.SDK_INT >= 24 && a11y != null) {
                float endY = clamp(cursorY + scrollDy * 3f, 20f, Math.max(40f, screenH - 20f));
                boolean ok = a11y.dispatchSwipe(cursorX, cursorY, cursorX, endY, 180L);
                return new PointerResult(ok, "accessibility_swipe", ok ? "" : "Swipe failed", Math.round(cursorX), Math.round(cursorY), cursorActive);
            }
            if (RemoteKeyDispatcher.dispatchScroll(scrollDy)) {
                return new PointerResult(true, "in_app_scroll", "", Math.round(cursorX), Math.round(cursorY), cursorActive);
            }
            String err = Build.VERSION.SDK_INT < 24
                    ? "Scroll works inside Asser Launcher on Android 4.4.4."
                    : "Enable Accessibility service for cross-app scroll.";
            showFallbackToast(ctx, err);
            return new PointerResult(false, "none", err, Math.round(cursorX), Math.round(cursorY), cursorActive);
        }

        return new PointerResult(false, "none", "Unknown pointer action: " + action, Math.round(cursorX), Math.round(cursorY), cursorActive);
    }

    private static void showFallbackToast(final Context ctx, final String msg) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(ctx.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static void refreshScreenBounds(Context ctx) {
        try {
            WindowManager wm = (WindowManager) ctx.getSystemService(WINDOW_SERVICE);
            if (wm != null) {
                DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getMetrics(dm);
                if (dm.widthPixels > 0 && dm.heightPixels > 0) {
                    screenW = dm.widthPixels;
                    screenH = dm.heightPixels;
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static float clamp(float val, float min, float max) {
        if (val < min) return min;
        if (val > max) return max;
        return val;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        refreshScreenBounds(this);
        cursorX = screenW / 2f;
        cursorY = screenH / 2f;
        float d = getResources().getDisplayMetrics().density;
        cursorSizePx = Math.max(18, Math.round(22f * d));
        addCursorOverlay();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!viewAdded) {
            addCursorOverlay();
        }
        return START_NOT_STICKY;
    }

    private void addCursorOverlay() {
        if (windowManager == null || viewAdded) {
            return;
        }
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.cursor_pointer);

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

        for (int overlayType : candidateTypes) {
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                    cursorSizePx,
                    cursorSizePx,
                    overlayType,
                    flags,
                    PixelFormat.TRANSLUCENT
            );
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            lp.x = Math.round(cursorX - cursorSizePx / 2f);
            lp.y = Math.round(cursorY - cursorSizePx / 2f);
            try {
                windowManager.addView(iv, lp);
                cursorView = iv;
                params = lp;
                viewAdded = true;
                cursorActive = true;
                DiagnosticLogger.log("CURSOR", "Cursor overlay added type=" + overlayType);
                return;
            } catch (Exception e) {
                DiagnosticLogger.log("CURSOR", "addView FAIL type=" + overlayType + ": " + e.getMessage());
            }
        }
        cursorActive = false;
        stopSelf();
    }

    private void updatePosition() {
        if (!viewAdded || windowManager == null || cursorView == null || params == null) {
            return;
        }
        params.x = Math.round(clamp(cursorX - cursorSizePx / 2f, 0f, Math.max(0f, screenW - cursorSizePx)));
        params.y = Math.round(clamp(cursorY - cursorSizePx / 2f, 0f, Math.max(0f, screenH - cursorSizePx)));
        try {
            windowManager.updateViewLayout(cursorView, params);
        } catch (Exception e) {
            DiagnosticLogger.log("CURSOR", "updateViewLayout err: " + e.getMessage());
        }
    }

    @Override
    public void onDestroy() {
        cursorActive = false;
        instance = null;
        if (viewAdded && windowManager != null && cursorView != null) {
            try {
                windowManager.removeView(cursorView);
            } catch (Exception ignored) {
            }
            viewAdded = false;
            cursorView = null;
        }
        DiagnosticLogger.log("CURSOR", "FloatingCursorService stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
