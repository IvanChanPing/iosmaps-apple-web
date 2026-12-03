package com.iosmaps.renderer.demo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Purpose: prepare complete Canvas-shaped words off the GL/UI threads.
 * Invocation: GL owner requests/polls words and supplies the existing requestRender callback.
 * Contract: bounded 32-word outstanding set and 8 MiB bitmap budget; CPU-only worker uses private
 * Paint copies. Generation reset recycles ready/stale images and never touches GL. Worker errors
 * are rethrown on the render thread into its existing status/uploader path. Idle worker expires.
 * Completed results may be recycled to admit new viewport demand; uploaded/fading textures are
 * independently owned by MapRoadLabels and are never touched here. Active jobs remain coalesced.
 * Verification: Java parsing and installed API signatures; Android raster/thread behavior needs an APK run.
 */
final class LabelRasterQueue {
    static final class Raster {
        final Bitmap bitmap;
        final float left, top;
        Raster(Bitmap bitmap, float left, float top) { this.bitmap = bitmap; this.left = left; this.top = top; }
    }
    private final Paint fill, halo, placeFill, placeHalo;
    private final RasterRequestCache<Raster> requests;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> { Thread t = new Thread(task, "map-word-raster"); t.setDaemon(true); return t; });
    private volatile Runnable wake;
    private int generation;
    private long readyBytes;
    private static final long BITMAP_BYTES = 8L << 20;
    private RuntimeException failure;
    LabelRasterQueue(Paint fill, Paint halo, Paint placeFill, Paint placeHalo) {
        this.fill = new Paint(fill); this.halo = new Paint(halo); worker.allowCoreThreadTimeOut(true);
        this.placeFill = new Paint(placeFill); this.placeHalo = new Paint(placeHalo);
        requests = new RasterRequestCache<>(32, raster -> {
            readyBytes -= raster.bitmap.getAllocationByteCount(); raster.bitmap.recycle();
        });
    }
    void setWake(Runnable wake) { this.wake = wake; }
    // Purpose/invocation: style-qualified admission from the road/place GL owner.
    // Contract: key retains the caller's namespace; text alone is never the shared identity.
    // One worker and one global count/byte bound serve both immutable Paint pairs.
    synchronized Raster poll(String key, String text, boolean place, int maxTexture) {
        if (failure != null) throw failure;
        Raster result = requests.take(key);
        if (result != null) { readyBytes -= result.bitmap.getAllocationByteCount(); return result; }
        if (!requests.begin(key)) return null;
        int epoch = generation;
        worker.execute(() -> prepare(key, text, place, maxTexture, epoch));
        return null;
    }
    private void prepare(String key, String text, boolean place, int maxTexture, int epoch) {
        synchronized (this) { if (epoch != generation) return; }
        Raster result = null;
        RuntimeException error = null;
        Bitmap bitmap = null;
        try {
            Paint face = place ? placeFill : fill, outline = place ? placeHalo : halo;
            float padding = outline.getStrokeWidth() + 2f, advance = face.measureText(text);
            Paint.FontMetrics metrics = face.getFontMetrics();
            int w = Math.max(1, (int) Math.ceil(advance + 2 * padding));
            int h = Math.max(1, (int) Math.ceil(metrics.bottom - metrics.top + 2 * padding));
            if (w > maxTexture - 2 || h > maxTexture - 2)
                throw new IllegalArgumentException("Road label exceeds texture size");
            long bytes = (long) w * h * 4;
            if (bytes > BITMAP_BYTES) throw new IllegalArgumentException("Road label exceeds CPU bitmap budget");
            boolean waitForDrain;
            synchronized (this) {
                if (epoch != generation) return;
                // Ready words that became ineligible must not monopolize the byte budget either.
                // Only completed CPU images are reclaimed; queued jobs and GL textures survive.
                while (readyBytes + bytes > BITMAP_BYTES && requests.recycleOldestReady()) { }
                waitForDrain = readyBytes + bytes > BITMAP_BYTES;
                if (waitForDrain) requests.cancel(key);
            }
            if (waitForDrain) { Runnable callback = wake; if (callback != null) callback.run(); return; }
            bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            canvas.drawText(text, padding + advance / 2, padding - metrics.top, outline);
            canvas.drawText(text, padding + advance / 2, padding - metrics.top, face);
            result = new Raster(bitmap, -advance / 2 - padding,
                    metrics.top - padding + face.getTextSize() * 0.34f);
        } catch (RuntimeException | OutOfMemoryError caught) {
            error = caught instanceof RuntimeException ? (RuntimeException) caught
                    : new IllegalStateException("Road label bitmap allocation failed", caught);
        }
        synchronized (this) {
            if (epoch != generation || error != null) { if (bitmap != null) bitmap.recycle(); }
            else { requests.complete(key, result); readyBytes += bitmap.getAllocationByteCount(); }
            if (epoch == generation && error != null) failure = error;
        }
        Runnable callback = wake;
        if (callback != null) callback.run();
    }
    synchronized void retain(java.util.Set<String> wanted) {
        requests.retain(wanted);
    }
    synchronized void reset() {
        generation++; worker.getQueue().clear();
        requests.clear(); readyBytes = 0; failure = null;
    }
}
