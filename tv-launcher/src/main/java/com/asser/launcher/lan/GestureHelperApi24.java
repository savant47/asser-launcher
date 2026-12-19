package com.asser.launcher.lan;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.annotation.TargetApi;
import android.graphics.Path;
import android.os.Build;

/**
 * Isolated API 24+ gesture dispatcher so KitKat 4.4.4 Dalvik never verifies GestureDescription.
 */
@TargetApi(Build.VERSION_CODES.N)
final class GestureHelperApi24 {
    private GestureHelperApi24() {
    }

    static boolean tap(AccessibilityService service, float x, float y, long durationMs) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0L, Math.max(40L, durationMs));
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return service.dispatchGesture(gesture, null, null);
    }

    static boolean swipe(AccessibilityService service, float x1, float y1, float x2, float y2, long durationMs) {
        Path path = new Path();
        path.moveTo(x1, y1);
        path.lineTo(x2, y2);
        GestureDescription.StrokeDescription stroke = new GestureDescription.StrokeDescription(path, 0L, Math.max(60L, durationMs));
        GestureDescription gesture = new GestureDescription.Builder().addStroke(stroke).build();
        return service.dispatchGesture(gesture, null, null);
    }
}
