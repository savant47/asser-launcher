package com.asser.remote.net;

import android.content.Context;

import com.asser.remote.util.DiagnosticLogger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Fetches store/apps.json on the modern phone and downloads APKs before pushing to TV over LAN.
 */
public final class PhoneStoreClient {
    public static final String STORE_URL = "https://raw.githubusercontent.com/savant47/asser-launcher/main/store/apps.json";

    public static final class StoreEntry {
        public final String id;
        public final String name;
        public final String packageName;
        public final String version;
        public final boolean essential;
        public final String description;
        public final String apkUrl;

        public StoreEntry(String id, String name, String packageName, String version,
                          boolean essential, String description, String apkUrl) {
            this.id = id;
            this.name = name;
            this.packageName = packageName;
            this.version = version;
            this.essential = essential;
            this.description = description;
            this.apkUrl = apkUrl;
        }
    }

    private PhoneStoreClient() {
    }

    public static List<StoreEntry> fetchCatalog() throws Exception {
        HttpURLConnection conn = openRedirects(STORE_URL);
        InputStream in = null;
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            in = new BufferedInputStream(conn.getInputStream(), 8192);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) != -1) {
                baos.write(buf, 0, n);
            }
            JSONObject root = new JSONObject(new String(baos.toByteArray(), "UTF-8"));
            JSONArray arr = root.getJSONArray("apps");
            List<StoreEntry> out = new ArrayList<StoreEntry>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                out.add(new StoreEntry(
                        o.optString("id", "app-" + i),
                        o.optString("name", "App"),
                        o.optString("packageName", ""),
                        o.optString("version", ""),
                        o.optBoolean("essential", false),
                        o.optString("description", ""),
                        o.optString("apkUrl", "")
                ));
            }
            DiagnosticLogger.log("STORE", "Phone loaded " + out.size() + " apps");
            return out;
        } finally {
            closeQuietly(in);
            conn.disconnect();
        }
    }

    public static File downloadToCache(Context ctx, StoreEntry entry, TvClient.PushProgress progress) throws Exception {
        if (entry.apkUrl == null || !entry.apkUrl.toLowerCase(Locale.US).contains(".apk")) {
            throw new Exception("الرابط ليس ملف APK مباشر؛ افتح المتصفح أو استخدم F-Droid Classic.");
        }
        HttpURLConnection conn = openRedirects(entry.apkUrl);
        InputStream in = null;
        FileOutputStream fos = null;
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new Exception("HTTP " + code);
            }
            String ct = conn.getContentType();
            if (ct != null && ct.toLowerCase(Locale.US).contains("text/html")) {
                throw new Exception("الرابط يُرجع صفحة ويب وليس ملف APK مباشر.");
            }
            long total = conn.getContentLength();
            File dest = new File(ctx.getCacheDir(), entry.id.replaceAll("[^a-zA-Z0-9._-]", "_") + ".apk");
            if (dest.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dest.delete();
            }
            in = new BufferedInputStream(conn.getInputStream(), 16384);
            fos = new FileOutputStream(dest);
            byte[] buf = new byte[16384];
            long got = 0L;
            long lastUi = 0L;
            int n;
            while ((n = in.read(buf)) != -1) {
                fos.write(buf, 0, n);
                got += n;
                long now = System.currentTimeMillis();
                if (progress != null && now - lastUi >= 200L) {
                    lastUi = now;
                    int pct = total > 0 ? (int) ((got * 100L) / total) : -1;
                    progress.onProgress(pct, got / 1024L, total > 0 ? total / 1024L : -1L);
                }
            }
            fos.flush();
            DiagnosticLogger.log("STORE", "Phone cached " + dest.getName() + " (" + (got / 1024L) + "KB)");
            return dest;
        } finally {
            closeQuietly(in);
            closeQuietly(fos);
            conn.disconnect();
        }
    }

    private static HttpURLConnection openRedirects(String startUrl) throws Exception {
        String current = startUrl;
        for (int i = 0; i <= 5; i++) {
            URL url = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setRequestProperty("User-Agent", "AsserRemote-Phone");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new Exception("Empty redirect");
                }
                current = new URL(url, loc).toString();
                continue;
            }
            return conn;
        }
        throw new Exception("Too many redirects");
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }
}
