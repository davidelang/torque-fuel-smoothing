package com.davidlang.torque.fuelsmoothing

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ProfileOdoTest {
    private class Fixture(val root: File, val sessions: File, val now: Long)

    private fun fixture(): Fixture {
        val root = TestTemp.dir("profile-odo")
        val sessions = File(root, "sessions").apply { mkdirs() }
        File(sessions, "1791007200000-abcd.jsonl").writeText(
            """
            {"event":"open","t0":1791007200000}
            {"t":1791007200000,"rawPct":40,"smoothedPct":40,"fuelUsedGal":1,"speed":0,"fill":false}
            {"t":1791007201000,"rawPct":39,"smoothedPct":39,"fuelUsedGal":2,"speed":0,"fill":false}
            {"t":1791007202000,"rawPct":80,"smoothedPct":80,"fuelUsedGal":0.4,"speed":0,"fill":true}
            """.trimIndent() + "\n",
        )
        File(root, "bins.json").writeText("{\"bins\":[],\"reserve\":0}")
        File(root, "last-session-end.json").writeText("{}")
        File(root, "sessions-t2").mkdirs()
        File(root, "sessions-t2/1000-bbbb.jsonl").writeText(
            """
            {"event":"open","t0":1000}
            {"t":1000,"rawPct":10,"smoothedPct":10,"fuelUsedGal":0.1,"speed":0,"fill":false}
            {"t":2000,"rawPct":9,"smoothedPct":9,"fuelUsedGal":0.2,"speed":0,"fill":false}
            """.trimIndent() + "\n",
        )
        File(root, "bins-t2.json").writeText("{}")
        return Fixture(root, sessions, ProfileStore.RESET_MS + 86_400_000L)
    }

    private fun migrate(root: File, now: Long, seed: ProfileStore.LedgerSeed?) =
        ProfileStore.migrate(root, "E350", seed, "Vehicle 1", now)

    /** First migrate, then the rename migrate, then the no-op migrate. Returns the root. */
    private fun migrated(f: Fixture): File {
        migrate(f.root, f.now, ProfileStore.LedgerSeed(10.0, 1.5, 30.0))
        migrate(f.root, f.now, null)
        migrate(f.root, f.now, null)
        return f.root
    }

    @Test
    fun test13MigrationIsIdempotentAndSelectsByTorqueName() {
        val f = fixture()
        val dir = migrate(f.root, f.now, ProfileStore.LedgerSeed(10.0, 1.5, 30.0))
        assertEquals("migration creates the default profile", "default", dir.name)
        val profile = File(dir, "profile.json").readText()
        assertTrue(profile.contains("\"schema\":2"))
        assertTrue(profile.contains("Vehicle 1"))
        assertTrue(profile.contains("E350"))
        assertFalse(File(f.root, "profiles/default/legacy").exists())
        assertTrue(File(f.root, "sessions").isDirectory)
        assertTrue(File(f.root, "bins.json").isFile)
        assertTrue(File(f.root, "last-session-end.json").isFile)
        assertTrue(File(f.root, "sessions-t2").isDirectory)
        assertTrue(File(f.root, "bins-t2.json").isFile)
        assertTrue(File(f.root, "active-profile.json").isFile)
        assertTrue(File(dir, "profile.json").isFile)
        assertTrue(File(dir, "ledger.json").readText().contains("10"))
    }

    @Test
    fun migrationRenameIsIdempotent() {
        val f = fixture()
        migrate(f.root, f.now, ProfileStore.LedgerSeed(10.0, 1.5, 30.0))
        migrate(f.root, f.now, null)
        assertFalse("second migrate renames default", File(f.root, "profiles/default").exists())
        val before = paths(f.root)
        migrate(f.root, f.now, null)
        assertEquals("third migrate is a no-op", before, paths(f.root))
        assertFalse(File(f.root, "profiles/default/legacy").exists())
        assertTrue(File(f.sessions, "1791007200000-abcd.jsonl").isFile)
    }

    @Test
    fun firstConnectStoresTheVinOnTheTorqueName() {
        val f = fixture()
        val root = migrated(f)
        val first = ProfileStore.select(root, "1FTESTVIN00000009", "E350", f.now)
        assertEquals("e350", first.id)
        assertFalse(first.created)
        assertEquals("", first.vinNote)
        assertEquals("1FTESTVIN00000009", ProfileStore.storedVin(root, "e350"))
    }

    @Test
    fun sameTorqueNameDoesNotCreateAProfile() {
        val f = fixture()
        val root = migrated(f)
        ProfileStore.select(root, "1FTESTVIN00000009", "E350", f.now)
        assertEquals("e350", ProfileStore.select(root, null, "e350", f.now).id)
    }

    @Test
    fun torqueNameSelectsDespiteADifferentVin() {
        val f = fixture()
        val root = migrated(f)
        ProfileStore.select(root, "1FTESTVIN00000009", "E350", f.now)
        File(root, "profiles/other").mkdirs()
        File(root, "profiles/other/profile.json").writeText(
            "{\"id\":\"other\",\"name\":\"Van\",\"vin\":\"1FTESTVIN00000001\",\"torqueProfileName\":\"Van\",\"schema\":2}",
        )
        val cross = ProfileStore.select(root, "1FTESTVIN00000001", "E350", f.now)
        assertEquals("e350", cross.id)
        assertEquals("VIN mismatch 1FTESTVIN00000001", cross.vinNote)
        assertEquals("1FTESTVIN00000009", ProfileStore.storedVin(root, "e350"))
        assertEquals("other", ProfileStore.select(root, null, "Van", f.now).id)
    }

    @Test
    fun unknownTorqueNameCreatesAProfile() {
        val f = fixture()
        val root = migrated(f)
        ProfileStore.select(root, "1FTESTVIN00000009", "E350", f.now)
        val made = ProfileStore.select(root, null, "Wife's Civic", f.now)
        assertTrue(made.created)
        assertEquals("wife-s-civic", made.id)
        assertTrue(File(root, "profiles/wife-s-civic/raw").isDirectory)
        assertEquals("Wife's Civic", ProfileStore.profileField(root, made.id, "torqueProfileName"))
        assertEquals("E350", ProfileStore.profileField(root, "e350", "torqueProfileName"))
        val again = ProfileStore.select(root, null, "Wife's Civic", f.now)
        assertEquals(made.id, again.id)
        assertFalse(again.created)
    }

    @Test
    fun blankTorqueNameStaysOnTheActiveProfile() {
        val f = fixture()
        val root = migrated(f)
        assertEquals(ProfileStore.activeId(root), ProfileStore.select(root, null, "  ", f.now).id)
    }

    @Test
    fun retainRawDeletesNothing() {
        val f = fixture()
        val now = f.now
        val rawDir = File(f.root, "retain/raw").apply { mkdirs() }
        val old = File(rawDir, "old.jsonl")
        ProfileStore.sparse(old, ProfileStore.RAW_CAP_BYTES + 1024)
        old.setLastModified(now - ProfileStore.RAW_KEEP_MS - 86_400_000L)
        val fresh = File(rawDir, "fresh.jsonl")
        fresh.writeText("keep\n")
        fresh.setLastModified(now)
        val chunks = File(f.root, "retain/chunks.jsonl")
        chunks.parentFile?.mkdirs()
        chunks.writeText("keep\n")
        val legacy = File(f.root, "retain/legacy/keep.txt")
        legacy.parentFile?.mkdirs()
        legacy.writeText("keep\n")
        ProfileStore.retainRaw(rawDir, now)
        assertFalse("pruning is disabled", ProfileStore.RAW_PRUNE_ENABLED)
        assertTrue(old.exists())
        assertTrue(fresh.exists())
        assertTrue(chunks.isFile)
        assertTrue(legacy.isFile)
    }

    @Test
    fun test14OdometerAndProbeCommands() {
        val drop = Odometer()
        drop.pin(1000.0, 0.0)
        drop.onCounter("0131", 100.0)
        val beforeDrop = drop.miles
        drop.onCounter("0131", 0.0)
        assertEquals("a counter drop does not reduce miles", beforeDrop, drop.miles, 1e-6)
        val reset = drop.events.map { JSONObject(it) }.single { it.getString("event") == "counterReset" }
        assertEquals("0131", reset.getString("counter"))
        assertEquals(100.0, reset.getDouble("before"), 0.0)
        assertEquals(0.0, reset.getDouble("after"), 0.0)
    }

    @Test
    fun counterWrapKeepsMilesContinuous() {
        val km = 1.0 / FuelV2.KM_PER_MILE
        val wrap = Odometer()
        wrap.pin(0.0, 0.0)
        wrap.onCounter("0131", 65535.0)
        val atEnd = wrap.miles
        wrap.onCounter("0131", 1.0)
        assertTrue(wrap.miles + 1e-6 >= atEnd)
        assertEquals(0.0 + (1.0 + 65535.0) * km, wrap.miles, 1e-4)
    }

    @Test
    fun pinPlusCounterAddsMiles() {
        val km = 1.0 / FuelV2.KM_PER_MILE
        val pin = Odometer()
        pin.pin(5000.0, 10.0)
        pin.onCounter("0131", 20.0)
        assertEquals(5000.0 + 10.0 * km, pin.miles, 1e-6)
    }

    @Test
    fun unloggedGapRecordsFuel() {
        val drop = Odometer()
        assertEquals(null, drop.unloggedLine(0.4, 15.0))
        val line = JSONObject(checkNotNull(drop.unloggedLine(0.6, 15.0)))
        assertTrue(line.getBoolean("unlogged"))
        assertEquals(0.6, line.getDouble("gapMiles"), 1e-9)
    }

    @Test
    fun fordCanProbeCommands() {
        val services = setOf("01", "09", "21", "22")
        val fordCan = SourceProbe.commandsFor(null, "Ford", "ISO 15765-4", false)
        assertTrue(fordCan.isNotEmpty())
        assertTrue(fordCan.all { it.command.take(2) in services })
        assertTrue(fordCan.none { it.row == 31 })
        assertTrue(SourceProbe.rowIsListed(31))
        assertEquals("18DA1AF1", SourceProbe.headerArg("DA1A"))
    }

    @Test
    fun hondaProbeHeader() {
        val honda = SourceProbe.commandsFor(null, "Honda", "ISO15765", false)
        assertEquals("18DA10F1", honda.first { it.command == "222660" }.header)
    }

    @Test
    fun pwmProbeOmitsCanOnly() {
        val services = setOf("01", "09", "21", "22")
        val pwm = SourceProbe.commandsFor("1FTSW21P0XEA00001", "Ford", "SAE J1850 PWM", true)
        assertTrue(pwm.none { it.canOnly })
        assertTrue(pwm.all { it.command.take(2) in services })
        assertTrue(pwm.none { it.row == 31 })
    }

    private fun paths(root: File): List<String> {
        return root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).path }.sorted().toList()
    }
}
