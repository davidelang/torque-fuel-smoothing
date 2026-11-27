package com.davidlang.torque.fuelsmoothing

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CurveRollupTest {
    @Test
    fun test151NullKalmanRunStillRefreshesTankEstAndDoesNotDrawGapsAsZero() {
        val dir = Files.createTempDirectory("curve-null-run").toFile()
        try {
            Curve.load(dir, Curve.linear().copy(usableGal = 16.0))
            Curve.setAutoTune(dir, true)
            val curveText = File(dir, Curve.FILE).readText()
            assertFalse(File(dir, Curve.EST).isFile)

            Curve.onKalmanRun(dir, Kalman.FitRun(false, null))

            assertEquals(curveText, File(dir, Curve.FILE).readText())
            assertTrue(Curve.autoTuneOn(dir))
            val est = Curve.readEst(dir)
            assertEquals("curve", est.method)
            assertEquals(16.0, est.gal!!, 1e-9)
            val view = Curve.readLinearity(dir)
            assertTrue(view != null)
            assertNull(view!!.kalman)
            assertEquals(40.0, view.curve[40], 1e-9)
            assertTrue(view.points.isEmpty())
            val shadow = File(dir, Curve.SHADOW).readText().trim().lineSequence().last()
            val row = JSONObject(shadow)
            assertEquals("held:not-saved", row.getString("decision"))
            assertFalse(row.getBoolean("publishable"))
            assertTrue(row.isNull("g98"))
            assertEquals("on", row.getString("autoTune"))
            assertEquals(16.0, row.getDouble("tankEstGal"), 1e-9)
            assertEquals("curve", row.getString("tankEstMethod"))

            assertTrue(Curve.chartSample(null, 10).isNaN())
            assertEquals(0.0, Curve.chartSample(doubleArrayOf(0.0), 0), 0.0)
            assertTrue(Curve.chartError(null, 10.0).isNaN())
            assertTrue(Curve.chartError(emptyList(), 10.0).isNaN())
            assertTrue(Curve.chartError(listOf(50.0 to 1.5), 10.0).isNaN())
            assertEquals(0.0, Curve.chartError(listOf(50.0 to 0.0), 50.0), 0.0)
            assertEquals(2.0, Curve.chartError(listOf(10.4 to 2.0), 10.0), 0.0)
        } finally {
            dir.deleteRecursively()
        }
    }
}
