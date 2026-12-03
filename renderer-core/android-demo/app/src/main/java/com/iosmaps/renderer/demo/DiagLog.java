package com.iosmaps.renderer.demo;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.util.Log;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;

/**
 * DiagLog — DEBUG-ONLY performance trace for the tile loader and renderer (Claude 2026-12-01).
 * What it is: a bounded in-memory queue of "DBG/perf" lines, POSTed every 3 s to the box collector
 * (https://204-168-163-118.sslip.io/imelog/iosmaps-renderer-perf) so the developer reads the trace
 * without the user forwarding anything. Lines also go to logcat under tag DBG/perf.
 * Contract: log() never blocks the caller (main or GL thread); queue drops oldest past 3000 lines;
 * upload runs on its own daemon thread bound to a validated INTERNET network; failures are dropped.
 * Removal: this class and every DiagLog.log call are temporary (debugging-mode Phase 3 strips them).
 */
final class DiagLog {
    private static final String ENDPOINT = "https://204-168-163-118.sslip.io/imelog/iosmaps-renderer-perf";
    private static final int MAX_QUEUE = 3000, MAX_LINE = 600;
    private static final int MAX_FRAME_LINE = 8192, MAX_QUEUE_CHARS = MAX_QUEUE * MAX_LINE;
    private static final ArrayDeque<String> queue = new ArrayDeque<>();
    private static int queueChars;   // guarded by queue; extended summaries must not enlarge the old aggregate RAM bound
    private static volatile ConnectivityManager connectivity;
    private static Thread uploader;
    private static volatile Context appContext;
    private static String lastError; private static int failedBatches; private static boolean toastShown;
    private static final long START = System.nanoTime();

    private DiagLog() { }

    static synchronized void init(Context context) {
        if (uploader != null) return;
        connectivity = context.getSystemService(ConnectivityManager.class);
        appContext = context.getApplicationContext();
        uploader = new Thread(DiagLog::run, "diag-upload");
        uploader.setDaemon(true);
        uploader.start();
        log("session start build=20 model=" + Build.MODEL + " sdk=" + Build.VERSION.SDK_INT
                + " cpus=" + Runtime.getRuntime().availableProcessors()
                + " maxMemMB=" + (Runtime.getRuntime().maxMemory() >> 20));
    }

    /** Purpose: retain the appended Flyover heap fields on the existing HTTP path. Invocation: existing log callers.
     *  Contract: only the 2 s Flyover summary gets 8192 chars; all other lines keep 600, and total queued characters
     *  keep the old 3000*600 bound. Logcat may truncate independently; uploader sends the retained complete line.
     *  Verification: source/parse review only; no Android build or runtime was requested. */
    static void log(String line) {
        String text = String.format(java.util.Locale.US, "%.3f %s", (System.nanoTime() - START) / 1e9, line);
        int limit = line.startsWith("flyover frame ") ? MAX_FRAME_LINE : MAX_LINE;
        if (text.length() > limit) text = text.substring(0, limit);
        Log.i("DBG/perf", text);
        synchronized (queue) {
            while (queue.size() >= MAX_QUEUE || queueChars + text.length() > MAX_QUEUE_CHARS) queueChars -= queue.removeFirst().length();
            queue.addLast(text);
            queueChars += text.length();
        }
    }

    private static void run() {
        while (true) {
            try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
            StringBuilder body = new StringBuilder();
            synchronized (queue) {
                while (!queue.isEmpty()) body.append(queue.pollFirst()).append('\n');
                queueChars = 0;
            }
            if (body.length() == 0) continue;
            // No silent loss (Claude 2026-12-01: builds 16-19 delivered nothing and every error was swallowed + the batch
            // dropped). Try the validated network, then the default route; on failure keep the batch (bounded), record
            // the exact error, show it once on screen, and report it inside the first batch that gets through.
            String text = body.toString();
            if (failedBatches > 0 && lastError != null)
                text = "upload recovered after " + failedBatches + " failed batches; last error: " + lastError + "\n" + text;
            String error = post(text, validatedNetwork());
            if (error != null) error = error + " | default route: " + post(text, null);
            if (error == null || error.endsWith("default route: null")) {
                failedBatches = 0; lastError = null;
                continue;
            }
            failedBatches++; lastError = error;
            Log.w("DBG/perf", "upload failed (" + failedBatches + "): " + error);
            synchronized (queue) {
                String[] lines = body.toString().split("\n");
                for (int i = lines.length - 1; i >= 0 && queue.size() < MAX_QUEUE; i--) {
                    if (queueChars + lines[i].length() > MAX_QUEUE_CHARS) break;
                    queue.addFirst(lines[i]); queueChars += lines[i].length();
                }
            }
            showUploadErrorOnce(error);
        }
    }

    /** One POST; returns null on HTTP 2xx, else the exception/status text. */
    private static String post(String text, Network network) {
        try {
            URL url = new URL(ENDPOINT);
            HttpURLConnection c = (HttpURLConnection) (network != null ? network.openConnection(url) : url.openConnection());
            c.setRequestMethod("POST"); c.setDoOutput(true);
            c.setConnectTimeout(10000); c.setReadTimeout(10000);
            c.setRequestProperty("X-Device", Build.MODEL);
            c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
            try (OutputStream out = c.getOutputStream()) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
            int code = c.getResponseCode(); c.disconnect();
            return code >= 200 && code < 300 ? null : "HTTP " + code;
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }
    private static void showUploadErrorOnce(String error) {
        Context ctx = appContext;
        if (toastShown || ctx == null) return;
        toastShown = true;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                android.widget.Toast.makeText(ctx, "Map log upload failed: " + error, android.widget.Toast.LENGTH_LONG).show());
    }

    private static Network validatedNetwork() {
        ConnectivityManager cm = connectivity;
        if (cm == null) return null;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) return n;
        }
        return null;
    }
}
