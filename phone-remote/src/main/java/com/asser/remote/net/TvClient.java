package com.asser.remote.net;

import com.asser.remote.util.DiagnosticLogger;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure HttpURLConnection client for Asser Launcher TV (port 47992) authenticated via X-Account-Token.
 */
public final class TvClient {
    public static final int HTTP_PORT = 47992;

    public interface PushProgress {
        void onProgress(int percent, long sentKb, long totalKb);
    }

    public static final class TvHttpException extends Exception {
        public final int statusCode;
        public final String serverError;
        public final String tvTokenPrefix;

        public TvHttpException(int statusCode, String serverError, String tvTokenPrefix) {
            super(buildMessage(statusCode, serverError, tvTokenPrefix));
            this.statusCode = statusCode;
            this.serverError = serverError;
            this.tvTokenPrefix = tvTokenPrefix;
        }

        private static String buildMessage(int code, String err, String tvPrefix) {
            if (code == 403) {
                String p = (tvPrefix != null && !tvPrefix.isEmpty()) ? " [TV #" + tvPrefix + "]" : "";
                return "HTTP 403: بريد الربط غير مطابق للتلفاز" + p + (err != null && !err.isEmpty() ? " (" + err + ")" : "");
            }
            return "HTTP " + code + (err != null && !err.isEmpty() ? ": " + err : "");
        }
    }

    public static final class TvAppEntry {
        public final String label;
        public final String packageName;

        public TvAppEntry(String label, String packageName) {
            this.label = label;
            this.packageName = packageName;
        }
    }

    private TvClient() {
    }

    public static TvDevice ping(String ip, String token, int timeoutMs) throws Exception {
        String resp = requestJson("GET", ip, "/ping", token, null, timeoutMs);
        JSONObject o = new JSONObject(resp);
        return new TvDevice(
                o.optString("deviceName", "Asser TV"),
                o.optString("ip", ip),
                o.optInt("port", HTTP_PORT),
                o.optLong("freeRamMb", 0L),
                o.optBoolean("clockEnabled", true),
                o.optString("version", "")
        );
    }

    public static List<TvAppEntry> getApps(String ip, String token) throws Exception {
        String resp = requestJson("GET", ip, "/apps", token, null, 5000);
        JSONObject root = new JSONObject(resp);
        JSONArray arr = root.optJSONArray("apps");
        List<TvAppEntry> list = new ArrayList<TvAppEntry>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                list.add(new TvAppEntry(o.optString("label", ""), o.optString("packageName", "")));
            }
        }
        return list;
    }

    public static void launchApp(String ip, String token, String packageName) throws Exception {
        JSONObject body = new JSONObject();
        body.put("packageName", packageName);
        requestJson("POST", ip, "/launch", token, body.toString(), 4000);
    }

    public static JSONObject launchSource(String ip, String token) throws Exception {
        String resp = requestJson("POST", ip, "/launch-source", token, "{}", 5000);
        return new JSONObject(resp);
    }

    public static String castUrl(String ip, String token, String url, String title, String mode) throws Exception {
        JSONObject body = new JSONObject();
        body.put("url", url);
        body.put("title", title != null ? title : "Cast");
        body.put("mode", mode != null ? mode : "auto");
        return requestJson("POST", ip, "/cast", token, body.toString(), 5000);
    }

    public static JSONObject sendDpad(String ip, String token, String key) throws Exception {
        JSONObject body = new JSONObject();
        body.put("key", key);
        String resp = requestJson("POST", ip, "/dpad", token, body.toString(), 3000);
        return new JSONObject(resp);
    }

    public static JSONObject sendPointer(String ip, String token, String action, float dx, float dy) throws Exception {
        JSONObject body = new JSONObject();
        body.put("action", action);
        body.put("dx", Math.round(dx));
        body.put("dy", Math.round(dy));
        String resp = requestJson("POST", ip, "/pointer", token, body.toString(), 2500);
        return new JSONObject(resp);
    }

    public static JSONObject toggleClock(String ip, String token) throws Exception {
        String resp = requestJson("POST", ip, "/clock", token, "{}", 4000);
        return new JSONObject(resp);
    }

    public static JSONObject cleanRam(String ip, String token) throws Exception {
        String resp = requestJson("POST", ip, "/clean-ram", token, "{}", 10000);
        return new JSONObject(resp);
    }

    public static JSONObject pushApkStream(String ip, String token, InputStream apkStream, long totalBytes,
                                           String apkName, PushProgress cb) throws Exception {
        HttpURLConnection conn = null;
        OutputStream out = null;
        InputStream in = null;
        try {
            URL url = new URL("http://" + ip + ":" + HTTP_PORT + "/push-apk");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(60000);
            conn.setDoOutput(true);
            if (totalBytes > 0) {
                conn.setFixedLengthStreamingMode(totalBytes);
            }
            conn.setRequestProperty("X-Account-Token", token);
            conn.setRequestProperty("X-Apk-Name", apkName != null ? apkName : "remote_push.apk");
            conn.setRequestProperty("Content-Type", "application/vnd.android.package-archive");

            out = new BufferedOutputStream(conn.getOutputStream(), 16384);
            byte[] buf = new byte[16384];
            long sent = 0L;
            long lastUi = 0L;
            int n;
            while ((n = apkStream.read(buf)) != -1) {
                out.write(buf, 0, n);
                sent += n;
                long now = System.currentTimeMillis();
                if (cb != null && now - lastUi >= 200L) {
                    lastUi = now;
                    int pct = totalBytes > 0 ? (int) ((sent * 100L) / totalBytes) : -1;
                    cb.onProgress(pct, sent / 1024L, totalBytes > 0 ? totalBytes / 1024L : -1L);
                }
            }
            out.flush();

            int code = conn.getResponseCode();
            in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String resp = readAll(in);
            if (code < 200 || code >= 300) {
                throw parseHttpError(code, resp);
            }
            DiagnosticLogger.log("PUSH", "Pushed " + apkName + " (" + (sent / 1024L) + "KB) -> " + ip);
            return new JSONObject(resp);
        } finally {
            closeQuietly(out);
            closeQuietly(in);
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static String requestJson(String method, String ip, String path, String token,
                                      String jsonBody, int timeoutMs) throws Exception {
        HttpURLConnection conn = null;
        OutputStream out = null;
        InputStream in = null;
        try {
            URL url = new URL("http://" + ip + ":" + HTTP_PORT + path);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod(method);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("X-Account-Token", token != null ? token : "");
            if (jsonBody != null) {
                byte[] bytes = jsonBody.getBytes("UTF-8");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setFixedLengthStreamingMode(bytes.length);
                out = conn.getOutputStream();
                out.write(bytes);
                out.flush();
            }
            int code = conn.getResponseCode();
            in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String resp = readAll(in);
            if (code < 200 || code >= 300) {
                throw parseHttpError(code, resp);
            }
            return resp;
        } finally {
            closeQuietly(out);
            closeQuietly(in);
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    private static TvHttpException parseHttpError(int code, String resp) {
        String err = resp;
        String tvPrefix = "";
        if (resp != null && resp.trim().startsWith("{")) {
            try {
                JSONObject o = new JSONObject(resp);
                err = o.optString("error", resp);
                tvPrefix = o.optString("tvTokenPrefix", "");
            } catch (Exception ignored) {
            }
        }
        return new TvHttpException(code, err, tvPrefix);
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) {
            return "";
        }
        BufferedInputStream bis = new BufferedInputStream(in, 4096);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = bis.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        return new String(baos.toByteArray(), "UTF-8");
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
