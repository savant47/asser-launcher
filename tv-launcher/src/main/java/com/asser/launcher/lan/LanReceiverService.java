package com.asser.launcher.lan;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;
import android.os.IBinder;

import com.asser.launcher.BuildConfig;
import com.asser.launcher.CastPlayerActivity;
import com.asser.launcher.R;
import com.asser.launcher.cleaner.BackgroundBlockerAndCleaner;
import com.asser.launcher.clock.FloatingClockService;
import com.asser.launcher.cursor.FloatingCursorService;
import com.asser.launcher.util.CryptoUtil;
import com.asser.launcher.util.DiagnosticLogger;
import com.asser.launcher.util.InputsHelper;
import com.asser.launcher.util.InstallerHelper;
import com.asser.launcher.util.NetUtil;
import com.asser.launcher.util.Prefs;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Zero-GMS LAN/Hotspot receiver service:
 *  - UDP Auto-Discovery on port 47991 (ASSER_LAUNCHER_DISCOVER|<accountToken>)
 *  - Embedded HTTP JSON Server on port 47992 protected by X-Account-Token (SHA-256)
 */
public final class LanReceiverService extends Service {
    public static final int UDP_PORT = 47991;
    public static final int HTTP_PORT = 47992;
    public static final String DISCOVER_PREFIX = "ASSER_LAUNCHER_DISCOVER|";
    public static final String ACTION_STATUS_CHANGED = "com.asser.launcher.ACTION_LAN_STATUS";
    public static final String ACTION_AUTH_ERROR = "com.asser.launcher.ACTION_LAN_AUTH_ERROR";

    private static final String CHANNEL_ID = "asser_lan_channel";
    private static final int NOTIF_ID = 4799;

    private static volatile boolean serverRunning = false;
    private static volatile long lastClientTimeMs = 0L;

    private volatile boolean stopRequested = false;
    private DatagramSocket udpSocket;
    private ServerSocket httpServer;
    private ExecutorService pool;
    private Thread udpThread;
    private Thread httpThread;

    public static boolean isRunning() {
        return serverRunning;
    }

    public static boolean hasRecentClient() {
        return (System.currentTimeMillis() - lastClientTimeMs) < 30000L;
    }

    public static void startOrStop(Context ctx, boolean enable) {
        Intent intent = new Intent(ctx, LanReceiverService.class);
        if (enable) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ctx.startForegroundService(intent);
                } else {
                    ctx.startService(intent);
                }
            } catch (Exception e) {
                DiagnosticLogger.log("LAN", "startService failed: " + e.getMessage());
            }
        } else {
            try {
                ctx.stopService(intent);
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        if (!Prefs.get(this).isLanEnabled()) {
            stopSelf();
            return;
        }
        startForegroundTiny();
        pool = Executors.newFixedThreadPool(4);
        stopRequested = false;
        serverRunning = true;
        startUdpListener();
        startHttpServer();
        DiagnosticLogger.log("LAN", "Started UDP:" + UDP_PORT + " HTTP:" + HTTP_PORT);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!Prefs.get(this).isLanEnabled()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    private void startForegroundTiny() {
        try {
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) {
                    NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Asser LAN Remote", NotificationManager.IMPORTANCE_MIN);
                    ch.setShowBadge(false);
                    nm.createNotificationChannel(ch);
                }
                b = new Notification.Builder(this, CHANNEL_ID);
            } else {
                //noinspection deprecation
                b = new Notification.Builder(this);
            }
            b.setSmallIcon(R.drawable.ic_launcher)
                    .setContentTitle("Asser Launcher")
                    .setContentText("LAN Remote Active (" + NetUtil.getLocalIpv4() + ":" + HTTP_PORT + ")")
                    .setOngoing(true);
            startForeground(NOTIF_ID, b.build());
        } catch (Exception e) {
            DiagnosticLogger.log("LAN", "Foreground notif skipped: " + e.getMessage());
        }
    }

    private void startUdpListener() {
        udpThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    udpSocket = new DatagramSocket(UDP_PORT);
                    udpSocket.setBroadcast(true);
                    byte[] buf = new byte[1024];
                    while (!stopRequested) {
                        DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                        udpSocket.receive(pkt);
                        String msg = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(), "UTF-8").trim();
                        if (!msg.startsWith(DISCOVER_PREFIX)) {
                            continue;
                        }
                        String reqToken = msg.substring(DISCOVER_PREFIX.length()).trim();
                        String myToken = Prefs.get(LanReceiverService.this).getToken();
                        if (myToken.isEmpty() || !CryptoUtil.constantTimeEquals(myToken, reqToken)) {
                            continue;
                        }
                        markClientSeen(pkt.getAddress());
                        byte[] reply = buildStatusJson().toString().getBytes("UTF-8");
                        DatagramPacket resp = new DatagramPacket(reply, reply.length, pkt.getAddress(), pkt.getPort());
                        udpSocket.send(resp);
                        DiagnosticLogger.log("LAN", "UDP discover replied to " + pkt.getAddress().getHostAddress());
                    }
                } catch (Exception e) {
                    if (!stopRequested) {
                        DiagnosticLogger.log("LAN", "UDP listener error: " + e.getMessage());
                    }
                }
            }
        }, "AsserLanUdp");
        udpThread.start();
    }

    private void startHttpServer() {
        httpThread = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    httpServer = new ServerSocket(HTTP_PORT);
                    while (!stopRequested) {
                        final Socket client = httpServer.accept();
                        pool.execute(new Runnable() {
                            @Override
                            public void run() {
                                handleHttpClient(client);
                            }
                        });
                    }
                } catch (Exception e) {
                    if (!stopRequested) {
                        DiagnosticLogger.log("LAN", "HTTP server error: " + e.getMessage());
                    }
                }
            }
        }, "AsserLanHttp");
        httpThread.start();
    }

    private void handleHttpClient(Socket socket) {
        InputStream in = null;
        OutputStream out = null;
        try {
            socket.setSoTimeout(30000);
            in = socket.getInputStream();
            out = new BufferedOutputStream(socket.getOutputStream(), 8192);

            String requestLine = readLineAscii(in);
            if (requestLine == null || requestLine.isEmpty()) {
                return;
            }
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) {
                sendJson(out, 400, "{\"error\":\"Bad request\"}");
                return;
            }
            String method = parts[0].trim().toUpperCase(Locale.US);
            String fullPath = parts[1].trim();
            int qIdx = fullPath.indexOf('?');
            String path = qIdx >= 0 ? fullPath.substring(0, qIdx) : fullPath;

            Map<String, String> headers = new HashMap<String, String>();
            String line;
            while ((line = readLineAscii(in)) != null && !line.isEmpty()) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String hKey = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String hVal = line.substring(colon + 1).trim();
                    headers.put(hKey, hVal);
                }
            }

            if ("OPTIONS".equals(method)) {
                sendJson(out, 200, "{\"ok\":true}");
                return;
            }

            String expectedToken = Prefs.get(this).getToken();
            String providedToken = headers.get("x-account-token");
            if (expectedToken.isEmpty() || !CryptoUtil.constantTimeEquals(expectedToken, providedToken)) {
                String fromIp = socket.getInetAddress().getHostAddress();
                String reason = expectedToken.isEmpty()
                        ? "TV email not configured yet"
                        : "X-Account-Token mismatch";
                DiagnosticLogger.log("LAN", "403 rejected " + path + " from " + fromIp + " (" + reason + ")");
                Intent authErr = new Intent(ACTION_AUTH_ERROR);
                authErr.setPackage(getPackageName());
                authErr.putExtra("reason", reason);
                authErr.putExtra("fromIp", fromIp);
                sendBroadcast(authErr);
                sendJson(out, 403, "{\"ok\":false,\"error\":" + JSONObject.quote(reason) + ",\"tvTokenPrefix\":" + JSONObject.quote(Prefs.get(this).getTokenPrefix()) + "}");
                return;
            }

            markClientSeen(socket.getInetAddress());
            long contentLength = parseLongSafe(headers.get("content-length"));

            if ("GET".equals(method) && ("/ping".equals(path) || "/status".equals(path))) {
                sendJson(out, 200, buildStatusJson().toString());
            } else if ("GET".equals(method) && "/apps".equals(path)) {
                sendJson(out, 200, buildAppsJson().toString());
            } else if ("POST".equals(method) && "/launch".equals(path)) {
                handleLaunch(readBodyBytes(in, contentLength), out);
            } else if ("POST".equals(method) && "/launch-source".equals(path)) {
                handleLaunchSource(out);
            } else if ("POST".equals(method) && "/cast".equals(path)) {
                handleCast(readBodyBytes(in, contentLength), out);
            } else if ("POST".equals(method) && "/push-apk".equals(path)) {
                handlePushApk(in, contentLength, headers.get("x-apk-name"), out);
            } else if ("POST".equals(method) && "/dpad".equals(path)) {
                handleDpad(readBodyBytes(in, contentLength), out);
            } else if ("POST".equals(method) && "/pointer".equals(path)) {
                handlePointer(readBodyBytes(in, contentLength), out);
            } else if ("POST".equals(method) && "/clock".equals(path)) {
                handleClock(readBodyBytes(in, contentLength), out);
            } else if ("POST".equals(method) && "/clean-ram".equals(path)) {
                handleCleanRam(out);
            } else {
                sendJson(out, 404, "{\"error\":\"Not found\"}");
            }
        } catch (Exception e) {
            DiagnosticLogger.log("LAN", "HTTP client err: " + e.getMessage());
        } finally {
            closeQuietly(out);
            closeQuietly(in);
            try {
                socket.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void handleLaunch(byte[] body, OutputStream out) throws Exception {
        JSONObject req = new JSONObject(new String(body, "UTF-8"));
        String pkg = req.optString("packageName", "").trim();
        if (pkg.isEmpty()) {
            sendJson(out, 400, "{\"error\":\"Missing packageName\"}");
            return;
        }
        Intent launch = getPackageManager().getLaunchIntentForPackage(pkg);
        if (launch == null) {
            sendJson(out, 404, "{\"error\":\"App not found\"}");
            return;
        }
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(launch);
        DiagnosticLogger.log("LAN", "Launched " + pkg);
        sendJson(out, 200, "{\"ok\":true,\"packageName\":" + JSONObject.quote(pkg) + "}");
    }

    private void handleLaunchSource(OutputStream out) throws Exception {
        InputsHelper.Result res = InputsHelper.tryOpenSourceOrStockTv(this);
        JSONObject resp = new JSONObject();
        resp.put("ok", res.launched);
        resp.put("launched", res.launched);
        resp.put("target", res.target);
        resp.put("detail", res.detail);
        if (!res.launched) {
            resp.put("error", res.detail);
        }
        DiagnosticLogger.log("LAN", "launch-source ok=" + res.launched + " target=" + res.target);
        sendJson(out, res.launched ? 200 : 404, resp.toString());
    }

    private void handleCast(byte[] body, OutputStream out) throws Exception {
        JSONObject req = new JSONObject(new String(body, "UTF-8"));
        String url = req.optString("url", "").trim();
        String title = req.optString("title", "Cast Stream").trim();
        String mode = req.optString("mode", "auto").trim().toLowerCase(Locale.US);
        if (url.isEmpty()) {
            sendJson(out, 400, "{\"error\":\"Missing url\"}");
            return;
        }
        String lower = url.toLowerCase(Locale.US);
        boolean isVideo = "video".equals(mode)
                || lower.contains(".mp4")
                || lower.contains(".m3u8")
                || lower.contains(".mkv")
                || lower.contains(".webm")
                || lower.contains(".ts")
                || lower.contains(".3gp");
        if (isVideo && !"external".equals(mode)) {
            Intent player = new Intent(this, CastPlayerActivity.class);
            player.putExtra(CastPlayerActivity.EXTRA_URL, url);
            player.putExtra(CastPlayerActivity.EXTRA_TITLE, title);
            player.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(player);
            DiagnosticLogger.log("CAST", "Built-in player: " + url);
        } else {
            Intent ext = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            ext.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(ext);
            DiagnosticLogger.log("CAST", "External VIEW: " + url);
        }
        sendJson(out, 200, "{\"ok\":true,\"mode\":" + JSONObject.quote(isVideo ? "player" : "external") + "}");
    }

    private void handlePushApk(InputStream in, long contentLength, String apkNameHeader, OutputStream out) throws Exception {
        if (contentLength <= 0 || contentLength > 250L * 1024L * 1024L) {
            sendJson(out, 400, "{\"error\":\"Invalid APK Content-Length\"}");
            return;
        }
        String name = (apkNameHeader == null || apkNameHeader.trim().isEmpty()) ? "pushed_remote.apk" : apkNameHeader.trim();
        File dest = InstallerHelper.prepareApkDestination(this, name);
        if (dest.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
        }
        long startMs = System.currentTimeMillis();
        long received = 0L;
        FileOutputStream fos = null;
        try {
            fos = new FileOutputStream(dest);
            byte[] buf = new byte[16384];
            long remaining = contentLength;
            while (remaining > 0) {
                int toRead = (int) Math.min(buf.length, remaining);
                int n = in.read(buf, 0, toRead);
                if (n == -1) {
                    throw new IOException("Unexpected EOF during APK upload");
                }
                fos.write(buf, 0, n);
                remaining -= n;
                received += n;
            }
            fos.flush();
        } finally {
            closeQuietly(fos);
        }
        long elapsedMs = Math.max(1L, System.currentTimeMillis() - startMs);
        int kbps = (int) ((received * 1000L / elapsedMs) / 1024L);
        if (received < 1024L) {
            DiagnosticLogger.log("PUSH", "Rejected tiny APK (" + received + " bytes)");
            sendJson(out, 400, "{\"ok\":false,\"error\":\"APK file too small or empty\"}");
            return;
        }
        DiagnosticLogger.log("PUSH", "Received APK " + dest.getName() + " (" + (received / 1024L) + "KB @ " + kbps + "KB/s)");
        InstallerHelper.installApk(this, dest, false);
        JSONObject resp = new JSONObject();
        resp.put("ok", true);
        resp.put("bytes", received);
        resp.put("speedKbps", kbps);
        resp.put("fileName", dest.getName());
        resp.put("installerOpened", true);
        sendJson(out, 200, resp.toString());
    }

    private void handleDpad(byte[] body, OutputStream out) throws Exception {
        JSONObject req = new JSONObject(new String(body, "UTF-8"));
        String key = req.optString("key", "").trim();
        RemoteKeyDispatcher.DispatchResult dr = RemoteKeyDispatcher.dispatch(this, key);
        JSONObject resp = new JSONObject();
        resp.put("ok", dr.dispatched);
        resp.put("dispatched", dr.dispatched);
        resp.put("key", key);
        resp.put("method", dr.method);
        resp.put("error", dr.error);
        resp.put("a11yActive", dr.a11yActive);
        sendJson(out, dr.dispatched ? 200 : 400, resp.toString());
    }

    private void handlePointer(byte[] body, OutputStream out) throws Exception {
        JSONObject req = new JSONObject(new String(body, "UTF-8"));
        String action = req.optString("action", "move").trim().toLowerCase(Locale.US);
        float dx = (float) req.optDouble("dx", 0.0);
        float dy = (float) req.optDouble("dy", 0.0);
        FloatingCursorService.PointerResult pr = FloatingCursorService.handleAction(this, action, dx, dy);
        JSONObject resp = new JSONObject();
        resp.put("ok", pr.dispatched);
        resp.put("dispatched", pr.dispatched);
        resp.put("method", pr.method);
        resp.put("error", pr.error);
        resp.put("x", pr.x);
        resp.put("y", pr.y);
        resp.put("active", pr.active);
        sendJson(out, pr.dispatched ? 200 : 400, resp.toString());
    }

    private void handleClock(byte[] body, OutputStream out) throws Exception {
        Prefs prefs = Prefs.get(this);
        boolean next = !prefs.isClockEnabled();
        if (body != null && body.length > 0) {
            try {
                JSONObject req = new JSONObject(new String(body, "UTF-8"));
                if (req.has("enabled")) {
                    next = req.optBoolean("enabled", next);
                }
            } catch (Exception ignored) {
            }
        }
        prefs.setClockEnabled(next);
        FloatingClockService.startOrStop(this, next);
        DiagnosticLogger.log("LAN", "Clock toggled -> " + next);
        sendJson(out, 200, "{\"ok\":true,\"clockEnabled\":" + next + "}");
    }

    private void handleCleanRam(OutputStream out) throws Exception {
        BackgroundBlockerAndCleaner.CleanResult res = BackgroundBlockerAndCleaner.cleanBackgroundProcesses(this);
        JSONObject obj = new JSONObject();
        obj.put("ok", true);
        obj.put("killedCount", res.killedCount);
        obj.put("freeBeforeMb", res.freeBeforeMb);
        obj.put("freeAfterMb", res.freeAfterMb);
        obj.put("freedMb", res.freedMb());
        obj.put("totalMb", res.totalMb);
        sendJson(out, 200, obj.toString());
    }

    private JSONObject buildStatusJson() {
        JSONObject obj = new JSONObject();
        try {
            BackgroundBlockerAndCleaner.MemStats mem = BackgroundBlockerAndCleaner.getMemoryStats(this);
            Prefs prefs = Prefs.get(this);
            obj.put("deviceName", prefs.getDeviceName());
            obj.put("ip", NetUtil.getLocalIpv4());
            obj.put("port", HTTP_PORT);
            obj.put("freeRamMb", mem.freeMb);
            obj.put("totalRamMb", mem.totalMb);
            obj.put("clockEnabled", prefs.isClockEnabled());
            obj.put("clockActive", FloatingClockService.isOverlayActive());
            obj.put("clockStatus", FloatingClockService.getLastStatus());
            obj.put("cursorActive", FloatingCursorService.isActive());
            obj.put("a11yActive", RemoteAccessibilityService.isRunning());
            obj.put("tokenPrefix", prefs.getTokenPrefix());
            obj.put("version", BuildConfig.VERSION_NAME);
        } catch (Exception ignored) {
        }
        return obj;
    }

    private JSONObject buildAppsJson() {
        JSONObject root = new JSONObject();
        JSONArray arr = new JSONArray();
        try {
            PackageManager pm = getPackageManager();
            Intent q = new Intent(Intent.ACTION_MAIN);
            q.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> infos = pm.queryIntentActivities(q, 0);
            Map<String, String> unique = new LinkedHashMap<String, String>();
            if (infos != null) {
                for (ResolveInfo ri : infos) {
                    if (ri.activityInfo != null) {
                        String pkg = ri.activityInfo.packageName;
                        if (!unique.containsKey(pkg) && !getPackageName().equals(pkg)) {
                            CharSequence cs = ri.loadLabel(pm);
                            unique.put(pkg, cs != null ? cs.toString() : pkg);
                        }
                    }
                }
            }
            for (Map.Entry<String, String> entry : unique.entrySet()) {
                JSONObject o = new JSONObject();
                o.put("packageName", entry.getKey());
                o.put("label", entry.getValue());
                arr.put(o);
            }
            root.put("apps", arr);
        } catch (Exception ignored) {
        }
        return root;
    }

    private void markClientSeen(InetAddress addr) {
        lastClientTimeMs = System.currentTimeMillis();
        Intent i = new Intent(ACTION_STATUS_CHANGED);
        i.setPackage(getPackageName());
        sendBroadcast(i);
    }

    private static String readLineAscii(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(128);
        int b;
        boolean any = false;
        while ((b = in.read()) != -1) {
            any = true;
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                baos.write(b);
            }
            if (baos.size() > 8192) {
                throw new IOException("Header line too long");
            }
        }
        if (!any && b == -1) {
            return null;
        }
        return new String(baos.toByteArray(), "ISO-8859-1");
    }

    private static byte[] readBodyBytes(InputStream in, long contentLength) throws IOException {
        if (contentLength <= 0) {
            return new byte[0];
        }
        if (contentLength > 1024L * 1024L) {
            throw new IOException("JSON body too large");
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream((int) contentLength);
        byte[] buf = new byte[4096];
        long remaining = contentLength;
        while (remaining > 0) {
            int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
            if (n == -1) {
                break;
            }
            baos.write(buf, 0, n);
            remaining -= n;
        }
        return baos.toByteArray();
    }

    private static void sendJson(OutputStream out, int code, String json) throws IOException {
        byte[] body = json.getBytes("UTF-8");
        String statusText = (code == 200) ? "OK" : (code == 400 ? "Bad Request" : (code == 403 ? "Forbidden" : "Not Found"));
        String headers = "HTTP/1.1 " + code + " " + statusText + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Access-Control-Allow-Origin: *\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes("ISO-8859-1"));
        out.write(body);
        out.flush();
    }

    private static long parseLongSafe(String s) {
        if (s == null) {
            return 0L;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (Exception e) {
            return 0L;
        }
    }

    private static void closeQuietly(java.io.Closeable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onDestroy() {
        stopRequested = true;
        serverRunning = false;
        if (udpSocket != null) {
            udpSocket.close();
        }
        if (httpServer != null) {
            try {
                httpServer.close();
            } catch (Exception ignored) {
            }
        }
        if (pool != null) {
            pool.shutdownNow();
        }
        DiagnosticLogger.log("LAN", "LanReceiverService stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
