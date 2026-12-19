package com.asser.remote.net;

/**
 * Discovered or manually entered TV running Asser Launcher.
 */
public final class TvDevice {
    public final String deviceName;
    public final String ip;
    public final int port;
    public final long freeRamMb;
    public final boolean clockEnabled;
    public final String version;

    public TvDevice(String deviceName, String ip, int port, long freeRamMb, boolean clockEnabled, String version) {
        this.deviceName = deviceName;
        this.ip = ip;
        this.port = port;
        this.freeRamMb = freeRamMb;
        this.clockEnabled = clockEnabled;
        this.version = version;
    }

    @Override
    public String toString() {
        return deviceName + " (" + ip + ") • RAM " + freeRamMb + " MB";
    }
}
