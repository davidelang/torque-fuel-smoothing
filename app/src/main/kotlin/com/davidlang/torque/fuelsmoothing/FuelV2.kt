package com.davidlang.torque.fuelsmoothing

import java.io.File

internal class FuelSession(
    val name: String,
    val t: DoubleArray,
    val raw: DoubleArray,
    val sm: DoubleArray,
    val used: DoubleArray,
    val spd: DoubleArray,
    val fill: BooleanArray,
)


internal data class TankPublish(
    val rHat: Double,
    val remaining: Double,
    val correctedPct: Double,
    val mpgRecent: Double,
    val dte: Double,
    val dteGauge0: Double,
    val sized: Boolean = true,
)

/**
 * Raw session files. The chunk fit, the raw replay, and the live ledger are gone.
 * The gauge reads curve.json. [TankPublish] remains for the low-end carry.
 */
internal object FuelV2 {
    const val KM_PER_MILE = 1.609344
    const val FROZEN_S = Pieces.FROZEN_S

    /** [caps]: session id -> byte length; that file is read only up to its last complete line before it (uncached). */
    fun loadSessions(dir: File, exclude: Set<String> = emptySet(), caps: Map<String, Long> = emptyMap()): List<FuelSession> {
        val out = ArrayList<FuelSession>()
        for (f in sessionFiles(dir, exclude)) {
            val cap = caps[f.name.removeSuffix(".jsonl")]
            val parts = if (cap != null) parseSession(f, cap) else RollupCache.session(f) { parseSession(it) }
            out.addAll(parts)
        }
        return out
    }

    /** Raw session files in name (time) order, without [exclude] (open sessions, by session id). */
    fun sessionFiles(dir: File, exclude: Set<String> = emptySet()): List<File> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(".jsonl") } ?: emptyArray())
            .filter { it.name.removeSuffix(".jsonl") !in exclude }.sortedBy { it.name }

    /** Complete lines among the first [maxBytes] bytes (a partially appended last line is dropped). */
    fun linesUpTo(file: File, maxBytes: Long): List<String> {
        val n = minOf(maxBytes, file.length()).toInt().coerceAtLeast(0)
        val buf = ByteArray(n)
        java.io.RandomAccessFile(file, "r").use { it.readFully(buf) }
        val end = buf.lastIndexOf('\n'.code.toByte())
        if (end < 0) return emptyList()
        return String(buf, 0, end, Charsets.UTF_8).split('\n')
    }

    /**
     * One session per counter-monotonic part. A finite used more than 1e-9 below the previous finite used
     * starts a part (that row is its first sample). Parts shorter than 2 samples are omitted. The last
     * part keeps the file id; earlier parts are `<fileId>~<k>` with k from 1. Raw bytes are not rewritten.
     */
    fun parseSession(file: File, maxBytes: Long? = null): List<FuelSession> {
        val t = ArrayList<Double>()
        val raw = ArrayList<Double>()
        val sm = ArrayList<Double>()
        val used = ArrayList<Double>()
        val spd = ArrayList<Double>()
        val fill = ArrayList<Boolean>()
        val lines: Sequence<String> = if (maxBytes != null) linesUpTo(file, maxBytes).asSequence() else file.readLines().asSequence()
        for (line in lines) {
            val s = line.trim()
            if (s.isEmpty() || s.contains("\"event\"") || !s.contains("\"t\"")) continue
            val ms = num(s, "t") ?: continue
            t.add(ms / 1000.0)
            val rawPct = num(s, "rawPct") ?: num(s, "lvl") ?: Double.NaN
            // lvl < 0 is the explicit missing flag; older new-format rows marked ok:false carried a
            // glitch/held value (often 0). Both are missing levels; fuel stays cumulative and counted.
            val missing = !rawPct.isFinite() || rawPct < 0.0 || s.contains("\"ok\":false")
            raw.add(if (missing) Double.NaN else rawPct)
            sm.add(if (missing) Double.NaN else num(s, "smoothedPct") ?: num(s, "sm") ?: Double.NaN)
            used.add(num(s, "fuelUsedGal") ?: num(s, "fuelGal") ?: 0.0)
            spd.add(num(s, "speed") ?: num(s, "spd") ?: 0.0)
            fill.add(
                s.contains("\"fill\":true") || s.contains("\"fill\": true") || s.contains("\"mode\":\"FILL\""),
            )
        }
        val id = file.name.removeSuffix(".jsonl")
        val start = ArrayList<Int>()
        start.add(0)
        var prev = Double.NaN
        for (i in used.indices) {
            val u = used[i]
            if (u.isFinite() && prev.isFinite() && u < prev - 1e-9) {
                FsLog.i("FuelSmooth", "fuel counter drop $id t=${t[i]} used $prev -> $u")
                start.add(i)
            }
            if (u.isFinite()) prev = u
        }
        val tailAt = start.last()
        val spans = ArrayList<Pair<Int, Int>>()
        for (k in start.indices) {
            val a = start[k]
            val b = if (k + 1 < start.size) start[k + 1] else used.size
            if (b - a >= 2) spans.add(a to b)
        }
        val out = ArrayList<FuelSession>(spans.size)
        var part = 0
        for ((a, b) in spans) {
            val name = if (a == tailAt) id else "$id~${++part}"
            out.add(
                FuelSession(
                    name = name,
                    t = DoubleArray(b - a) { t[a + it] },
                    raw = DoubleArray(b - a) { raw[a + it] },
                    sm = DoubleArray(b - a) { sm[a + it] },
                    used = DoubleArray(b - a) { used[a + it] },
                    spd = DoubleArray(b - a) { spd[a + it] },
                    fill = BooleanArray(b - a) { fill[a + it] },
                ),
            )
        }
        return out
    }


    private fun num(line: String, key: String): Double? {
        val token = "\"$key\""
        val i = line.indexOf(token)
        if (i < 0) return null
        val colon = line.indexOf(':', i + token.length)
        if (colon < 0) return null
        var p = colon + 1
        while (p < line.length && line[p].isWhitespace()) p++
        if (p >= line.length) return null
        val start = p
        if (line[p] == '-') p++
        val mark = p
        while (p < line.length && (line[p].isDigit() || line[p] == '.' || line[p] == 'e' || line[p] == 'E' || line[p] == '+' || line[p] == '-')) {
            if ((line[p] == '+' || line[p] == '-') && p > mark && line[p - 1] != 'e' && line[p - 1] != 'E') break
            p++
        }
        if (p == start || (p == start + 1 && line[start] == '-')) return null
        return line.substring(start, p).toDoubleOrNull()
    }
}
