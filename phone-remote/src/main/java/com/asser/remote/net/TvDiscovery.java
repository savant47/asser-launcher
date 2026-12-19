package com.asser.remote.net;

import com.asser.remote.util.DiagnosticLogger;

import org.json.JSONObject;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Discovers Asser Launcher TVs over Wi-Fi AND Mobile Hotspot:
 *  1) UDP broadcast on port 47991 (ASSER_LAUNCHER_DISCOVER|<token>)
 *  2) Bounded-pool /24 subnet HTTP probe (GET /ping on 47992, ~300ms timeout) including 192.168.43.x
 */
public final class TvDiscovery {
    public static final int UDP_PORT = 47991;
    private static final String DISCOVER_PREFIX = "ASSER_LAUNCHER_DISCOVER|";
    private static final int PROBE_TIMEOUT_MS = 320;

    private TvDiscovery() {
    }

    public static List<TvDevice> discover(final String token, String hintIp) {
        final Map<String, TvDevice> found = Collections.synchronizedMap(new LinkedHashMap<String, TvDevice>());
        if (token == null || token.isEmpty()) {
            return new ArrayList<TvDevice>();
        }

        // Fast check on last known IP
        if (hintIp != null && !hintIp.trim().isEmpty()) {
            try {
                TvDevice d = TvClient.ping(hintIp.trim(), token, 500);
                found.put(d.ip, d);
                DiagnosticLogger.log("SCAN", "Fast hit on " + d.ip);
            } catch (Exception ignored) {
            }
        }

        // 1) UDP Broadcast Discovery
        udpDiscover(token, found);

        // 2) Active /24 Subnet Probe (especially helpful for Mobile Hotspot AP isolation / UDP drops)
        if (found.isEmpty()) {
            subnetProbe(token, found);
        }

        return new ArrayList<TvDevice>(found.values());
    }

    private static void udpDiscover(String token, Map<String, TvDevice> found) {
        DatagramSocket socket = null;
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(450);

            byte[] payload = (DISCOVER_PREFIX + token).getBytes("UTF-8");
            Set<String> targets = new LinkedHashSet<String>();
            targets.add("255.255.255.255");
            for (String prefix : getLocalSubnets()) {
                targets.add(prefix + "255");
            }
            for (String target : targets) {
                try {
                    DatagramPacket pkt = new DatagramPacket(payload, payload.length, InetAddress.getByName(target), UDP_PORT);
                    socket.send(pkt);
                } catch (Exception ignored) {
                }
            }

            long deadline = System.currentTimeMillis() + 1200L;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < deadline) {
                try {
                    DatagramPacket resp = new DatagramPacket(buf, buf.length);
                    socket.receive(resp);
                    String json = new String(resp.getData(), resp.getOffset(), resp.getLength(), "UTF-8").trim();
                    JSONObject o = new JSONObject(json);
                    String ip = o.optString("ip", resp.getAddress().getHostAddress());
                    TvDevice d = new TvDevice(
                            o.optString("deviceName", "Asser TV"),
                            ip,
                            o.optInt("port", TvClient.HTTP_PORT),
                            o.optLong("freeRamMb", 0L),
                            o.optBoolean("clockEnabled", true),
                            o.optString("version", "")
                    );
                    found.put(d.ip, d);
                    DiagnosticLogger.log("SCAN", "UDP found " + d.deviceName + " @ " + d.ip);
                } catch (SocketTimeoutException timeout) {
                    if (!found.isEmpty()) {
                        break;
                    }
                }
            }
        } catch (Exception e) {
            DiagnosticLogger.log("SCAN", "UDP err: " + e.getMessage());
        } finally {
            if (socket != null) {
                socket.close();
            }
        }
    }

    private static void subnetProbe(final String token, final Map<String, TvDevice> found) {
        Set<String> prefixes = getLocalSubnets();
        // Always include classic Android Mobile Hotspot subnet as fallback
        prefixes.add("192.168.43.");
        DiagnosticLogger.log("SCAN", "Probing subnets: " + prefixes);

        ExecutorService pool = Executors.newFixedThreadPool(16);
        for (final String prefix : prefixes) {
            for (int host = 1; host <= 254; host++) {
                final String ip = prefix + host;
                pool.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (Thread.currentThread().isInterrupted()) {
                            return;
                        }
                        try {
                            TvDevice d = TvClient.ping(ip, token, PROBE_TIMEOUT_MS);
                            found.put(d.ip, d);
                            DiagnosticLogger.log("SCAN", "HTTP probe found " + d.deviceName + " @ " + d.ip);
                        } catch (Exception ignored) {
                        }
                    }
                });
            }
        }
        pool.shutdown();
        try {
            pool.awaitTermination(8, TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
            pool.shutdownNow();
        }
    }

    private static Set<String> getLocalSubnets() {
        Set<String> prefixes = new LinkedHashSet<String>();
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip != null && !ip.startsWith("169.254.") && !ip.startsWith("127.")) {
                            int lastDot = ip.lastIndexOf('.');
                            if (lastDot > 0) {
                                prefixes.add(ip.substring(0, lastDot + 1));
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return prefixes;
    }
}
