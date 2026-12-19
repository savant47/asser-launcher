package com.asser.launcher.store;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import com.asser.launcher.BuildConfig;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.InstallerHelper;
import com.asser.launcher.util.NetUtil;
import com.asser.launcher.util.Tls12SocketFactory;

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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

/**
 * Lightweight GitHub App Store, F-Droid Classic bootstrapper, and self-updater.
 * Uses Tls12SocketFactory for Android 4.4.4 (API 19) compatibility with GitHub/F-Droid HTTPS.
 */
public final class GitHubAppStore {
    public static final String STORE_URL = "https://raw.githubusercontent.com/savant47/asser-launcher/main/store/apps.json";
    public static final String RELEASES_API_URL = "https://api.github.com/repos/savant47/asser-launcher/releases/latest";
    public static final String TV_LATEST_APK_URL = "https://github.com/savant47/asser-launcher/releases/latest/download/AsserLauncher-TV-latest.apk";

    private static final int CONNECT_TIMEOUT_MS = Build.VERSION.SDK_INT < 22 ? 7000 : 12000;
    private static final int READ_TIMEOUT_MS = Build.VERSION.SDK_INT < 22 ? 10000 : 15000;
    private static final int MAX_REDIRECTS = 5;

    static {
        NetUtil.preferIpv4();
    }
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface CatalogCallback {
        void onLoaded(List<StoreApp> apps);
        void onError(String message);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long downloadedKb, long totalKb, int speedKbps);
        void onComplete(File apkFile);
        void onOpenWeb(String url);
        void onError(String message);
    }

    public interface UpdateCallback {
        void onUpdateAvailable(String latestTag, String apkUrl);
        void onUpToDate(String currentVersion);
        void onError(String message);
    }

    public void fetchCatalog(final CatalogCallback cb) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String json = httpGetString(STORE_URL);
                    JSONObject root = new JSONObject(json);
                    JSONArray arr = root.getJSONArray("apps");
                    final List<StoreApp> list = new ArrayList<StoreApp>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        list.add(new StoreApp(
                                o.optString("id", "app-" + i),
                                o.optString("name", "App"),
                                o.optString("packageName", ""),
                                o.optString("version", ""),
                                o.optString("category", ""),
                                o.optBoolean("essential", false),
                                o.optInt("minSdk", 19),
                                o.optString("description", ""),
                                o.optString("apkUrl", "")
                        ));
                    }
                    DiagnosticLogger.log("STORE", "Loaded " + list.size() + " apps from GitHub");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onLoaded(list);
                        }
                    });
                } catch (final Exception e) {
                    DiagnosticLogger.log("STORE", "Catalog fetch failed: " + e.getMessage());
                    final String friendly = formatNetworkError(e, "فشل تحميل قائمة المتجر: ");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onError(friendly);
                        }
                    });
                }
            }
        });
    }

    public void downloadApk(final Context ctx, final StoreApp app, final DownloadCallback cb) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                String targetUrl = app.apkUrl;
                if (targetUrl == null || targetUrl.trim().isEmpty()) {
                    postError(cb, "رابط التحميل غير متوفر.");
                    return;
                }
                if (!targetUrl.toLowerCase(java.util.Locale.US).contains(".apk")) {
                    final String webUrl = targetUrl;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onOpenWeb(webUrl);
                        }
                    });
                    return;
                }

                HttpURLConnection conn = null;
                InputStream in = null;
                FileOutputStream out = null;
                try {
                    conn = openFollowingRedirects(targetUrl);
                    int code = conn.getResponseCode();
                    if (code < 200 || code >= 300) {
                        throw new Exception("HTTP " + code);
                    }
                    String contentType = conn.getContentType();
                    if (contentType != null && contentType.toLowerCase(java.util.Locale.US).contains("text/html")) {
                        final String webUrl = conn.getURL().toString();
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onOpenWeb(webUrl);
                            }
                        });
                        return;
                    }

                    final long totalBytes = conn.getContentLength();
                    final File dest = InstallerHelper.prepareApkDestination(ctx, app.id + ".apk");
                    if (dest.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dest.delete();
                    }

                    in = new BufferedInputStream(conn.getInputStream(), 16384);
                    out = new FileOutputStream(dest);
                    byte[] buf = new byte[16384];
                    long downloaded = 0L;
                    long startMs = System.currentTimeMillis();
                    long lastUiMs = 0L;
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUiMs >= 250L) {
                            lastUiMs = now;
                            long elapsedSec = Math.max(1L, (now - startMs));
                            final int speedKbps = (int) ((downloaded * 1000L / elapsedSec) / 1024L);
                            final int pct = totalBytes > 0 ? (int) ((downloaded * 100L) / totalBytes) : -1;
                            final long dKb = downloaded / 1024L;
                            final long tKb = totalBytes > 0 ? totalBytes / 1024L : -1L;
                            mainHandler.post(new Runnable() {
                                @Override
                                public void run() {
                                    cb.onProgress(pct, dKb, tKb, speedKbps);
                                }
                            });
                        }
                    }
                    out.flush();
                    long elapsedMs = Math.max(1L, System.currentTimeMillis() - startMs);
                    int avgKbps = (int) ((downloaded * 1000L / elapsedMs) / 1024L);
                    DiagnosticLogger.log("STORE", "Downloaded " + app.name + " (" + (downloaded / 1024L) + "KB @ " + avgKbps + "KB/s)");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onComplete(dest);
                        }
                    });
                } catch (Exception e) {
                    DiagnosticLogger.log("STORE", "Download failed " + app.name + ": " + e.getMessage());
                    postError(cb, formatNetworkError(e, "فشل التحميل: "));
                } finally {
                    closeQuietly(in);
                    closeQuietly(out);
                    if (conn != null) {
                        conn.disconnect();
                    }
                }
            }
        });
    }

    public void checkSelfUpdate(final UpdateCallback cb) {
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String json = httpGetString(RELEASES_API_URL);
                    JSONObject obj = new JSONObject(json);
                    final String tag = obj.optString("tag_name", "");
                    String current = BuildConfig.VERSION_NAME;
                    String cleanTag = tag.startsWith("v") ? tag.substring(1) : tag;
                    if (!cleanTag.isEmpty() && compareVersions(cleanTag, current) > 0) {
                        String url = TV_LATEST_APK_URL;
                        JSONArray assets = obj.optJSONArray("assets");
                        if (assets != null) {
                            for (int i = 0; i < assets.length(); i++) {
                                JSONObject a = assets.getJSONObject(i);
                                String name = a.optString("name", "");
                                if (name.contains("AsserLauncher-TV-latest")) {
                                    url = a.optString("browser_download_url", url);
                                    break;
                                }
                            }
                        }
                        final String finalUrl = url;
                        DiagnosticLogger.log("UPDATE", "New version available: " + tag + " (current " + current + ")");
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onUpdateAvailable(tag, finalUrl);
                            }
                        });
                    } else {
                        final String cur = current;
                        mainHandler.post(new Runnable() {
                            @Override
                            public void run() {
                                cb.onUpToDate(cur);
                            }
                        });
                    }
                } catch (final Exception e) {
                    DiagnosticLogger.log("UPDATE", "Self-update check failed: " + e.getMessage());
                    final String friendly = formatNetworkError(e, "تعذر فحص التحديث: ");
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onError(friendly);
                        }
                    });
                }
            }
        });
    }

    private void postError(final DownloadCallback cb, final String msg) {
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onError(msg);
            }
        });
    }

    private static int compareVersions(String a, String b) {
        String[] pa = a.split("\\.");
        String[] pb = b.split("\\.");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int va = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int vb = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (va != vb) {
                return va - vb;
            }
        }
        return 0;
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    public static String httpGetString(String urlStr) throws Exception {
        HttpURLConnection conn = null;
        InputStream in = null;
        try {
            conn = openFollowingRedirects(urlStr);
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
            return new String(baos.toByteArray(), "UTF-8");
        } finally {
            closeQuietly(in);
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String formatNetworkError(Throwable e, String prefix) {
        String msg = e != null && e.getMessage() != null ? e.getMessage() : String.valueOf(e);
        String lower = msg.toLowerCase(java.util.Locale.US);
        boolean isTls = e instanceof javax.net.ssl.SSLException
                || lower.contains("sslv3")
                || lower.contains("handshake")
                || lower.contains("ssl")
                || lower.contains("tls");
        boolean isNet = lower.contains("enetunreach") || lower.contains("2606:") || lower.contains("timeout");
        if (isTls || (Build.VERSION.SDK_INT < 22 && isNet)) {
            return "تعذر الاتصال الآمن بـ GitHub من Android 4.4.4 (رفض مصافحة TLS أو IPv6). "
                    + "استخدم تطبيق Asser Remote على الهاتف لتحديث/تثبيت أي APK مباشرةً عبر الشبكة المحلية (POST /push-apk).";
        }
        return prefix + msg;
    }

    private static HttpURLConnection openFollowingRedirects(String startUrl) throws Exception {
        NetUtil.preferIpv4();
        String current = startUrl;
        for (int i = 0; i <= MAX_REDIRECTS; i++) {
            URL url = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            if (conn instanceof HttpsURLConnection) {
                Tls12SocketFactory.applyIfNeeded((HttpsURLConnection) conn);
            }
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "AsserLauncher-TV/" + BuildConfig.VERSION_NAME);
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) {
                    throw new Exception("Empty redirect location");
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

    public void shutdown() {
        executor.shutdownNow();
    }
}
