package com.asser.launcher.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Lightweight SharedPreferences cache. Reads happen from memory; writes use apply() off the UI critical path.
 */
public final class Prefs {
    private static final String PREF_NAME = "asser_launcher_prefs";

    private static final String KEY_EMAIL = "account_email";
    private static final String KEY_TOKEN = "account_token";
    private static final String KEY_CLOCK_ENABLED = "clock_enabled";
    private static final String KEY_CLOCK_24H = "clock_24h";
    private static final String KEY_CLOCK_WINDOW_TYPE = "clock_window_type";
    private static final String KEY_SAVED_MUSIC_VOL = "saved_music_vol";
    private static final String KEY_LAN_ENABLED = "lan_enabled";
    private static final String KEY_DARK_THEME = "dark_theme";
    private static final String KEY_DEVICE_NAME = "device_name";
    private static final String KEY_BOOTSTRAP_SHOWN = "bootstrap_shown";
    private static final String KEY_PINNED = "pinned_pkgs";
    private static final String KEY_HIDDEN = "hidden_pkgs";
    private static final String KEY_LAST_UPDATE_CHECK = "last_update_check_ms";

    private final SharedPreferences sp;
    private volatile String email;
    private volatile String token;
    private volatile boolean clockEnabled;
    private volatile boolean clock24h;
    private volatile int clockWindowType;
    private volatile int savedMusicVolume;
    private volatile boolean lanEnabled;
    private volatile boolean darkTheme;
    private volatile String deviceName;
    private volatile boolean bootstrapShown;
    private volatile Set<String> pinned;
    private volatile Set<String> hidden;
    private volatile long lastUpdateCheckMs;

    private static volatile Prefs instance;

    public static Prefs get(Context ctx) {
        if (instance == null) {
            synchronized (Prefs.class) {
                if (instance == null) {
                    instance = new Prefs(ctx.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private Prefs(Context ctx) {
        sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        email = sp.getString(KEY_EMAIL, "");
        token = sp.getString(KEY_TOKEN, "");
        clockEnabled = sp.getBoolean(KEY_CLOCK_ENABLED, true);
        clock24h = sp.getBoolean(KEY_CLOCK_24H, false);
        clockWindowType = sp.getInt(KEY_CLOCK_WINDOW_TYPE, 0);
        savedMusicVolume = sp.getInt(KEY_SAVED_MUSIC_VOL, -1);
        lanEnabled = sp.getBoolean(KEY_LAN_ENABLED, true);
        darkTheme = sp.getBoolean(KEY_DARK_THEME, true);
        String defaultName = Build.MODEL != null && !Build.MODEL.isEmpty() ? Build.MODEL : "Asser TV";
        deviceName = sp.getString(KEY_DEVICE_NAME, defaultName);
        bootstrapShown = sp.getBoolean(KEY_BOOTSTRAP_SHOWN, false);
        pinned = new HashSet<String>(sp.getStringSet(KEY_PINNED, Collections.<String>emptySet()));
        hidden = new HashSet<String>(sp.getStringSet(KEY_HIDDEN, Collections.<String>emptySet()));
        lastUpdateCheckMs = sp.getLong(KEY_LAST_UPDATE_CHECK, 0L);
    }

    public String getEmail() {
        return email;
    }

    public String getToken() {
        return token;
    }

    public String getTokenPrefix() {
        String t = token;
        if (t == null || t.isEmpty()) {
            return "(empty)";
        }
        return t.length() > 8 ? t.substring(0, 8) : t;
    }

    public long getLastUpdateCheckMs() {
        return lastUpdateCheckMs;
    }

    public void setLastUpdateCheckMs(long ms) {
        lastUpdateCheckMs = ms;
        sp.edit().putLong(KEY_LAST_UPDATE_CHECK, ms).apply();
    }

    public void setEmail(String newEmail) {
        String clean = newEmail == null ? "" : newEmail.trim();
        String newToken = CryptoUtil.accountToken(clean);
        email = clean;
        token = newToken;
        sp.edit().putString(KEY_EMAIL, clean).putString(KEY_TOKEN, newToken).apply();
    }

    public boolean isClockEnabled() {
        return clockEnabled;
    }

    public void setClockEnabled(boolean enabled) {
        clockEnabled = enabled;
        sp.edit().putBoolean(KEY_CLOCK_ENABLED, enabled).apply();
    }

    public boolean isClock24h() {
        return clock24h;
    }

    public void setClock24h(boolean use24h) {
        clock24h = use24h;
        sp.edit().putBoolean(KEY_CLOCK_24H, use24h).apply();
    }

    /** 0 = auto cascade (2003 -> 2002 -> 2006), or explicit 2003 / 2002 / 2006. */
    public int getClockWindowType() {
        return clockWindowType;
    }

    public void setClockWindowType(int type) {
        clockWindowType = type;
        sp.edit().putInt(KEY_CLOCK_WINDOW_TYPE, type).apply();
    }

    public int getSavedMusicVolume() {
        return savedMusicVolume;
    }

    public void setSavedMusicVolume(int vol) {
        savedMusicVolume = vol;
        sp.edit().putInt(KEY_SAVED_MUSIC_VOL, vol).apply();
    }

    public boolean isLanEnabled() {
        return lanEnabled;
    }

    public void setLanEnabled(boolean enabled) {
        lanEnabled = enabled;
        sp.edit().putBoolean(KEY_LAN_ENABLED, enabled).apply();
    }

    public boolean isDarkTheme() {
        return darkTheme;
    }

    public void setDarkTheme(boolean dark) {
        darkTheme = dark;
        sp.edit().putBoolean(KEY_DARK_THEME, dark).apply();
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String name) {
        String clean = (name == null || name.trim().isEmpty()) ? "Asser TV" : name.trim();
        deviceName = clean;
        sp.edit().putString(KEY_DEVICE_NAME, clean).apply();
    }

    public boolean isBootstrapShown() {
        return bootstrapShown;
    }

    public void setBootstrapShown(boolean shown) {
        bootstrapShown = shown;
        sp.edit().putBoolean(KEY_BOOTSTRAP_SHOWN, shown).apply();
    }

    public synchronized Set<String> getPinned() {
        return new HashSet<String>(pinned);
    }

    public synchronized boolean isPinned(String pkg) {
        return pinned.contains(pkg);
    }

    public synchronized void togglePinned(String pkg) {
        Set<String> copy = new HashSet<String>(pinned);
        if (copy.contains(pkg)) {
            copy.remove(pkg);
        } else {
            copy.add(pkg);
        }
        pinned = copy;
        sp.edit().putStringSet(KEY_PINNED, new HashSet<String>(copy)).apply();
    }

    public synchronized Set<String> getHidden() {
        return new HashSet<String>(hidden);
    }

    public synchronized boolean isHidden(String pkg) {
        return hidden.contains(pkg);
    }

    public synchronized void setHidden(String pkg, boolean hide) {
        Set<String> copy = new HashSet<String>(hidden);
        if (hide) {
            copy.add(pkg);
        } else {
            copy.remove(pkg);
        }
        hidden = copy;
        sp.edit().putStringSet(KEY_HIDDEN, new HashSet<String>(copy)).apply();
    }

    public synchronized void clearHidden() {
        hidden = new HashSet<String>();
        sp.edit().putStringSet(KEY_HIDDEN, Collections.<String>emptySet()).apply();
    }
}
