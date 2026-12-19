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

    private static final int MAX_REDIRECTS = 10;

    private PhoneStoreClient() {
    }

    public static List<StoreEntry> fetchCatalog() throws Exception {
        HttpURLConnection conn = openRedirects(STORE_URL);
        InputStream in = null;
        try {
            String finalUrl = conn.getURL() != null ? conn.getURL().toString() : STORE_URL;
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                DiagnosticLogger.log("STORE", "Catalog HTTP " + code + " url=" + finalUrl);
                throw new Exception("HTTP " + code + " @ " + finalUrl);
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
            DiagnosticLogger.log("STORE", "Non-APK url rejected: " + entry.apkUrl);
            throw new Exception("الرابط ليس ملف APK مباشر: " + entry.apkUrl);
        }
        HttpURLConnection conn = openRedirects(entry.apkUrl);
        InputStream in = null;
        FileOutputStream fos = null;
        String finalUrl = conn.getURL() != null ? conn.getURL().toString() : entry.apkUrl;
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                DiagnosticLogger.log("STORE", "Download HTTP " + code + " url=" + finalUrl + " (src=" + entry.apkUrl + ")");
                throw new Exception("HTTP " + code + " @ " + finalUrl);
            }
            String ct = conn.getContentType();
            if (ct != null && ct.toLowerCase(Locale.US).contains("text/html")) {
                DiagnosticLogger.log("STORE", "HTML returned instead of APK url=" + finalUrl + " ct=" + ct);
                throw new Exception("الرابط يُرجع صفحة ويب (" + ct + ") وليس APK @ " + finalUrl);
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
            DiagnosticLogger.log("STORE", "Phone cached " + dest.getName() + " (" + (got / 1024L) + "KB) from " + finalUrl);
            return dest;
        } finally {
            closeQuietly(in);
            closeQuietly(fos);
            conn.disconnect();
        }
    }

    /**
     * Opens an HTTP/HTTPS URL following 301/302/303/307/308 redirects manually,
     * including cross-host HTTPS redirects (e.g. GitHub Releases -> release-assets / AWS S3).
     */
    private static HttpURLConnection openRedirects(String startUrl) throws Exception {
        String current = startUrl;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            URL url = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("GET");
            conn.setRequestProperty("User-Agent", "AsserRemote-Phone");
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "identity");
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String loc = conn.getHeaderField("Location");
                closeQuietly(conn.getErrorStream());
                conn.disconnect();
                if (loc == null || loc.trim().isEmpty()) {
                    DiagnosticLogger.log("STORE", "HTTP " + code + " empty Location url=" + current);
                    throw new Exception("HTTP " + code + " Empty redirect @ " + current);
                }
                String nextUrl = new URL(url, loc.trim()).toString();
                DiagnosticLogger.log("STORE", "Redirect " + code + " (" + (i + 1) + ") " + url.getHost() + " -> " + new URL(nextUrl).getHost());
                current = nextUrl;
                continue;
            }
            if (code < 200 || code >= 300) {
                DiagnosticLogger.log("STORE", "HTTP " + code + " url=" + current);
            }
            return conn;
        }
        DiagnosticLogger.log("STORE", "Too many redirects (>" + MAX_REDIRECTS + ") url=" + current);
        throw new Exception("Too many redirects @ " + current);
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
