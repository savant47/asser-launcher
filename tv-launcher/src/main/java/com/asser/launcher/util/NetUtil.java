package com.asser.launcher.util;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Enumeration;

/**
 * Resolves the active local IPv4 address (Wi-Fi, Ethernet, or Mobile Hotspot).
 */
public final class NetUtil {
    private NetUtil() {
    }

    /**
     * Forces IPv4-first DNS/socket selection on KitKat (API 19) to avoid ENETUNREACH on unreachable IPv6 addresses.
     */
    public static void preferIpv4() {
        try {
            System.setProperty("java.net.preferIPv4Stack", "true");
            System.setProperty("java.net.preferIPv6Addresses", "false");
        } catch (Exception ignored) {
        }
    }

    public static String getLocalIpv4() {
        String fallback = null;
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface nif = ifaces.nextElement();
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                String name = nif.getName();
                Enumeration<InetAddress> addrs = nif.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String ip = addr.getHostAddress();
                        if (ip != null && !ip.startsWith("169.254.")) {
                            if (name != null && (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("ap"))) {
                                return ip;
                            }
                            if (fallback == null) {
                                fallback = ip;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return fallback != null ? fallback : "0.0.0.0";
    }
}
