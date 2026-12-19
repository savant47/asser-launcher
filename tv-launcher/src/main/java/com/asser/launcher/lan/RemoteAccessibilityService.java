package com.asser.launcher.lan;

import android.accessibilityservice.AccessibilityService;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;

import com.asser.launcher.util.DiagnosticLogger;

import java.lang.ref.WeakReference;

/**
 * Optional ultra-light AccessibilityService allowing global BACK/HOME/RECENTS
 * and API 24+ cross-app pointer tap/scroll gestures.
 */
public final class RemoteAccessibilityService extends AccessibilityService {
    private static volatile WeakReference<RemoteAccessibilityService> activeRef = null;

    public static RemoteAccessibilityService getActive() {
        WeakReference<RemoteAccessibilityService> ref = activeRef;
        return ref != null ? ref.get() : null;
    }

    public static boolean isRunning() {
        return getActive() != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        activeRef = new WeakReference<RemoteAccessibilityService>(this);
        DiagnosticLogger.log("A11Y", "RemoteAccessibilityService connected");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally no-op: zero CPU/RAM overhead
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onDestroy() {
        activeRef = null;
        DiagnosticLogger.log("A11Y", "RemoteAccessibilityService disconnected");
        super.onDestroy();
    }

    public boolean performBack() {
        return performGlobalAction(GLOBAL_ACTION_BACK);
    }

    public boolean performHome() {
        return performGlobalAction(GLOBAL_ACTION_HOME);
    }

    public boolean performRecents() {
        return performGlobalAction(GLOBAL_ACTION_RECENTS);
    }

    public boolean dispatchTap(float x, float y, long durationMs) {
        if (Build.VERSION.SDK_INT < 24) {
            return false;
        }
        try {
            return GestureHelperApi24.tap(this, x, y, durationMs);
        } catch (Exception e) {
            DiagnosticLogger.log("A11Y", "dispatchTap err: " + e.getMessage());
            return false;
        }
    }

    public boolean dispatchSwipe(float x1, float y1, float x2, float y2, long durationMs) {
        if (Build.VERSION.SDK_INT < 24) {
            return false;
        }
        try {
            return GestureHelperApi24.swipe(this, x1, y1, x2, y2, durationMs);
        } catch (Exception e) {
            DiagnosticLogger.log("A11Y", "dispatchSwipe err: " + e.getMessage());
            return false;
        }
    }
}
