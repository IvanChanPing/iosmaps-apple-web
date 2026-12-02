package com.example.applemaps.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.webkit.WebResourceResponse
import com.iosmaps.rea.BuildConfig
import com.iosmaps.rea.DiagLog
import com.iosmaps.rea.flyover.AppleFlyoverSource
import com.iosmaps.rea.flyover.FlyoverRules
import org.json.JSONArray
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicLong

/**
 * Purpose: reuse the phone-direct R3D source in the existing WebView's GL context.
 * Invocation: ConsumerMapController intercepts /__iosmaps/flyover/z/x/y on WebView network threads.
 * Contract: the camera supplies the wanted set before fetching; obsolete preparations stop between stages.
 * Two preparations run concurrently, matching the existing independent viewer's preparation slots.
 * Prepared files retain decoded RGBA/vertex bytes, avoiding repeat HEIC decoding and direct-buffer copies.
 * The disk LRU is 256 MB; preparation holds one atlas plus one row, never a second full pixel array.
 * This transport cache budget is separate from the renderer's 64 MB ready queue and 400 MB GPU budget.
 * Release diagnostics remain disabled by BuildConfig.DEBUG and the existing DiagLog gate.
 * Verification: format/source checks precede GitHub compilation; Android HEIC/UI acceptance is separate.
 *
 * Binary contract (little endian): FLW2 magic, version=2, centre latitude/longitude/ground f64,
 * part/splat/group counts u32, flags=0 u32, GPU byte estimate u64 (56 bytes total).
 * Then count/width/height u32 for each part and six f32 for each splat group; then each part's
 * count*20 mesh bytes and width*height*4 straight RGBA8 pixels; finally splatCount*16 original corners.
 * Groups retain their original height-layer range and alpha constants; no Google alignment shift.
 * The remote rule refresh requests one repaint after activation; it never blocks the WebView bridge.
 */
internal class FlyoverWebTiles(context: Context, private val onRulesChanged: () -> Unit) {
    private val source = AppleFlyoverSource(context.cacheDir) { if (BuildConfig.DEBUG) DiagLog.post(it) }
    private val directory = File(context.cacheDir, "flyover-web-v2").apply { mkdirs() }
    private val slots = Semaphore(2, true)
    private val locks = Array(64) { Any() }
    private val cacheLock = Any()
    private val lastPrepareLogMs = AtomicLong(-1)
    @Volatile private var wanted: Set<String> = emptySet()
    @Volatile private var closed = false

    /** Purpose: load the box off-switch once while leaving tile preparation and map startup nonblocking.
     * Invocation: the first requested Flyover tile constructs this lazy source.
     * Contract: callback fires only while this source is open; caller dispatches the repaint on the UI thread.
     * Verification: source/lifecycle review; phone callback timing remains unverified. */
    init {
        FlyoverRules.refreshOnce(context.filesDir) { status ->
            if (BuildConfig.DEBUG) DiagLog.post(status)
            if (!closed) onRulesChanged()
        }
    }

    /** Purpose: reject obsolete decode results without cancelling useful raw-body caching.
     * Invocation: the JS scheduler publishes its current visible/ancestor/preload keys.
     * Contract: immutable set publication; no network, bitmap or GL work on this bridge entry point.
     * Verification: source review; real camera/request ordering checked with the integrated app. */
    fun updatePlan(raw: String) {
        if (closed) return
        val keys = JSONArray(raw)
        wanted = buildSet {
            for (i in 0 until keys.length()) {
                val value = keys.getString(i)
                if (parseKey(value) != null) add(value)
            }
        }
    }

    fun pause() { wanted = emptySet() }
    fun close() { closed = true; wanted = emptySet(); source.shutdown() }

    /** Purpose: serve a prepared stream without duplicating its byte array on the Java heap.
     * Invocation: WebView shouldInterceptRequest, off the UI thread.
     * Contract: 204 means proven empty, 409 means obsolete, 503 means a retryable load/decode failure.
     * Header/body resources are owned by the returned stream; close deletes an oversized uncached file.
     * Verification: binary/header checks and GitHub compile; physical WebView streaming pending. */
    fun response(uri: Uri): WebResourceResponse {
        val key = uri.path.orEmpty().removePrefix("/__iosmaps/flyover/")
        val coordinates = parseKey(key) ?: return status(400, "Bad Request")
        val started = System.nanoTime()
        try {
            checkWanted(key)
            synchronized(locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]) {
                checkWanted(key)
                val cached = File(directory, key.replace('/', '_') + ".bin")
                if (cached.isFile) {
                    cached.setLastModified(System.currentTimeMillis())
                    return stream(cached, false, true)
                }
                slots.acquire()
                try {
                    checkWanted(key)
                    val tile = source.loadTile(coordinates[0], coordinates[1], coordinates[2])
                        ?: return status(204, "No Content")
                    checkWanted(key)
                    val temporary = File.createTempFile("prepared-", ".tmp", directory)
                    try {
                        writeTile(temporary, key, tile)
                        checkWanted(key)
                        val uncached = temporary.length() > PREPARED_DISK_BYTES
                        val file = if (uncached) temporary else {
                            if (!temporary.renameTo(cached)) throw IOException("Prepared tile publication failed")
                            cached
                        }
                        val result = stream(file, uncached)
                        trim(file)
                        // Purpose: retain one real preparation timing without overrunning the shared collector's
                        // 120-request/minute client gate. Invocation: successful prepared-file publication.
                        // Contract: -1 marks the first sample; elapsedRealtime is monotonic since boot, then
                        // one atomic winner per remote WEB_PREP_LOG_MS interval (minimum 1s), debug only.
                        // Failures still report through the existing error path. Phone delivery unverified.
                        if (BuildConfig.DEBUG) {
                            val nowMs = SystemClock.elapsedRealtime()
                            val last = lastPrepareLogMs.get()
                            val interval = FlyoverRules.long("WEB_PREP_LOG_MS", 5000).coerceAtLeast(1000)
                            if ((last < 0 || nowMs - last >= interval) && lastPrepareLogMs.compareAndSet(last, nowMs))
                                DiagLog.post("flyover prepare key=$key bytes=${file.length()} ms=${(System.nanoTime() - started) / 1_000_000}")
                        }
                        return result
                    } catch (error: Exception) {
                        temporary.delete()
                        throw error
                    }
                } finally { slots.release() }
            }
        } catch (_: CancellationException) {
            return status(409, "Obsolete")
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return status(409, "Interrupted")
        } catch (error: Exception) {
            if (BuildConfig.DEBUG) DiagLog.post("flyover prepare failed key=$key ${error.javaClass.simpleName}")
            return status(503, "Unavailable")
        }
    }

    private fun parseKey(key: String): IntArray? {
        val fields = key.split('/')
        if (fields.size != 3) return null
        val z = fields[0].toIntOrNull() ?: return null
        val x = fields[1].toIntOrNull() ?: return null
        val y = fields[2].toIntOrNull() ?: return null
        if (z !in 13..20 || x !in 0 until (1 shl z) || y !in 0 until (1 shl z)) return null
        return intArrayOf(z, x, y)
    }

    private fun checkWanted(key: String) {
        if (closed || key !in wanted || Thread.currentThread().isInterrupted) throw CancellationException()
    }

    private fun status(code: Int, reason: String) = WebResourceResponse(
        "application/octet-stream", null, code, reason, RESPONSE_HEADERS, ByteArrayInputStream(ByteArray(0)),
    )

    private fun stream(file: File, deleteOnClose: Boolean, cacheHit: Boolean = false): WebResourceResponse {
        val input = object : FilterInputStream(FileInputStream(file)) {
            override fun close() {
                try { super.close() } finally { if (deleteOnClose) file.delete() }
            }
        }
        return WebResourceResponse("application/octet-stream", null, 200, "OK",
            RESPONSE_HEADERS + ("X-Flyover-Prepared" to if (cacheHit) "hit" else "miss"), input)
    }

    private fun trim(current: File) = synchronized(cacheLock) {
        val files = directory.listFiles { f -> f.extension == "bin" }.orEmpty().sortedBy { it.lastModified() }
        var bytes = files.sumOf { it.length() }
        for (file in files) {
            if (bytes <= PREPARED_DISK_BYTES) break
            if (file == current) continue
            val length = file.length()
            if (file.delete()) bytes -= length
        }
    }

    /** Purpose: prepare the exact donor geometry and decoded atlas once for repeated GPU residency.
     * Invocation: response after raw decode, holding one preparation slot.
     * Contract: getPixels returns non-premultiplied sRGB ARGB; serialize explicit RGBA channel bytes.
     * Preserve donor UV orientation and layer-group ordering; bitmap is always recycled in finally.
     * Verification: exact FLW2 wire/count checks; Android WebView decoding remains an acceptance gate. */
    private fun writeTile(file: File, key: String, tile: AppleFlyoverSource.Tile) {
        val dimensions = tile.parts.map { part ->
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inScaled = false }
            BitmapFactory.decodeByteArray(part.heic, 0, part.heic.size, options)
            if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Invalid HEIC dimensions")
            if (part.verts.size.toLong() != part.count * 5L) throw IOException("Invalid mesh vertex count")
            options.outWidth to options.outHeight
        }
        if (tile.splats.size.toLong() != tile.splatVerts * 16L || tile.splatVerts % 3 != 0) throw IOException("Invalid splat vertex count")
        if (!tile.ground.isFinite() || tile.splatGroups.size % 6 != 0) throw IOException("Invalid splat group metadata")
        var next = 0
        for (i in tile.splatGroups.indices step 6) {
            val g = tile.splatGroups
            if (!g[i].isFinite() || g[i] <= 0f || !g[i + 1].isFinite() || g[i + 1] <= 0f ||
                !g[i + 2].isFinite() || g[i + 2] != next.toFloat() || !g[i + 3].isFinite() ||
                g[i + 3] <= 0f || g[i + 3] % 3f != 0f || g[i + 3] > tile.splatVerts - next || !g[i + 4].isFinite() ||
                !g[i + 5].isFinite() || g[i + 4] > g[i + 5]) throw IOException("Invalid splat group range")
            next += g[i + 3].toInt()
        }
        if (next != tile.splatVerts) throw IOException("Splat groups do not cover the tile")
        var gpuBytes = tile.splats.size.toLong() + tile.splatVerts * 4L
        tile.parts.forEachIndexed { index, part ->
            gpuBytes += part.count * 20L
            var (width, height) = dimensions[index]
            while (true) {
                gpuBytes += width.toLong() * height * 4
                if (width == 1 && height == 1) break
                width = maxOf(1, width / 2); height = maxOf(1, height / 2)
            }
        }
        val header = ByteBuffer.allocate(56 + tile.parts.size * 12 + tile.splatGroups.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        header.putInt(0x32574c46).putInt(2).putDouble(tile.centreLat).putDouble(tile.centreLon).putDouble(tile.ground)
            .putInt(tile.parts.size).putInt(tile.splatVerts).putInt(tile.splatGroups.size / 6).putInt(0).putLong(gpuBytes)
        tile.parts.forEachIndexed { index, part ->
            header.putInt(part.count).putInt(dimensions[index].first).putInt(dimensions[index].second)
        }
        for (value in tile.splatGroups) header.putFloat(value)
        BufferedOutputStream(file.outputStream(), 65_536).use { output ->
            output.write(header.array())
            tile.parts.forEachIndexed { index, part ->
                checkWanted(key)
                writeVertices(output, part.verts)
                val options = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }
                val bitmap = BitmapFactory.decodeByteArray(part.heic, 0, part.heic.size, options)
                    ?: throw IOException("HEIC atlas decode failed")
                try {
                    val (width, height) = dimensions[index]
                    if (bitmap.width != width || bitmap.height != height) throw IOException("HEIC dimensions changed")
                    val pixels = IntArray(width)
                    val row = ByteArray(Math.multiplyExact(width, 4))
                    for (y in 0 until height) {
                        checkWanted(key)
                        bitmap.getPixels(pixels, 0, width, 0, y, width, 1)
                        for (x in pixels.indices) {
                            val color = pixels[x]; val offset = x * 4
                            row[offset] = (color ushr 16).toByte(); row[offset + 1] = (color ushr 8).toByte()
                            row[offset + 2] = color.toByte(); row[offset + 3] = (color ushr 24).toByte()
                        }
                        output.write(row)
                    }
                } finally { bitmap.recycle() }
            }
            checkWanted(key)
            output.write(tile.splats)
        }
    }

    private fun writeVertices(output: OutputStream, vertices: FloatArray) {
        val bytes = ByteBuffer.allocate(65_536).order(ByteOrder.LITTLE_ENDIAN)
        for (vertex in vertices) {
            if (bytes.remaining() < 4) { output.write(bytes.array(), 0, bytes.position()); bytes.clear() }
            bytes.putFloat(vertex)
        }
        if (bytes.position() > 0) output.write(bytes.array(), 0, bytes.position())
    }

    companion object {
        // Four times the donor's 64 MB decoded cache, on disk instead of retained bitmap/direct-buffer heap.
        private const val PREPARED_DISK_BYTES = 256_000_000L
        private val RESPONSE_HEADERS = mapOf("Cache-Control" to "no-store", "Access-Control-Allow-Origin" to "*")
    }
}
