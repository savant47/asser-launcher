package com.asser.launcher.util;

import java.security.MessageDigest;

/**
 * Pure JDK SHA-256 token helper for LAN discovery and HTTP authentication.
 */
public final class CryptoUtil {
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    private CryptoUtil() {
    }

    public static String accountToken(String email) {
        if (email == null) {
            return "";
        }
        String normalized = email.trim().toLowerCase(java.util.Locale.US);
        if (normalized.isEmpty()) {
            return "";
        }
        return sha256Hex(normalized);
    }

    public static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes("UTF-8"));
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

    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null || a.length() != b.length()) {
            return false;
        }
        int diff = 0;
        for (int i = 0; i < a.length(); i++) {
            diff |= a.charAt(i) ^ b.charAt(i);
        }
        return diff == 0;
    }
}
