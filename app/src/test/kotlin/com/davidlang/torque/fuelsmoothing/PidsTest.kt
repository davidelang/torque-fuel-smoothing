package com.davidlang.torque.fuelsmoothing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PidsTest {
    @Test
    fun test110PluginPidCatalogIsUniqueAndOmitsRetired() {
        val extras = listOf(2, 3)
        val rows = Pids.allOutputs(extras)
        assertEquals(rows.map { it.name }.distinct(), rows.map { it.name })
        assertEquals(rows.map { it.shortName }.distinct(), rows.map { it.shortName })
        assertEquals(rows.map { it.modeAndPid }.distinct(), rows.map { it.modeAndPid })
        assertTrue(rows.any { it.name == Pids.PLUGIN_SMOOTHED && it.shortName == "SmFuel" })
        assertTrue(rows.any { it.name == Pids.PLUGIN_CORRECTED && it.shortName == "Corr" && it.modeAndPid == Pids.MODE_CORRECTED })
        assertTrue(rows.any { it.name == Pids.PLUGIN_TANK_EST && it.shortName == "TankEst" && it.modeAndPid == Pids.MODE_TANK_EST })
        val t2 = Pids.extraPidNames(2)
        assertTrue(rows.any { it.name == t2.smoothed && it.shortName == t2.shortSm })
        assertTrue(rows.any { it.name == t2.corrected && it.shortName == t2.shortCorr })
        val retired = Pids.retiredNames(extras)
        assertTrue(retired.contains(Pids.PLUGIN_CHUNK_CORRECTED))
        assertTrue(retired.contains(Pids.PLUGIN_CHUNK_REMAINING))
        assertTrue(retired.contains(Pids.PLUGIN_TANK_KALMAN))
        assertTrue(retired.contains(Pids.PLUGIN_KALMAN_DTE))
        assertTrue(retired.contains(t2.remaining))
        assertTrue(retired.contains(t2.dte))
        for (name in retired) {
            assertFalse("retired $name must not be registered or written", rows.any { it.name == name })
        }
        assertEquals("l", Pids.volumeUnit(true))
        assertEquals("gal", Pids.volumeUnit(false))
        assertEquals(Pids.TANK_SIZE_MAX_GAL, Pids.volumeMax(false))
        assertEquals("Corr", Pids.output(Pids.PLUGIN_CORRECTED)!!.shortName)
    }
}
