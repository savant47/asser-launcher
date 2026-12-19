package com.asser.remote.util;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight ring-buffer diagnostic logger (200 entries) for connection, cast, and APK push troubleshooting.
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
        BUFFER[head] = "[" + ts + "][" + heapMb + "MB][" + tag + "] " + message;
        head = (head + 1) % CAPACITY;
        if (size < CAPACITY) {
            size++;
        }
    }

    public static long usedHeapMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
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
