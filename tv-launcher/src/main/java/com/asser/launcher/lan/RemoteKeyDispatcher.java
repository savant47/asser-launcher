package com.asser.launcher.lan;

import android.accessibilityservice.AccessibilityService;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import com.asser.launcher.LauncherActivity;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.Prefs;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Dispatches LAN D-pad, navigation, and volume actions cleanly without root,
 * returning structured DispatchResult telemetry for logging and Phone Remote UI feedback.
 */
public final class RemoteKeyDispatcher {
    public static final String ACTION_REMOTE_KEY = "com.asser.launcher.ACTION_REMOTE_KEY";
    public static final String EXTRA_KEYCODE = "extra_keycode";
    public static final String EXTRA_KEY_NAME = "extra_key_name";

    private static volatile WeakReference<Activity> foregroundActivity = null;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class DispatchResult {
        public final boolean dispatched;
        public final String method;
        public final String error;
        public final boolean a11yActive;

        public DispatchResult(boolean dispatched, String method, String error, boolean a11yActive) {
            this.dispatched = dispatched;
            this.method = method;
            this.error = error;
            this.a11yActive = a11yActive;
        }
    }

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

    public static Activity getForegroundActivity() {
        WeakReference<Activity> ref = foregroundActivity;
        Activity a = ref != null ? ref.get() : null;
        return (a != null && !a.isFinishing()) ? a : null;
    }

    public static boolean dispatchScroll(final float dy) {
        final Activity act = getForegroundActivity();
        if (act instanceof LauncherActivity) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    ((LauncherActivity) act).handleRemoteScroll(dy);
                }
            });
            return true;
        }
        return false;
    }

    public static DispatchResult dispatch(final Context ctx, String rawKey) {
        boolean a11yUp = RemoteAccessibilityService.isRunning();
        if (rawKey == null || rawKey.trim().isEmpty()) {
            return new DispatchResult(false, "none", "Empty key command", a11yUp);
        }
        final String key = rawKey.trim().toLowerCase(Locale.US);
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);

        if ("volume_up".equals(key)) {
            if (am != null) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                DiagnosticLogger.log("DPAD", "volume_up -> audio_manager");
                return new DispatchResult(true, "audio_manager", "", a11yUp);
            }
            return new DispatchResult(false, "audio_manager", "AudioManager unavailable", a11yUp);
        }
        if ("volume_down".equals(key)) {
            if (am != null) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                DiagnosticLogger.log("DPAD", "volume_down -> audio_manager");
                return new DispatchResult(true, "audio_manager", "", a11yUp);
            }
            return new DispatchResult(false, "audio_manager", "AudioManager unavailable", a11yUp);
        }
        if ("mute".equals(key)) {
            if (am != null) {
                int oldVol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                int maxVol = Math.max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
                int newVol;
                if (Build.VERSION.SDK_INT >= 23) {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                    newVol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                } else {
                    Prefs prefs = Prefs.get(ctx);
                    if (oldVol > 0) {
                        prefs.setSavedMusicVolume(oldVol);
                        newVol = 0;
                    } else {
                        int saved = prefs.getSavedMusicVolume();
                        newVol = (saved > 0 && saved <= maxVol) ? saved : Math.max(1, maxVol / 2);
                    }
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, AudioManager.FLAG_SHOW_UI);
                }
                DiagnosticLogger.log("DPAD", "mute " + oldVol + "->" + newVol + " (max=" + maxVol + ") ok=true");
                return new DispatchResult(true, "audio_manager_mute(" + oldVol + "->" + newVol + ")", "", a11yUp);
            }
            return new DispatchResult(false, "audio_manager", "AudioManager unavailable", a11yUp);
        }

        final RemoteAccessibilityService a11y = RemoteAccessibilityService.getActive();
        if ("home".equals(key)) {
            if (a11y != null && a11y.performHome()) {
                DiagnosticLogger.log("DPAD", "home -> accessibility_global");
                return new DispatchResult(true, "accessibility_global", "", true);
            }
            try {
                Intent home = new Intent(ctx, LauncherActivity.class);
                home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                ctx.startActivity(home);
                DiagnosticLogger.log("DPAD", "home -> intent_home");
                return new DispatchResult(true, "intent_home", "", a11yUp);
            } catch (Exception e) {
                DiagnosticLogger.log("DPAD", "home failed: " + e.getMessage());
                return new DispatchResult(false, "intent_home", e.getMessage(), a11yUp);
            }
        }
        if ("recents".equals(key)) {
            if (a11y != null && a11y.performRecents()) {
                DiagnosticLogger.log("DPAD", "recents -> accessibility_global");
                return new DispatchResult(true, "accessibility_global", "", true);
            }
            String err = "Accessibility disabled — enable 'تحكم Asser عن بُعد' in TV Settings > Accessibility.";
            DiagnosticLogger.log("DPAD", "recents failed: " + err);
            return new DispatchResult(false, "none", err, a11yUp);
        }

        final int keyCode = mapKeyCode(key);
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            DiagnosticLogger.log("DPAD", "unknown key=" + key);
            return new DispatchResult(false, "none", "Unknown key: " + key, a11yUp);
        }

        final Activity fg = getForegroundActivity();
        if (fg != null) {
            // Send scoped local broadcast to foreground LauncherActivity / CastPlayerActivity
            // (fallback directly to dispatchKeyEvent for non-LauncherActivity windows like CastPlayer)
            if (fg instanceof LauncherActivity) {
                Intent b = new Intent(ACTION_REMOTE_KEY);
                b.setPackage(ctx.getPackageName());
                b.putExtra(EXTRA_KEYCODE, keyCode);
                b.putExtra(EXTRA_KEY_NAME, key);
                ctx.sendBroadcast(b);
                DiagnosticLogger.log("DPAD", key + " -> local_broadcast (keyCode=" + keyCode + ")");
                return new DispatchResult(true, "local_broadcast", "", a11yUp);
            }
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    Activity act = getForegroundActivity();
                    if (act != null) {
                        long now = SystemClock.uptimeMillis();
                        act.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
                        act.dispatchKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
                    }
                }
            });
            DiagnosticLogger.log("DPAD", key + " -> activity_dispatch (" + fg.getClass().getSimpleName() + ")");
            return new DispatchResult(true, "activity_dispatch", "", a11yUp);
        }

        if ("back".equals(key) && a11y != null) {
            boolean ok = a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            DiagnosticLogger.log("DPAD", "back -> accessibility_global ok=" + ok);
            return new DispatchResult(ok, "accessibility_global", ok ? "" : "GLOBAL_ACTION_BACK failed", true);
        }

        String err = a11yUp
                ? "Inside external app: Android only allows BACK/HOME/RECENTS without root."
                : "No active Asser screen and Accessibility disabled — enable 'تحكم Asser عن بُعد' on TV.";
        DiagnosticLogger.log("DPAD", key + " not dispatched: " + err);
        return new DispatchResult(false, "none", err, a11yUp);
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
