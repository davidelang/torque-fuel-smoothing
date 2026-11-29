package com.davidlang.torque.fuelsmoothing

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/**
 * One curve file per tank. The gauge maps the smoothed percent through [FILE] and nothing else.
 * Load and Kalman promotion are the only writers. A load also turns Auto-tune off.
 */
internal data class FuelCurve(
    val kind: String,
    val version: String,
    val profileId: String?,
    val sourceId: String?,
    val savedMs: Long,
    val vehicle: String?,
    val points: List<Pair<Double, Double>>,
    val zeroIn: Double,
    val maxReliableIn: Double,
    val usableGal: Double?,
    val aboveMaxReliableGal: Double?,
    val reserveGal: Double?,
    val lowSmoothTriggerIn: Double?,
    val volumeUnit: String?,
    val notes: String,
)

internal data class TankEst(val gal: Double?, val method: String)

internal data class LinearityView(
    val points: List<Pair<Double, Double>>,
    val curve: DoubleArray,
    val kalman: DoubleArray?,
)

internal object Curve {
    const val FILE = "curve.json"
    const val AUTO = "auto-tune"
    const val EST = "tank-est.json"
    const val LINEARITY = "linearity.json"
    const val SHADOW = "kalman-shadow.jsonl"
    const val VERSION = 1
    const val CORRECTED_PID_FILE = "corrected-pid.txt"
    internal const val KIND_IDENTITY = "identity"
    internal const val KIND_KALMAN = "kalman"
    internal const val KIND_EXTERNAL = "external"
    private val KINDS = setOf(KIND_IDENTITY, KIND_KALMAN, KIND_EXTERNAL)
    private val RETIRED = listOf(
        "model.json", "model-band.json", "model-raw.json", "pieces.jsonl", "segments.jsonl",
        "chunks.jsonl", "learn-chunks.jsonl", "fills.jsonl", "gap.txt",
    )

    /** English only. Not passed to translation. See docs/facts/translations.md. */
    val EXPORT_PROMPT: String = """
Fuel Smoothing export

curve.json is the only map the gauge uses. Each smoothed sample is mapped through that curve. The linear curve leaves the percent equal to the smoothed percent.

model-kalman.json is the Kalman fit. It replaces curve.json only while the tank file auto-tune says on. Turning Auto-tune on does not apply a fit that already finished. The next rollup is the first one that may. While Auto-tune is off, the fit is stored for the error curve and the shadow log, and curve.json stays as it is.

A load replaces curve.json and turns Auto-tune off. Loading the linear curve is how the gauge goes back to output equal to the smoothed input. There is no revert and no reset.

tank-est.json and linearity.json are displays. They do not move the gauge, the low-end carry, or the stale-level guard. curves/ holds previous curve.json files. Nothing in the app restores them.

Raw session files are the recorded samples. An open session is only the bytes that were already on disk. profile.json has the VIN field removed and the last four VIN characters removed from the profile name. A profile id is not a VIN.
""".trim()

    /** English only. Not passed to translation. See docs/facts/translations.md. */
    val EXPORT_FORMAT: String = """
Fuel Smoothing export format

PROMPT.txt is this note's companion. Both stay English.

profile.json is the vehicle profile with the vin field removed and the last-four VIN token removed from name.

tanks/<id>/ holds one tank. Tank 1 is tanks/1 even though on the phone it lives in the profile directory.

raw/*.jsonl are the session logs, unchanged. A session that was still open is cut at the byte length already on disk.

chains.json is the burn-chain file from the last rollup.

curve.json version 1 is the gauge map. in is logged percent times 255/100. out is gallons-linear on 0-255, and the displayed percent is 100 times out/255. At or above maxReliableIn the percent is 100. At or below zeroIn it is 0. source.kind is identity, kalman, or external. usableGal is gallons from the 0% point to the 100% point, or null. aboveMaxReliableGal and reserveGal stay null until a loaded curve sets them. lowSmoothTriggerIn is the smoothed-percent threshold for the low-end smoother, or null to keep the settings value.

curves/*.json are earlier curve.json bytes. The app does not read them back into the gauge.

model-kalman.json is the Kalman model. It is not the live map by itself.

auto-tune is the text on or off. A Kalman run does not change it. A load sets off.

kalman-shadow.jsonl is one JSON line per Kalman run: time, version, g98, sd98, complete, publishable, distance from the curve that was active, auto-tune, tank estimate and method, and decision (promoted, held:auto-tune-off, held:not-publishable, held:not-saved, or migrated for the line written when curve.json was first made from an existing Kalman model).

tank-est.json is the tank estimate and its method (curve, kalman, linear, entered for the tank size stored in profile.json, or none). It is not fed back into the gauge.

linearity.json is the error curve: for each hard burn chain, fuel burned minus the gallons a straight-line gauge expects (gauge percent change times the tank estimate / 100), against the gauge level, plus the active curve and the latest Kalman fit sampled as percents.

fills.jsonl is one line per fuel add found by the burn chains: the session id and that session's first sample time in seconds.

gap.txt is one line per session: the smoothed percent change while it was recorded (loggedPct), the change since the previous session ended (gapPct), and that change in gallons through the active curve and the tank estimate (gapGal, na when there is no tank estimate).
""".trim()

    fun linear(): FuelCurve = FuelCurve(
        kind = KIND_IDENTITY,
        version = "linear",
        profileId = null,
        sourceId = null,
        savedMs = 0L,
        vehicle = null,
        points = listOf(0.0 to 0.0, 255.0 to 255.0),
        zeroIn = 0.0,
        maxReliableIn = 255.0,
        usableGal = null,
        aboveMaxReliableGal = null,
        reserveGal = null,
        lowSmoothTriggerIn = null,
        volumeUnit = null,
        notes = "",
    )

    /** Displayed percent. The linear curve returns [smoothedPct]. */
    fun percent(curve: FuelCurve, smoothedPct: Double): Double {
        if (!smoothedPct.isFinite()) return Double.NaN
        val inn = smoothedPct * 255.0 / 100.0
        if (inn >= curve.maxReliableIn) return 100.0
        if (inn <= curve.zeroIn) return 0.0
        val out = interpolate(curve.points, inn)
        return (100.0 * out / 255.0).coerceIn(0.0, 100.0)
    }

    fun maxPercent(curve: FuelCurve): Double = curve.maxReliableIn * 100.0 / 255.0

    fun autoTuneOn(dir: File): Boolean {
        val f = File(dir, AUTO)
        if (!f.isFile) return false
        return f.readText().trim() == "on"
    }

    fun setAutoTune(dir: File, on: Boolean) {
        dir.mkdirs()
        AtomicFile.write(File(dir, AUTO), if (on) "on\n" else "off\n")
    }

    /**
     * First start: a tank with no curve file gets one before the gauge publishes.
     * Tank 1 with a publishable Kalman model keeps that shape and Auto-tune on, and the shadow log gets a
     * "migrated" line. Every other case gets the linear curve and Auto-tune off.
     * Old chunk, band, and raw-replay products are moved once into retired/.
     * A missing tank-est.json (first start, before the first rollup) is written here, so Tank Est is
     * there from the first drive.
     */
    fun ensure(dir: File): FuelCurve {
        dir.mkdirs()
        retireOnce(dir)
        val f = File(dir, FILE)
        if (f.isFile) {
            val cur = parse(f.readText())
            if (cur != null) {
                if (!File(dir, EST).isFile) refreshDisplays(dir, cur)
                return cur
            }
            FsLog.w("FuelSmooth", "curve.json unreadable in ${dir.path}; gauge uses the linear curve in memory")
            return linear()
        }
        val tank = ProfileStore.tankNumber(dir)
        val model = if (tank <= 1) Kalman.loadModel(dir) else null
        val migrated = model?.let { fromKalman(it, System.currentTimeMillis(), profileIdOf(dir), fuelSourceOf(dir)) }
        return if (migrated != null && model != null) {
            writeNew(dir, migrated)
            setAutoTune(dir, true)
            val est = refreshDisplays(dir, migrated)
            appendShadow(dir, model, true, distance(migrated, model), true, est, "migrated")
            FsLog.i("FuelSmooth", "curve migrated from Kalman tank=$tank g98=${model.g98} sd98=${model.sd98} " +
                "tankEst=${est.gal} (${est.method})")
            migrated
        } else {
            val lin = linear()
            writeNew(dir, lin)
            setAutoTune(dir, false)
            val est = refreshDisplays(dir, lin)
            FsLog.i("FuelSmooth", "curve created linear tank=$tank tankEst=${est.gal} (${est.method})")
            lin
        }
    }

    /** Writes tank-est.json and linearity.json for [curve] from the stored Kalman model and burn chains. */
    private fun refreshDisplays(dir: File, curve: FuelCurve): TankEst {
        val model = Kalman.loadModel(dir)
        val chains = BurnChains.load(dir)
        val est = estimate(curve, model, chains, enteredGalOf(dir))
        if (est.gal == null) FsLog.w("FuelSmooth", "Tank Est unknown in ${dir.path}: no curve size, Kalman fit, " +
            "20% of hard burn chains, or stored tank size")
        writeEst(dir, est)
        writeLinearity(dir, curve, model, chains, est)
        return est
    }

    fun read(dir: File): FuelCurve = ensure(dir)

    /** The one load writer. Replaces the curve when the bytes change and sets Auto-tune off. */
    fun load(dir: File, curve: FuelCurve) {
        dir.mkdirs()
        retireOnce(dir)
        replace(dir, curve.copy(savedMs = System.currentTimeMillis()), turnOff = true)
    }

    fun loadLinear(dir: File) {
        load(dir, linear())
    }

    /**
     * After a Kalman run inside the rollup. A saved publishable fit replaces the curve only when
     * Auto-tune is already on. Turning Auto-tune on does not call this.
     * A run that writes no model still refreshes tank-est.json, linearity.json, and the shadow log.
     * The chart keeps the model already on disk; it does not invent a fit.
     */
    fun onKalmanRun(dir: File, run: Kalman.FitRun) {
        val attempted = run.attempted
        val before = ensure(dir)
        val auto = autoTuneOn(dir)
        val publishable = Kalman.publishable(attempted)
        val decision = when {
            attempted == null || !run.saved -> "held:not-saved"
            !publishable -> "held:not-publishable"
            !auto -> "held:auto-tune-off"
            else -> "promoted"
        }
        var active = before
        if (decision == "promoted" && attempted != null) {
            val next = fromKalman(attempted, System.currentTimeMillis(), profileIdOf(dir), fuelSourceOf(dir))
            if (next != null) active = replace(dir, next, turnOff = false)
        }
        val disk = Kalman.loadModel(dir)
        val chains = BurnChains.load(dir)
        val est = estimate(active, disk, chains, enteredGalOf(dir))
        if (est.gal == null) FsLog.w("FuelSmooth", "Tank Est unknown in ${dir.path} after the Kalman run")
        writeEst(dir, est)
        val chartModel = attempted ?: disk
        writeLinearity(dir, active, chartModel, chains, est)
        val dist = if (attempted == null) Double.NaN else distance(before, attempted)
        appendShadow(dir, attempted, publishable, dist, auto, est, decision)
    }

    /** A missing sample is not a 0% map. A stored 0 stays 0. */
    fun chartSample(samples: DoubleArray?, x: Int): Double =
        if (samples != null && x in samples.indices && samples[x].isFinite()) samples[x] else Double.NaN

    /** No error point within 2 gauge points of [x] is a gap, not 0 gal. A stored 0 stays 0. */
    fun chartError(points: List<Pair<Double, Double>>?, x: Double): Double {
        val hit = points?.minByOrNull { abs(it.first - x) } ?: return Double.NaN
        if (abs(hit.first - x) > 2.0 || !hit.second.isFinite()) return Double.NaN
        return hit.second
    }

    /**
     * Tank Est: the curve's usableGal, else a publishable Kalman g98, else a linear estimate from hard burn
     * chains covering at least 20 % of the gauge, else [enteredGal] (the tank size stored in profile.json).
     */
    fun estimate(curve: FuelCurve, kalman: Kalman.Model?, chains: List<BurnChains.Chain>, enteredGal: Double? = null): TankEst {
        curve.usableGal?.takeIf { it.isFinite() && it > 0.0 }?.let { return TankEst(it, "curve") }
        if (Kalman.publishable(kalman)) return TankEst(kalman!!.g98, "kalman")
        val hard = chains.filter { it.gapPct == 0.0 && it.spanPct > 0.0 && it.burnedGal.isFinite() }
        val span = hard.sumOf { it.spanPct }
        val burn = hard.sumOf { it.burnedGal }
        if (span >= 20.0 && burn > 0.0) return TankEst(100.0 * burn / span, "linear")
        enteredGal?.takeIf { it.isFinite() && it > 0.0 }?.let { return TankEst(it, "entered") }
        return TankEst(null, "none")
    }

    fun readEst(dir: File): TankEst {
        val f = File(dir, EST)
        if (!f.isFile) return TankEst(null, "none")
        return runCatching {
            val o = JSONObject(f.readText())
            val method = o.optString("method", "none")
            val gal = if (o.isNull("gal")) null else o.optDouble("gal", Double.NaN).takeIf { it.isFinite() && it > 0.0 }
            TankEst(gal, method)
        }.getOrDefault(TankEst(null, "none"))
    }

    fun readLinearity(dir: File): LinearityView? {
        val f = File(dir, LINEARITY)
        if (!f.isFile) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val pts = ArrayList<Pair<Double, Double>>()
            val arr = o.optJSONArray("points") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val level = p.optDouble("level", Double.NaN)
                val diff = p.optDouble("diffGal", Double.NaN)
                if (level.isFinite() && diff.isFinite()) pts.add(level to diff)
            }
            LinearityView(pts, samplesOf(o.optJSONArray("curve")), samplesOf(o.optJSONArray("kalman")).takeIf { o.has("kalman") && !o.isNull("kalman") })
        }.getOrNull()
    }

    fun parse(text: String): FuelCurve? = runCatching { parseOrThrow(text) }.getOrNull()

    fun importWarning(curve: FuelCurve, vehicle: String?, sourceId: String?): String? {
        val notes = ArrayList<String>()
        val fileVehicle = curve.vehicle?.trim().orEmpty()
        val here = vehicle?.trim().orEmpty()
        if (fileVehicle.isNotEmpty() && here.isNotEmpty() && fileVehicle != here) {
            notes.add("vehicle $fileVehicle")
        }
        val fileSrc = curve.sourceId?.trim().orEmpty()
        val src = sourceId?.trim().orEmpty()
        if (fileSrc.isNotEmpty() && src.isNotEmpty() && fileSrc != src && src != FuelDetect.NONE) {
            notes.add("source $fileSrc")
        }
        if (notes.isEmpty()) return null
        return notes.joinToString("; ")
    }

    /** Header plus one Torque custom-PID row. ModeAndPID empty. Equation is [torqueId]. */
    fun overrideCsv(torqueId: String): String {
        val name = Pids.PLUGIN_CORRECTED.replace("\"", "")
        return "\"Name\",\"ShortName\",\"ModeAndPID\",\"Equation\",\"Min Value\",\"Max Value\",\"Units\",\"Header\"\n" +
            "\"$name\",\"Corr\",\"\",\"[$torqueId]\",\"0\",\"100\",\"%\",\"\"\n"
    }

    fun exportVehicle(profileDir: File, stage: File, openCaps: Map<String, Long>) {
        stage.mkdirs()
        File(stage, "PROMPT.txt").writeText(EXPORT_PROMPT + "\n")
        File(stage, "FORMAT.txt").writeText(EXPORT_FORMAT + "\n")
        val profile = File(profileDir, "profile.json")
        if (profile.isFile) File(stage, "profile.json").writeText(exportedProfile(profile.readText()))
        val tanks = ArrayList<Int>()
        tanks.add(1)
        val extra = File(profileDir, "tanks")
        extra.listFiles()?.filter { it.isDirectory && it.name.toIntOrNull() in 2..8 }?.forEach { tanks.add(it.name.toInt()) }
        for (tank in tanks.distinct().sorted()) {
            val src = if (tank <= 1) profileDir else File(profileDir, "tanks/$tank")
            if (!src.isDirectory && tank > 1) continue
            val dst = File(stage, "tanks/$tank")
            dst.mkdirs()
            copyIf(File(src, "chains.json"), File(dst, "chains.json"))
            copyIf(File(src, FILE), File(dst, FILE))
            copyIf(File(src, Kalman.MODEL), File(dst, Kalman.MODEL))
            copyIf(File(src, SHADOW), File(dst, SHADOW))
            copyIf(File(src, EST), File(dst, EST))
            copyIf(File(src, LINEARITY), File(dst, LINEARITY))
            copyIf(File(src, AUTO), File(dst, AUTO))
            copyIf(File(src, ProfileStore.FILLS), File(dst, ProfileStore.FILLS))
            copyIf(File(src, ProfileStore.GAP), File(dst, ProfileStore.GAP))
            val curves = File(src, "curves")
            if (curves.isDirectory) copyTree(curves, File(dst, "curves"), emptyMap())
            val raw = File(src, "raw")
            if (raw.isDirectory) copyTree(raw, File(dst, "raw"), openCaps.filterKeys { it.startsWith("$tank/") }.mapKeys { it.key.removePrefix("$tank/") })
        }
    }

    fun zip(stage: File, out: OutputStream) {
        ZipOutputStream(out).use { zip ->
            val root = stage.absoluteFile
            stage.walkTopDown().filter { it.isFile }.forEach { f ->
                val name = f.relativeTo(root).invariantSeparatorsPath
                zip.putNextEntry(ZipEntry(name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    fun fromKalman(m: Kalman.Model, nowMs: Long, profileId: String?, sourceId: String?): FuelCurve? {
        if (!Kalman.publishable(m)) return null
        val maxPct = 98.0
        val maxIn = maxPct * 255.0 / 100.0
        val pts = ArrayList<Pair<Double, Double>>(99)
        var prev = 0.0
        for (pct in 0..98) {
            val inn = pct * 255.0 / 100.0
            val g = Kalman.gallons(m.g, pct.toDouble())
            var out = if (g.isFinite()) 255.0 * g / m.g98 else prev
            if (!out.isFinite()) out = prev
            out = out.coerceIn(0.0, 255.0)
            if (out < prev) out = prev
            prev = out
            pts.add(inn to out)
        }
        return FuelCurve(
            kind = KIND_KALMAN,
            version = "kalman-v5",
            profileId = profileId,
            sourceId = sourceId,
            savedMs = nowMs,
            vehicle = null,
            points = pts,
            zeroIn = 0.0,
            maxReliableIn = maxIn,
            usableGal = m.g98,
            aboveMaxReliableGal = null,
            reserveGal = null,
            lowSmoothTriggerIn = null,
            volumeUnit = null,
            notes = "",
        )
    }

    private fun replace(dir: File, next: FuelCurve, turnOff: Boolean): FuelCurve {
        val text = toJson(next)
        val f = File(dir, FILE)
        val prev = if (f.isFile) f.readText() else null
        if (prev == null) {
            AtomicFile.write(f, text)
        } else if (prev != text) {
            val arch = File(dir, "curves")
            arch.mkdirs()
            var dest = File(arch, "${System.currentTimeMillis()}.json")
            var k = 1
            while (dest.exists()) dest = File(arch, "${System.currentTimeMillis()}-${k++}.json")
            dest.writeText(prev)
            AtomicFile.write(f, text)
        }
        if (turnOff) setAutoTune(dir, false)
        return next
    }

    private fun writeNew(dir: File, curve: FuelCurve) {
        AtomicFile.write(File(dir, FILE), toJson(curve))
    }

    private fun writeEst(dir: File, est: TankEst) {
        val o = JSONObject().put("method", est.method)
        if (est.gal != null && est.gal.isFinite()) o.put("gal", est.gal) else o.put("gal", JSONObject.NULL)
        AtomicFile.write(File(dir, EST), o.toString())
    }

    private fun writeLinearity(dir: File, curve: FuelCurve, kalman: Kalman.Model?, chains: List<BurnChains.Chain>, est: TankEst) {
        val o = JSONObject()
        val pts = JSONArray()
        val gal = est.gal?.takeIf { it.isFinite() && it > 0.0 }
        if (gal != null) {
            for (c in chains) {
                if (c.gapPct != 0.0 || c.spanPct <= 0.0) continue
                // Baseline is a straight-line gauge: gauge % change x Tank Est, not the active curve.
                if (!c.startPct.isFinite() || !c.endPct.isFinite()) continue
                val span = abs(c.startPct - c.endPct)
                val expected = span * gal / 100.0
                val diff = c.burnedGal - expected
                if (!diff.isFinite()) continue
                pts.put(JSONObject().put("level", (c.startPct + c.endPct) / 2.0).put("diffGal", diff))
            }
        }
        o.put("points", pts)
        o.put("curve", percentSamples(curve))
        if (kalman != null && kalman.g98.isFinite() && kalman.g98 > 0.0) o.put("kalman", kalmanSamples(kalman))
        else o.put("kalman", JSONObject.NULL)
        AtomicFile.write(File(dir, LINEARITY), o.toString())
    }

    private fun percentSamples(curve: FuelCurve): JSONArray {
        val a = JSONArray()
        for (x in 0..100) a.put(percent(curve, x.toDouble()))
        return a
    }

    private fun kalmanSamples(m: Kalman.Model): JSONArray {
        val a = JSONArray()
        val maxIn = 98.0 * 255.0 / 100.0
        for (x in 0..100) {
            val inn = x * 255.0 / 100.0
            val y = if (inn >= maxIn) 100.0 else (100.0 * Kalman.gallons(m.g, x.toDouble()) / m.g98).coerceIn(0.0, 100.0)
            a.put(y)
        }
        return a
    }

    private fun samplesOf(arr: JSONArray?): DoubleArray {
        val out = DoubleArray(101)
        if (arr == null) return out
        for (i in 0..100) out[i] = if (i < arr.length()) arr.optDouble(i, Double.NaN) else Double.NaN
        return out
    }

    private fun appendShadow(
        dir: File,
        attempted: Kalman.Model?,
        publishable: Boolean,
        distance: Double,
        auto: Boolean,
        est: TankEst,
        decision: String,
    ) {
        val o = JSONObject()
            .put("t", System.currentTimeMillis())
            .put("version", "kalman-v5")
        if (attempted == null) {
            o.put("g98", JSONObject.NULL).put("sd98", JSONObject.NULL).put("complete", JSONObject.NULL)
        } else {
            o.put("g98", attempted.g98).put("sd98", attempted.sd98).put("complete", attempted.complete)
        }
        o.put("publishable", publishable)
            .put("distance", if (distance.isFinite()) distance else JSONObject.NULL)
            .put("autoTune", if (auto) "on" else "off")
            .put("tankEstGal", if (est.gal != null && est.gal.isFinite()) est.gal else JSONObject.NULL)
            .put("tankEstMethod", est.method)
            .put("decision", decision)
        File(dir, SHADOW).appendText(o.toString() + "\n")
    }

    private fun distance(curve: FuelCurve, model: Kalman.Model): Double {
        if (!model.g98.isFinite() || model.g98 <= 0.0) return Double.NaN
        var s = 0.0
        var n = 0
        for (p in 0..98) {
            val a = percent(curve, p.toDouble())
            val b = (100.0 * Kalman.gallons(model.g, p.toDouble()) / model.g98).coerceIn(0.0, 100.0)
            if (a.isFinite() && b.isFinite()) {
                s += abs(a - b)
                n++
            }
        }
        return if (n == 0) Double.NaN else s / n
    }

    private fun retireOnce(dir: File) {
        val mark = File(dir, "retired/.moved")
        if (mark.isFile) return
        val dest = File(dir, "retired")
        for (name in RETIRED) {
            val f = File(dir, name)
            if (!f.isFile) continue
            dest.mkdirs()
            var to = File(dest, name)
            var k = 2
            while (to.exists()) to = File(dest, "$name.$k").also { k++ }
            if (!f.renameTo(to)) FsLog.w("FuelSmooth", "could not retire ${f.path}")
        }
        dest.mkdirs()
        mark.writeText("1\n")
    }

    private fun interpolate(points: List<Pair<Double, Double>>, inn: Double): Double {
        if (points.isEmpty()) return inn
        if (inn <= points.first().first) return points.first().second
        if (inn >= points.last().first) return points.last().second
        for (i in 1 until points.size) {
            val x0 = points[i - 1].first
            val y0 = points[i - 1].second
            val x1 = points[i].first
            val y1 = points[i].second
            if (inn <= x1) {
                val d = x1 - x0
                if (d <= 0.0) return y1
                return y0 + (inn - x0) / d * (y1 - y0)
            }
        }
        return points.last().second
    }

    private fun parseOrThrow(text: String): FuelCurve {
        val o = JSONObject(text)
        if (o.optInt("version", 0) != VERSION) throw IllegalArgumentException("version")
        val src = o.getJSONObject("source")
        val kind = src.getString("kind")
        if (kind !in KINDS) throw IllegalArgumentException("kind")
        val arr = o.getJSONArray("points")
        if (arr.length() < 2) throw IllegalArgumentException("points")
        val points = ArrayList<Pair<Double, Double>>(arr.length())
        var prevIn = Double.NEGATIVE_INFINITY
        var prevOut = Double.NEGATIVE_INFINITY
        for (i in 0 until arr.length()) {
            val row = arr.getJSONArray(i)
            val inn = row.getDouble(0)
            val out = row.getDouble(1)
            if (!inn.isFinite() || !out.isFinite()) throw IllegalArgumentException("point")
            if (inn <= prevIn) throw IllegalArgumentException("in")
            if (out < prevOut || out < 0.0 || out > 255.0) throw IllegalArgumentException("out")
            prevIn = inn
            prevOut = out
            points.add(inn to out)
        }
        val zero = o.getDouble("zeroIn")
        val maxIn = o.getDouble("maxReliableIn")
        if (!zero.isFinite() || !maxIn.isFinite() || maxIn < zero) throw IllegalArgumentException("ends")
        if (points.first().first > zero || points.last().first < maxIn) throw IllegalArgumentException("span")
        return FuelCurve(
            kind = kind,
            version = src.optString("version", ""),
            profileId = src.optString("profileId", "").ifBlank { null },
            sourceId = src.optString("sourceId", "").ifBlank { null },
            savedMs = src.optLong("savedMs", 0L),
            vehicle = o.optString("vehicle", "").ifBlank { null },
            points = points,
            zeroIn = zero,
            maxReliableIn = maxIn,
            usableGal = optGal(o, "usableGal"),
            aboveMaxReliableGal = optGal(o, "aboveMaxReliableGal"),
            reserveGal = optGal(o, "reserveGal"),
            lowSmoothTriggerIn = optGal(o, "lowSmoothTriggerIn"),
            volumeUnit = o.optString("volumeUnit", "").ifBlank { null },
            notes = o.optString("notes", ""),
        )
    }

    private fun optGal(o: JSONObject, key: String): Double? {
        if (!o.has(key) || o.isNull(key)) return null
        return o.optDouble(key, Double.NaN).takeIf { it.isFinite() }
    }

    private fun toJson(c: FuelCurve): String {
        val src = JSONObject()
            .put("kind", c.kind)
            .put("version", c.version)
            .put("profileId", c.profileId ?: JSONObject.NULL)
            .put("sourceId", c.sourceId ?: JSONObject.NULL)
            .put("savedMs", c.savedMs)
        val pts = JSONArray()
        for ((inn, out) in c.points) pts.put(JSONArray().put(num(inn)).put(num(out)))
        return JSONObject()
            .put("version", VERSION)
            .put("source", src)
            .put("points", pts)
            .put("zeroIn", num(c.zeroIn))
            .put("maxReliableIn", num(c.maxReliableIn))
            .put("usableGal", c.usableGal?.let { num(it) } ?: JSONObject.NULL)
            .put("aboveMaxReliableGal", c.aboveMaxReliableGal?.let { num(it) } ?: JSONObject.NULL)
            .put("reserveGal", c.reserveGal?.let { num(it) } ?: JSONObject.NULL)
            .put("lowSmoothTriggerIn", c.lowSmoothTriggerIn?.let { num(it) } ?: JSONObject.NULL)
            .put("volumeUnit", c.volumeUnit ?: JSONObject.NULL)
            .put("notes", c.notes)
            .put("vehicle", c.vehicle ?: JSONObject.NULL)
            .toString()
    }

    private fun num(x: Double): Double = String.format(Locale.US, "%.6f", x).toDouble()

    private fun profileIdOf(dir: File): String? {
        val parts = dir.absoluteFile.invariantSeparatorsPath.split('/').filter { it.isNotEmpty() }
        val i = parts.indexOf("profiles")
        return if (i >= 0 && i + 1 < parts.size) parts[i + 1] else null
    }

    /** Tank 1's stored tank size (profile.json tankGal), or null. Extra tanks have none here. */
    private fun enteredGalOf(dir: File): Double? {
        if (ProfileStore.tankNumber(dir) > 1) return null
        val f = File(dir, "profile.json")
        if (!f.isFile) return null
        val o = runCatching { JSONObject(f.readText()) }
            .onFailure { FsLog.w("FuelSmooth", "profile.json unreadable in ${dir.path}: ${it.message}") }
            .getOrNull() ?: return null
        if (!o.has("tankGal") || o.isNull("tankGal")) return null
        return o.optString("tankGal", "").trim().toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 }
    }

    private fun fuelSourceOf(dir: File): String? {
        if (ProfileStore.tankNumber(dir) > 1) return null
        val f = File(dir, "profile.json")
        if (!f.isFile) return null
        return runCatching { JSONObject(f.readText()).optString("fuelSource", "") }.getOrNull()?.ifBlank { null }
    }

    private fun exportedProfile(text: String): String {
        val o = runCatching { JSONObject(text) }.getOrElse { return text }
        o.remove("vin")
        val name = o.optString("name", "")
        if (name.isNotEmpty()) o.put("name", stripVinToken(name))
        return o.toString()
    }

    private fun stripVinToken(name: String): String {
        val parts = name.split(" · ")
        if (parts.size < 3) return name
        val token = parts[parts.size - 2]
        if (token.length != 4 || !token.all { it.isLetterOrDigit() }) return name
        return (parts.dropLast(2) + parts.last()).joinToString(" · ")
    }

    private fun copyIf(src: File, dst: File) {
        if (!src.isFile) return
        dst.parentFile?.mkdirs()
        src.copyTo(dst, overwrite = true)
    }

    private fun copyTree(src: File, dst: File, caps: Map<String, Long>) {
        dst.mkdirs()
        src.walkTopDown().filter { it.isFile }.forEach { f ->
            val rel = f.relativeTo(src).invariantSeparatorsPath
            val out = File(dst, rel)
            out.parentFile?.mkdirs()
            val cap = caps[rel] ?: caps[f.name]
            if (cap != null) copyPrefix(f, out, cap) else f.copyTo(out, overwrite = true)
        }
    }

    private fun copyPrefix(src: File, dst: File, maxBytes: Long) {
        src.inputStream().use { inp ->
            dst.outputStream().use { out ->
                val buf = ByteArray(8192)
                var left = maxBytes.coerceAtLeast(0L)
                while (left > 0L) {
                    val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    left -= n
                }
            }
        }
    }
}
