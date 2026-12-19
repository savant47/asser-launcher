package com.asser.launcher.util;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Memory-safe 48dp icon cache using LruCache and background decoding for 512MB KitKat RAM.
 */
public final class IconCache {
    private static final int MAX_ICONS = 48;
    private final Context appCtx;
    private final PackageManager pm;
    private final int iconSizePx;
    private final LruCache<String, Bitmap> cache;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public IconCache(Context context) {
        this.appCtx = context.getApplicationContext();
        this.pm = this.appCtx.getPackageManager();
        float density = this.appCtx.getResources().getDisplayMetrics().density;
        this.iconSizePx = Math.max(36, Math.round(48f * density));
        this.cache = new LruCache<String, Bitmap>(MAX_ICONS);
    }

    public void loadInto(final String packageName, final ImageView target) {
        if (packageName == null || target == null) {
            return;
        }
        target.setTag(packageName);
        Bitmap cached = cache.get(packageName);
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        target.setImageDrawable(null);
        executor.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap bmp = decodeScaledIcon(packageName);
                if (bmp != null) {
                    cache.put(packageName, bmp);
                }
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        Object tag = target.getTag();
                        if (bmp != null && packageName.equals(tag)) {
                            target.setImageBitmap(bmp);
                        }
                    }
                });
            }
        });
    }

    private Bitmap decodeScaledIcon(String packageName) {
        try {
            Drawable d = pm.getApplicationIcon(packageName);
            if (d instanceof BitmapDrawable) {
                Bitmap src = ((BitmapDrawable) d).getBitmap();
                if (src != null && !src.isRecycled()) {
                    if (src.getWidth() <= iconSizePx && src.getHeight() <= iconSizePx) {
                        return src;
                    }
                    return Bitmap.createScaledBitmap(src, iconSizePx, iconSizePx, true);
                }
            }
            Bitmap bmp = Bitmap.createBitmap(iconSizePx, iconSizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            d.setBounds(0, 0, iconSizePx, iconSizePx);
            d.draw(canvas);
            return bmp;
        } catch (OutOfMemoryError oom) {
            evictAll();
            DiagnosticLogger.log("OOM", "IconCache evicted on " + packageName);
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    public void evictAll() {
        cache.evictAll();
    }

    public void shutdown() {
        executor.shutdownNow();
        cache.evictAll();
    }
}
