package com.asser.launcher.util;

/**
 * Lightweight installed application entry for the TV grid and LAN /apps endpoint.
 */
public final class AppInfo {
    public final String label;
    public final String packageName;
    public boolean pinned;
    public boolean hidden;

    public AppInfo(String label, String packageName, boolean pinned, boolean hidden) {
        this.label = label;
        this.packageName = packageName;
        this.pinned = pinned;
        this.hidden = hidden;
    }
}
