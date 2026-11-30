package com.iosmaps.rea

import android.os.Build
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import kotlin.concurrent.thread

/**
 * DiagLog — fire-and-forget diagnostics uploader to the box collector
 * (https://204-168-163-118.sslip.io/imelog/iosmaps-map). Bounded queue (drop-oldest, 64 lines,
 * 300 chars each) on one background thread so it can never block the UI or grow unbounded.
 */
object DiagLog {
    private const val URL_STR = "https://204-168-163-118.sslip.io/imelog/iosmaps-map"
    private val queue = ArrayBlockingQueue<String>(64)
    private val worker = thread(name = "DiagLog", isDaemon = true) {
        while (true) {
            val line = queue.take()
            runCatching {
                (URL(URL_STR).openConnection() as HttpURLConnection).run {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 5000; readTimeout = 5000
                    setRequestProperty("X-Device", Build.MODEL)
                    outputStream.use { it.write(line.toByteArray()) }
                    responseCode; disconnect()
                }
            }
        }
    }

    fun post(msg: String) {
        worker.isAlive
        val line = "${System.currentTimeMillis()} ${msg.take(300)}"
        if (!queue.offer(line)) { queue.poll(); queue.offer(line) }
    }

    /** Purpose: preserve the donor controller's diagnostic entry point through the existing bounded uploader.
     * Invocation: ConsumerMapController events. Contract: same queue/length cap; no second worker or sink.
     * Verification: source adapter review; delivery remains an on-device check. */
    fun log(tag: String, vararg fields: String) = post("$tag ${fields.joinToString(" ")}")
}
