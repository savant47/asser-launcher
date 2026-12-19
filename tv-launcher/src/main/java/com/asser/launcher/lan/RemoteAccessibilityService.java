package com.asser.launcher.lan;

import android.accessibilityservice.AccessibilityService;
import android.view.accessibility.AccessibilityEvent;

import com.asser.launcher.util.DiagnosticLogger;

import java.lang.ref.WeakReference;

/**
 * Optional ultra-light AccessibilityService allowing LAN remote BACK/HOME/RECENTS globally across all apps.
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
}
