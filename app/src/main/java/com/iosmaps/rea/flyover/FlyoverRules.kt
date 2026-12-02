package com.iosmaps.rea.flyover

import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Live Flyover format rules (user 2026-12-02: "every time the app opens it checks the box for information about how to
 * handle Flyover in case iOS changes again ... download the new formatting from the box, not require an update ...
 * once per open, no lag"). The iOS web Flyover renderer also reads its WEB_FLYOVER_V2 tune switch here.
 *
 * Why: 2026-12-02 Apple's manifest moved style 98/100 from v1237 to v1490. A current sampled R3D tile had a
 * five-byte georeference prefix but lacked the older six-byte marker, so the older hardcoded search failed there.
 *
 * What the box can change without an app update (file https://204-168-163-118.sslip.io/trackers/static/flyover-rules.json,
 * written by the box checker tools/flyover-rules/check_flyover_format.py):
 *  - georefMarkers: hex byte patterns that precede the 12 georeference doubles (first match wins);
 *  - pinVersion[style]: request this Apple version instead of the manifest's (emergency pin to a known-good version);
 *  - fallbackVersion[style]: when a tile layer fails to decode at the requested version, fetch it again at this one.
 *  - tune.WEB_FLYOVER_V2: 0 keeps the existing direct WebGL path; 1 requests the grouped offscreen path.
 * The iOS web app currently consumes tune values only; marker/pin/fallback fields are parsed for the shared
 * box document but are not yet wired to its R3D source. Unknown layout is an explicit tile error.
 * Tiles are still fetched by the phone straight from Apple; the box only serves this small JSON.
 *
 * Load: [refreshOnce] runs on its own thread at app start — reads the cached copy (filesDir), then asks the box once
 * (4 s timeouts). Until then the built-in [DEFAULT] is used, so nothing ever waits on the network.
 * Invocation: FlyoverWebTiles starts the refresh when the first Flyover plan arrives; ConsumerMapController
 * reads the volatile tune through its bridge and requests another map frame after a successful refresh.
 * Verification: box JSON contract read; new WebView switch and phone behavior remain unverified.
 */
object FlyoverRules {
    class Rules(
        val rulesVersion: Int,
        val georefMarkers: List<ByteArray>,
        val pinVersion: Map<Int, Long>,
        val fallbackVersion: Map<Int, Long>,
        val source: String,
        /** Live tunables: name -> number, read by this app's iOS web Flyover switch and timing hooks. */
        val tune: Map<String, Double> = emptyMap(),
    )

    val DEFAULT = Rules(
        rulesVersion = 0,
        georefMarkers = listOf(byteArrayOf(1, 1, 0, 1, 0x6a)),
        pinVersion = emptyMap(),
        fallbackVersion = mapOf(98 to 1237L, 100 to 1237L),
        source = "built-in",
    )

    const val URL_RULES = "https://204-168-163-118.sslip.io/trackers/static/flyover-rules.json"

    @Volatile var current: Rules = DEFAULT
        private set

    /** Human-readable status for the tile log ("rules v3 from box" / "... from cache (box: timeout)"). */
    @Volatile var status: String = "rules v0 built-in"
        private set

    private val started = AtomicBoolean(false)

    /** Live setting lookups (rules "tune" object, else the caller's built-in default). */
    fun int(key: String, def: Int): Int = current.tune[key]?.toInt() ?: def
    fun long(key: String, def: Long): Long = current.tune[key]?.toLong() ?: def
    fun dbl(key: String, def: Double): Double = current.tune[key] ?: def

    /** Purpose: refresh a validated remote off-switch without delaying the map or raw Apple tile requests.
     * Invocation: FlyoverWebTiles initialization on the first planned Flyover tile.
     * Contract: one daemon thread per process; cache first, then a bounded box request; failures retain prior rules.
     * Verification: shared rule source and box JSON inspected; WebView/device refresh remains unverified. */
    fun refreshOnce(filesDir: File, log: (String) -> Unit = {}) {
        if (!started.compareAndSet(false, true)) return
        Thread({
            val cache = File(filesDir, "flyover-rules.json")
            runCatching { if (cache.exists()) apply(parse(cache.readText(), "cache")) }
                .onFailure { log("flyover rules cache unreadable: ${it.message}") }
            val boxNote = runCatching {
                val c = URL(URL_RULES).openConnection() as HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 4000
                try {
                    if (c.responseCode != 200) error("HTTP ${c.responseCode}")
                    val text = c.inputStream.bufferedReader().use { it.readText() }
                    val r = parse(text, "box")            // validate before saving
                    apply(r)
                    val tmp = File(filesDir, "flyover-rules.json.tmp"); tmp.writeText(text); tmp.renameTo(cache)
                    "ok"
                } finally { c.disconnect() }
            }.getOrElse { "${it.javaClass.simpleName}: ${it.message}" }
            val r = current
            status = "rules v${r.rulesVersion} from ${r.source}" + (if (boxNote == "ok") "" else " (box: $boxNote)") +
                " markers=${r.georefMarkers.joinToString("|") { it.toHex() }} pin=${r.pinVersion} fallback=${r.fallbackVersion} tune=${r.tune}"
            log("flyover $status")
        }, "flyover-rules").apply { isDaemon = true }.start()
    }

    /** Cache is applied first, then the box copy (the box always wins, so it can also roll a rule back). */
    private fun apply(r: Rules) { current = r }

    /** Purpose: reject malformed remote rule data before it can change the active renderer setting.
     * Invocation: refreshOnce reads the cached or box JSON on its worker thread.
     * Contract: markers, versions and finite tune values are validated before publication.
     * Verification: shared Google app parser reused; this app's Android parse remains unverified. */
    fun parse(text: String, source: String): Rules {
        val o = org.json.JSONObject(text)
        val ver = o.getInt("rulesVersion")
        val ma = o.getJSONArray("georefMarkers")
        val markers = (0 until ma.length()).map { hex(ma.getString(it)) }
        require(markers.isNotEmpty() && markers.all { it.size in 3..16 }) { "bad georefMarkers" }
        fun versions(key: String): Map<Int, Long> {
            val m = HashMap<Int, Long>()
            val j = o.optJSONObject(key) ?: return m
            for (k in j.keys()) { if (j.isNull(k)) continue; val v = j.getLong(k); require(v > 0) { "bad $key" }; m[k.toInt()] = v }
            return m
        }
        val tune = HashMap<String, Double>()
        o.optJSONObject("tune")?.let { j -> for (k in j.keys()) { val v = j.getDouble(k); require(v.isFinite()) { "bad tune.$k" }; tune[k] = v } }
        return Rules(ver, markers, versions("pinVersion"), versions("fallbackVersion"), source, tune)
    }

    private fun hex(s: String): ByteArray {
        val t = s.replace(" ", ""); require(t.length % 2 == 0 && t.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) { "bad hex" }
        return ByteArray(t.length / 2) { t.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
}
