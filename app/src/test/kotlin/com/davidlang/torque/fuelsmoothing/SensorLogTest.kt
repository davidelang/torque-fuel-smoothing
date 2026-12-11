package com.davidlang.torque.fuelsmoothing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorLogTest {
    private fun reply(accX: Double = 0.012, height: Double = 412.37, bearing: Double = 271.6) =
        doubleArrayOf(accX, -0.0204, 0.998, 1.0, bearing, bearing, 96.54, height, 4.0)

    @Test
    fun test124NeverRequestsOrWritesPosition() {
        val req = SensorLog.request().map { it.lowercase() }
        assertEquals(emptySet<String>(), req.toSet().intersect(SensorLog.FORBIDDEN))
        assertTrue("ff1005" in SensorLog.FORBIDDEN && "ff1006" in SensorLog.FORBIDDEN)
        assertEquals(listOf("ff1220", "ff1221", "ff1222", "ff1223"), req.take(4))
        val o = SensorLog.row(1000L, reply(), SensorLog.State())!!
        assertEquals(emptySet<String>(), positionHits(o))
        assertEquals("sensors", o.getString("event"))
    }

    /** Keys or string values that would be a latitude, longitude, forbidden PID, or absolute height. */
    private fun positionHits(o: org.json.JSONObject): Set<String> {
        val hit = HashSet<String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (positionToken(k)) hit.add(k)
            val v = o.get(k)
            if (v is String && (positionToken(v) || v.lowercase() in SensorLog.FORBIDDEN)) hit.add(v)
        }
        return hit
    }

    private fun positionToken(s: String): Boolean {
        val n = s.lowercase()
        return n.contains("lat") || n.contains("lon") || n == "gpsheight"
    }

    @Test
    fun test125RoundsAndWritesHeightOnlyAsChangeFromFirstFix() {
        val st = SensorLog.State()
        assertNull(SensorLog.row(0L, doubleArrayOf(1.0), st)) // wrong size
        val a = SensorLog.row(1000L, reply(height = 0.0), st)!! // no fix yet: no height base
        assertFalse(a.has("gpsHeightDelta"))
        val b = SensorLog.row(2000L, reply(height = 412.37), st)!!
        assertEquals(0.0, b.getDouble("gpsHeightDelta"), 1e-9)
        val c = SensorLog.row(3000L, reply(accX = 0.01234, height = 409.07, bearing = 271.4), st)!!
        assertEquals(-3.3, c.getDouble("gpsHeightDelta"), 1e-9)
        assertEquals(0.012, c.getDouble("accXg"), 1e-9)
        assertEquals(271L, c.getLong("gpsBearingDeg"))
        assertEquals(96.5, c.getDouble("gpsSpeed"), 1e-9)
    }

    @Test
    fun test126AtMostOneRowPerSecond() {
        val st = SensorLog.State()
        assertTrue(SensorLog.due(st, 10_000L))
        SensorLog.row(10_000L, reply(), st)
        assertFalse(SensorLog.due(st, 10_500L))
        assertTrue(SensorLog.due(st, 11_000L))
        assertTrue(SensorLog.due(st, 5_000L)) // clock went back
        val nan = DoubleArray(SensorLog.PIDS.size) { Double.NaN }
        assertNull(SensorLog.row(12_000L, nan, st))
    }
}
