package com.asser.remote.util;

import java.security.MessageDigest;
import java.util.Locale;

/**
 * Pure JDK SHA-256 token generator matching Asser Launcher TV.
 */
public final class CryptoUtil {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private CryptoUtil() {
    }

    public static String accountToken(String email) {
        if (email == null) {
            return "";
        }
        String normalized = email.trim().toLowerCase(Locale.US);
        if (normalized.isEmpty()) {
            return "";
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(normalized.getBytes("UTF-8"));
            char[] out = new char[digest.length * 2];
            for (int i = 0; i < digest.length; i++) {
                int v = digest[i] & 0xFF;
                out[i * 2] = HEX[v >>> 4];
                out[i * 2 + 1] = HEX[v & 0x0F];
            }
            return new String(out);
        } catch (Exception e) {
            return "";
        }
    }
}
