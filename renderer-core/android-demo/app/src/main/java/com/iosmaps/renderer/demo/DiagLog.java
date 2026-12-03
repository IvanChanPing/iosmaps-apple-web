package com.iosmaps.renderer.demo;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.os.Build;
import android.util.Log;

/**
 * Purpose: retain local developer performance diagnostics without uploading app data.
 * Invocation: MapActivity calls init; existing tile-loader/renderer callers use log.
 * Contract: debuggable builds only; bounded lines go directly to Android logcat.
 * No network connection, upload worker, queue, toast or retained Context is created.
 * Verification: existing entry points retained; GitHub compiles the native test app.
 */
final class DiagLog {
    private static final int MAX_LINE = 600, MAX_FRAME_LINE = 8192;
    private static final long START = System.nanoTime();
    private static volatile boolean enabled;

    private DiagLog() { }

    static synchronized void init(Context context) {
        enabled = (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        log("session start diag=tile-auth-v1 model=" + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT
                + " cpus=" + Runtime.getRuntime().availableProcessors()
                + " maxMemMB=" + (Runtime.getRuntime().maxMemory() >> 20));
    }

    /** Purpose: preserve timestamped, bounded performance lines locally.
     * Invocation: unchanged log(String) callers. Contract: no network or disk I/O;
     * Android may truncate long frame summaries. Verification: CI compilation. */
    static void log(String line) {
        if (!enabled) return;
        String text = String.format(java.util.Locale.US, "%.3f %s", (System.nanoTime() - START) / 1e9, line);
        int limit = line.startsWith("flyover frame ") ? MAX_FRAME_LINE : MAX_LINE;
        if (text.length() > limit) text = text.substring(0, limit);
        Log.i("DBG/perf", text);
    }
}
