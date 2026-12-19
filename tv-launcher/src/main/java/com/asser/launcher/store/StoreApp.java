package com.asser.launcher.store;

/**
 * Entry parsed from store/apps.json.
 */
public final class StoreApp {
    public final String id;
    public final String name;
    public final String packageName;
    public final String version;
    public final String category;
    public final boolean essential;
    public final int minSdk;
    public final String description;
    public final String apkUrl;

    public StoreApp(String id, String name, String packageName, String version,
                    String category, boolean essential, int minSdk, String description, String apkUrl) {
        this.id = id;
        this.name = name;
        this.packageName = packageName;
        this.version = version;
        this.category = category;
        this.essential = essential;
        this.minSdk = minSdk;
        this.description = description;
        this.apkUrl = apkUrl;
    }
}
