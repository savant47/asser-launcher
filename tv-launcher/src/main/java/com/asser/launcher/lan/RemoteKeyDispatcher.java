package com.asser.launcher.lan;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.asser.launcher.LauncherActivity;
import com.asser.launcher.util.DiagnosticLogger;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Dispatches LAN D-pad, navigation, and volume actions cleanly without root.
 */
public final class RemoteKeyDispatcher {
    private static volatile WeakReference<Activity> foregroundActivity = null;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private RemoteKeyDispatcher() {
    }

    public static void setForegroundActivity(Activity activity) {
        foregroundActivity = activity != null ? new WeakReference<Activity>(activity) : null;
    }

    public static void clearForegroundActivity(Activity activity) {
        WeakReference<Activity> ref = foregroundActivity;
        if (ref != null && ref.get() == activity) {
            foregroundActivity = null;
        }
    }

    public static boolean dispatch(final Context ctx, String rawKey) {
        if (rawKey == null) {
            return false;
        }
        final String key = rawKey.trim().toLowerCase(Locale.US);
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);

        if ("volume_up".equals(key)) {
            if (am != null) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                return true;
            }
            return false;
        }
        if ("volume_down".equals(key)) {
            if (am != null) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                return true;
            }
            return false;
        }
        if ("mute".equals(key)) {
            if (am != null) {
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                } else {
                    //noinspection deprecation
                    am.setStreamMute(AudioManager.STREAM_MUSIC, true);
                }
                return true;
            }
            return false;
        }

        final RemoteAccessibilityService a11y = RemoteAccessibilityService.getActive();
        if ("home".equals(key)) {
            if (a11y != null && a11y.performHome()) {
                return true;
            }
            Intent home = new Intent(ctx, LauncherActivity.class);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(home);
            return true;
        }
        if ("recents".equals(key)) {
            if (a11y != null) {
                return a11y.performRecents();
            }
            return false;
        }
        if ("back".equals(key) && foregroundActivity == null && a11y != null) {
            return a11y.performBack();
        }

        final int keyCode = mapKeyCode(key);
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            return false;
        }

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                WeakReference<Activity> ref = foregroundActivity;
                Activity act = ref != null ? ref.get() : null;
                if (act != null && !act.isFinishing()) {
                    long now = SystemClock.uptimeMillis();
                    act.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
                    act.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
                } else if (keyCode == KeyEvent.KEYCODE_BACK && a11y != null) {
                    a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                } else {
                    DiagnosticLogger.log("DPAD", "No foreground activity or A11Y for key=" + key);
                }
            }
        });
        return true;
    }

    private static int mapKeyCode(String key) {
        if ("up".equals(key)) return KeyEvent.KEYCODE_DPAD_UP;
        if ("down".equals(key)) return KeyEvent.KEYCODE_DPAD_DOWN;
        if ("left".equals(key)) return KeyEvent.KEYCODE_DPAD_LEFT;
        if ("right".equals(key)) return KeyEvent.KEYCODE_DPAD_RIGHT;
        if ("ok".equals(key) || "enter".equals(key) || "center".equals(key)) return KeyEvent.KEYCODE_DPAD_CENTER;
        if ("back".equals(key)) return KeyEvent.KEYCODE_BACK;
        if ("menu".equals(key)) return KeyEvent.KEYCODE_MENU;
        if ("play_pause".equals(key)) return KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE;
        return KeyEvent.KEYCODE_UNKNOWN;
    }
}
