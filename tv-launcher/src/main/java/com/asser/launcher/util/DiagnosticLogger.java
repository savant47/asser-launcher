package com.asser.launcher.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight in-memory ring-buffer diagnostic logger (max 200 entries).
 * Tracks clicks, heap MB, slow UI operations, LAN events, and download speeds/errors.
 */
public final class DiagnosticLogger {
    private static final int CAPACITY = 200;
    private static final String[] BUFFER = new String[CAPACITY];
    private static int head = 0;
    private static int size = 0;
    private static final SimpleDateFormat TIME_FMT = new SimpleDateFormat("HH:mm:ss", Locale.US);

    private DiagnosticLogger() {
    }

    public static synchronized void log(String tag, String message) {
        long heapMb = usedHeapMb();
        String ts;
        synchronized (TIME_FMT) {
            ts = TIME_FMT.format(new Date());
        }
        String entry = "[" + ts + "][" + heapMb + "MB][" + tag + "] " + message;
        BUFFER[head] = entry;
        head = (head + 1) % CAPACITY;
        if (size < CAPACITY) {
            size++;
        }
    }

    public static long usedHeapMb() {
        Runtime rt = Runtime.getRuntime();
        long used = rt.totalMemory() - rt.freeMemory();
        return used / (1024L * 1024L);
    }

    public static void logSlowOp(String name, long startNanos) {
        long elapsedMs = (System.nanoTime() - startNanos) / 1000000L;
        if (elapsedMs >= 50L) {
            log("JANK", name + " took " + elapsedMs + "ms");
        }
    }

    public static synchronized String dump() {
        StringBuilder sb = new StringBuilder(size * 64);
        int start = (head - size + CAPACITY) % CAPACITY;
        for (int i = 0; i < size; i++) {
            String line = BUFFER[(start + i) % CAPACITY];
            if (line != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    public static synchronized void clear() {
        for (int i = 0; i < CAPACITY; i++) {
            BUFFER[i] = null;
        }
        head = 0;
        size = 0;
    }

    public static synchronized int count() {
        return size;
    }
}
