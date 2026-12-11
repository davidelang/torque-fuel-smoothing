package com.davidlang.torque.fuelsmoothing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class IdentityTest {
    private fun tmp(): File = TestTemp.dir("identity")

    private fun snapshot(dir: File): Map<String, String> =
        dir.walkTopDown().filter { it.isFile }.associate { it.relativeTo(dir).path to it.readText() }

    private val van = Fingerprint.Fp(
        vin = "1FTBW3XM5HKA12345", calId = "HC3A-14C204-AB", protocol = "ISO 15765-4 (CAN 11/500)",
        bitmaps = mapOf("0100" to "BE3FA813", "0120" to "A005B011"), sessions = 3,
    )
    private val car = Fingerprint.Fp(
        vin = "JTDKB20U093512345", calId = "34715000", protocol = "ISO 15765-4 (CAN 11/500)",
        bitmaps = mapOf("0100" to "98180013", "0120" to "8001A001"), sessions = 3,
    )

    private val known = mapOf("van" to van, "car" to car)

    @Test
    fun test34FingerprintParseMergeAndMatch() {
        val can = listOf("014", "0: 49 02 01 31 46 54", "1: 42 57 33 58 4D 35 48", "2: 4B 41 31 32 33 34 35")
        assertEquals("a complete CAN 0902 block is a VIN", "1FTBW3XM5HKA12345", ProfileStore.parseVin(can))
    }

    @Test
    fun preCanNumberedSetIsAVin() {
        val lines = listOf("49 02 01 31 46 54 42", "49 02 02 57 33 58 4D", "49 02 03 35 48 4B 41", "49 02 04 31 32 33 34", "49 02 05 35")
        assertEquals("1FTBW3XM5HKA12345", ProfileStore.parseVin(lines))
    }

    @Test
    fun shortDeclaredVinBlockIsNotAVin() {
        assertNull(ProfileStore.parseVin(listOf("014", "0: 49 02 01 31 46 54", "1: 42 57 33 58 4D 35 48")))
    }

    @Test
    fun bitmapParsesMode01() {
        assertEquals("BE3FA813", Fingerprint.parseBitmap(listOf("41 00 BE 3F A8 13"), "0100"))
    }

    @Test
    fun mergeCountsASessionThenFirms() {
        val obs = Fingerprint.Fp(protocol = van.protocol, bitmaps = mapOf("0100" to "BE3FA813"))
        val m = Fingerprint.merge(Fingerprint.Fp(), obs)
        assertEquals(1, m.sessions); assertFalse(m.firm)
        assertTrue(Fingerprint.merge(m, obs).firm)
    }

    @Test
    fun vinMatchWinsOverAConflictingCalibrationId() {
        assertEquals("van", Fingerprint.match(Fingerprint.Fp(vin = van.vin, calId = car.calId), known).id)
        assertTrue(Fingerprint.match(Fingerprint.Fp(vin = van.vin), known).certain)
    }

    @Test
    fun calibrationIdIsNotAPhysicalKey() {
        assertNull(Fingerprint.match(Fingerprint.Fp(calId = car.calId), known).id)
    }

    @Test
    fun bitmapIsNotAPhysicalKey() {
        val bm = Fingerprint.match(Fingerprint.Fp(protocol = van.protocol, bitmaps = van.bitmaps), known)
        assertNull(bm.id); assertFalse(bm.certain)
        assertNull(Fingerprint.match(Fingerprint.Fp(protocol = "SAE J1850 PWM", bitmaps = van.bitmaps), known).id)
    }

    @Test
    fun fingerprintJsonRoundTrip() {
        assertEquals(van, Fingerprint.fromJson(Fingerprint.toJson(van)))
    }

    @Test
    fun matchingVinIsNormal() {
        assertTrue(Fingerprint.decide("van", Fingerprint.Fp(vin = van.vin), known) is Fingerprint.Decision.Normal)
    }

    @Test
    fun otherVinRoutesToThatProfile() {
        val r = Fingerprint.decide("van", Fingerprint.Fp(vin = car.vin), known)
        assertTrue(r is Fingerprint.Decision.Route && r.target == "car")
    }

    @Test
    fun otherBitmapIsQuarantineWithoutASuggestion() {
        val q = Fingerprint.decide("van", Fingerprint.Fp(protocol = car.protocol, bitmaps = car.bitmaps), known)
        assertTrue(q is Fingerprint.Decision.Quarantine && q.suggest == null)
    }

    @Test
    fun unknownVinIsQuarantineWithoutASuggestion() {
        val n = Fingerprint.decide("van", Fingerprint.Fp(vin = "WVWZZZ1JZXW000001"), known)
        assertTrue(n is Fingerprint.Decision.Quarantine && n.suggest == null)
    }

    @Test
    fun nothingReadIsQuarantine() {
        assertTrue(Fingerprint.decide("van", Fingerprint.Fp(), known) is Fingerprint.Decision.Quarantine)
    }

    @Test
    fun unknownVinOnALearningProfileIsQuarantine() {
        assertTrue(
            Fingerprint.decide("new", Fingerprint.Fp(vin = "WVWZZZ1JZXW000001"), mapOf("new" to Fingerprint.Fp()))
                is Fingerprint.Decision.Quarantine,
        )
    }

    private fun twoProfiles(): File {
        val root = tmp()
        ProfileStore.migrate(root, null, null, "Vehicle 1", 1L)
        ProfileStore.setProfileField(root, "default", "torqueProfileName", "Van")
        ProfileStore.renameDefaultToSlug(root)
        val carId = ProfileStore.createProfile(root, "Car", 2L)
        Fingerprint.save(ProfileStore.profileDir(root, "van"), van)
        Fingerprint.save(ProfileStore.profileDir(root, carId), car)
        return root
    }

    private fun quarantinedSession(root: File, stamp: Long): File {
        val q = Quarantine.dir(root, stamp)
        val raw = Quarantine.rawDir(q, 1).apply { mkdirs() }
        File(raw, "$stamp-abcd.jsonl").writeText("{\"t\":$stamp,\"lvl\":40,\"fuelGal\":0.1,\"spd\":60}\n")
        return q
    }

    @Test
    fun test35QuarantineNeverWritesWrongProfileAndParksUnassigned() {
        val root = twoProfiles()
        val d = Fingerprint.decide("van", Fingerprint.Fp(protocol = car.protocol, bitmaps = car.bitmaps), Fingerprint.loadAll(root))
        assertTrue(d is Fingerprint.Decision.Quarantine)
        val vanBefore = snapshot(File(root, "profiles/van"))
        val carBefore = snapshot(File(root, "profiles/car"))
        val q = quarantinedSession(root, 1000L)
        // Unanswered close no longer moves the files; resolve(null) leaves them for Unassigned.park.
        assertTrue(Quarantine.resolve(root, q, 1, null).isEmpty())
        val parked = Unassigned.park(root, q, "Van", "Confirm this is van", "kept unassigned",
            listOf(Unassigned.Choice("van", "Use van"), Unassigned.Choice(Fingerprint.NEW_PROFILE, "none, it's new")),
            van, 1000L, 2000L)
        assertTrue(parked != null)
        assertTrue(parked!!.dir.path.contains("/unassigned/1000"))
        assertTrue(Unassigned.hasSessionJsonl(parked.dir))
        assertEquals(1, Unassigned.list(root).size)
        assertEquals(vanBefore, snapshot(File(root, "profiles/van")))
        assertEquals(carBefore, snapshot(File(root, "profiles/car")))
    }

    @Test
    fun test36CertainIdentityRoutesToMatchedProfile() {
        val root = twoProfiles()
        val d = Fingerprint.decide("van", Fingerprint.Fp(vin = car.vin), Fingerprint.loadAll(root))
        assertTrue(d is Fingerprint.Decision.Route)
        val target = (d as Fingerprint.Decision.Route).target
        assertEquals("car", target)
        val vanBefore = snapshot(File(root, "profiles/van"))
        // A held (or user-confirmed) session lands in the matched profile's raw dir only.
        val q = quarantinedSession(root, 2000L)
        val moved = Quarantine.resolve(root, q, 1, target)
        assertEquals(File(root, "profiles/car/raw/2000-abcd.jsonl").path, moved.single().path)
        assertEquals(vanBefore, snapshot(File(root, "profiles/van")))
    }

    @Test
    fun test37NotificationOffersSuggestedAndCreateNew() {
        assertEquals(listOf("car", Fingerprint.NEW_PROFILE), Fingerprint.actions("car"))
        assertEquals(listOf(Fingerprint.NEW_PROFILE), Fingerprint.actions(null))
        val root = twoProfiles()
        val vanBefore = snapshot(File(root, "profiles/van"))
        val now = 1_791_700_000_000L
        val day = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).format(java.util.Date(now))
        val id = Quarantine.confirmTarget(root, Fingerprint.NEW_PROFILE, now, "Vehicle $day")
        assertTrue(id, id.startsWith("vehicle-2026-"))
        assertTrue(File(root, "profiles/$id/profile.json").isFile)
        assertEquals("car", Quarantine.confirmTarget(root, "car", 0L, "Vehicle 1"))
        val moved = Quarantine.resolve(root, quarantinedSession(root, 3000L), 1, id)
        assertEquals(File(root, "profiles/$id/raw/3000-abcd.jsonl").path, moved.single().path)
        assertEquals(vanBefore, snapshot(File(root, "profiles/van")))
    }

    @Test
    fun test100IdentityHeader() {
        assertEquals("C410F1", identityHeader("2216C1", "SAE J1850 PWM"))
        assertEquals("", identityHeader("2216C1", null))
        assertEquals("", identityHeader("2216C1", ""))
        assertEquals("", identityHeader("2216C1", "CAN"))
        assertEquals("", identityHeader("0902", "J1850 PWM"))
    }

    @Test
    fun test150PreCanVinOnlyFromOneCompleteNumberedSet() {
        val vin = "1FTBW3XM5HKA12345"
        // J1979 layout: 5 packets x 4 bytes, packet 1 = 3 bytes of 00 fill + the first character.
        val set = listOf(
            "49 02 01 00 00 00 31", "49 02 02 46 54 42 57", "49 02 03 33 58 4D 35",
            "49 02 04 48 4B 41 31", "49 02 05 32 33 34 35",
        )
        assertEquals(vin, ProfileStore.parseVin(set))
        // Out of order but complete and unique: every packet carries its number, so the set is unambiguous.
        assertEquals(vin, ProfileStore.parseVin(listOf(set[3], set[0], set[4], set[2], set[1])))
        // Missing packet (gap) -> no VIN.
        assertNull(ProfileStore.parseVin(set - set[2]))
        // Duplicate number with different data (two ECUs mixed) -> no VIN, even with the set otherwise complete.
        assertNull(ProfileStore.parseVin(set.take(4) + "49 02 04 48 4B 41 32"))
        // Any repeated number is ambiguous, even with the same data.
        assertNull(ProfileStore.parseVin(set.take(4) + set[3]))
        // A second ECU's extra packet, or a whole second set -> no VIN.
        assertNull(ProfileStore.parseVin(set + "49 02 03 33 58 4D 36"))
        assertNull(ProfileStore.parseVin(set + set))
        // A foreign line mixed in -> no VIN.
        assertNull(ProfileStore.parseVin(set.take(4) + "41 00 BE 3F A8 13"))
        // Wrong numbering (0-based, or a 6th packet instead of the 5th).
        assertNull(ProfileStore.parseVin(set.mapIndexed { i, l -> l.replaceRange(6, 8, "0$i") }))
        assertNull(ProfileStore.parseVin(set.take(4) + "49 02 06 32 33 34 35"))
        // A short middle packet, or more than 3 fill bytes / missing fill -> not 17 characters -> no VIN.
        assertNull(ProfileStore.parseVin(set.toMutableList().also { it[1] = "49 02 02 46 54 42" }))
        assertNull(ProfileStore.parseVin(set.toMutableList().also { it[0] = "49 02 01 41 00 00 31" }))
        // Same VIN checks as the CAN block path: no I/O/Q, not one repeated character.
        assertNull(ProfileStore.parseVin(set.toMutableList().also { it[4] = "49 02 05 32 33 34 49" }))
        assertNull(ProfileStore.parseVin(listOf("49 02 01 00 00 00 31") + (2..5).map { "49 02 0$it 31 31 31 31" }))
        // The van's real 0902 replies: none, or the 7F 09 negative response (service not supported) -> no VIN.
        assertNull(ProfileStore.parseVin(emptyList()))
        assertNull(ProfileStore.parseVin(listOf("7F0902000011")))
        assertNull(ProfileStore.parseVin(listOf("7F 09 02 00 00 11")))
    }

    @Test
    fun test101EveryConnectionReadsVinAndBitmapAnd16C1ProbeIsGatedNoDoubleQueue() {
        // The one check per connection compares protocol + the exact 0100 bitmap (+ 16C1): both are always read,
        // whatever the profile already knows.
        assertEquals(listOf("0902", "0100"), identityQueue())
        val pwm = "SAE J1850 PWM"
        val vin = "1FTBW3XM5HKA12345"
        assertTrue(wantsFordProbe(null, null, false, false, pwm))
        assertTrue(wantsFordProbe("ok", null, false, false, pwm)) // VIN-less: every connection (solid gate)
        assertTrue(wantsFordProbe("no", vin, false, false, pwm)) // VIN vehicle: until a stored "ok"
        assertTrue(wantsFordProbe(null, vin, false, false, pwm))
        assertFalse(wantsFordProbe("ok", vin, false, false, pwm))
        assertFalse(wantsFordProbe(null, null, false, true, pwm)) // already queued (0100 re-ask): no double queue
        assertFalse(wantsFordProbe(null, null, true, false, pwm)) // already answered this read
        assertFalse(wantsFordProbe(null, null, false, false, "ISO 15765-4 (CAN 11/500)")) // never on CAN
        assertFalse(wantsFordProbe(null, null, false, false, null))
    }

}
