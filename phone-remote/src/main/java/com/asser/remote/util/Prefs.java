package com.asser.remote.util;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Lightweight SharedPreferences cache for email, derived token, last TV IP, and theme.
 */
public final class Prefs {
    private static final String PREF_NAME = "asser_remote_prefs";
    private static final String KEY_EMAIL = "account_email";
    private static final String KEY_TOKEN = "account_token";
    private static final String KEY_LAST_IP = "last_tv_ip";
    private static final String KEY_LAST_NAME = "last_tv_name";
    private static final String KEY_DARK = "dark_theme";

    private final SharedPreferences sp;
    private volatile String email;
    private volatile String token;
    private volatile String lastIp;
    private volatile String lastName;
    private volatile boolean darkTheme;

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
        lastIp = sp.getString(KEY_LAST_IP, "");
        lastName = sp.getString(KEY_LAST_NAME, "");
        darkTheme = sp.getBoolean(KEY_DARK, true);
    }

    public String getEmail() {
        return email;
    }

    public String getToken() {
        return token;
    }

    public void setEmail(String newEmail) {
        String clean = newEmail == null ? "" : newEmail.trim();
        String newToken = CryptoUtil.accountToken(clean);
        email = clean;
        token = newToken;
        sp.edit().putString(KEY_EMAIL, clean).putString(KEY_TOKEN, newToken).apply();
    }

    public String getLastIp() {
        return lastIp;
    }

    public String getLastName() {
        return lastName;
    }

    public void setLastTv(String ip, String name) {
        String cleanIp = ip == null ? "" : ip.trim();
        String cleanName = name == null ? "" : name.trim();
        lastIp = cleanIp;
        lastName = cleanName;
        sp.edit().putString(KEY_LAST_IP, cleanIp).putString(KEY_LAST_NAME, cleanName).apply();
    }

    public boolean isDarkTheme() {
        return darkTheme;
    }

    public void setDarkTheme(boolean dark) {
        darkTheme = dark;
        sp.edit().putBoolean(KEY_DARK, dark).apply();
    }
}
