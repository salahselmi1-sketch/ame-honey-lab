package ps.ame.honeylab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Units
import ps.ame.honeylab.core.density.DensityCalculator
import ps.ame.honeylab.core.moisture.MoistureRegressionModel
import ps.ame.honeylab.core.moisture.Refractometry
import ps.ame.honeylab.core.viscosity.BubbleRise
import ps.ame.honeylab.core.viscosity.FallingBall
import ps.ame.honeylab.core.viscosity.InclineFlow
import kotlin.random.Random

class PhysicsTest {

    @Test fun unitConversions() {
        assertEquals(1500.0, Units.paSToMPaS(1.5), 1e-9)
        assertEquals(0.25, Units.mPaSToPaS(250.0), 1e-12)
        assertEquals(293.15, Units.cToK(20.0), 1e-9)
        assertEquals(68.0, Units.cToF(20.0), 1e-9)
        assertEquals(20.0, Units.fToC(68.0), 1e-9)
        assertEquals(1420.0, Units.gPerMlToKgPerM3(1.42), 1e-9)
        assertEquals(0.1, Units.poiseToPaS(1.0), 1e-12)
    }

    @Test fun waterDensityTanaka() {
        assertEquals(0.998207, DensityCalculator.waterDensity(20.0), 2e-6)
        assertEquals(0.999975, DensityCalculator.waterDensity(4.0), 2e-6)
        assertEquals(0.997047, DensityCalculator.waterDensity(25.0), 2e-6)
    }

    @Test fun densityComputation() {
        val r = DensityCalculator.compute(50.0, 192.0, 100.0, 20.0, 0.01, 0.1) as LabResult.Ok
        assertEquals(1.42, r.value.densityGml, 1e-9)
        assertEquals(1.42 / 0.998207, r.value.specificGravity, 1e-5)
        assertTrue(r.value.uncertaintyGml > 0 && r.value.uncertaintyGml < 0.01)
    }

    @Test fun densityRejectsInvalid() {
        assertFalse(DensityCalculator.compute(50.0, 40.0, 100.0, 20.0, 0.01, 0.1).isOk)
        assertFalse(DensityCalculator.compute(50.0, 192.0, 0.0, 20.0, 0.01, 0.1).isOk)
        assertFalse(DensityCalculator.compute(50.0, 192.0, 100.0, 60.0, 0.01, 0.1).isOk)
    }

    @Test fun refractometryWedmore() {
        // Chataway/Wedmore table: RI 1.5044 ↔ 13.0 % moisture
        assertEquals(13.0, Refractometry.moistureFromRi20(1.5044), 0.1)
        // round trip
        for (w in listOf(14.0, 17.0, 20.0, 23.0)) assertEquals(w, Refractometry.moistureFromRi20(Refractometry.ri20FromMoisture(w)), 1e-9)
        // monotonic: higher RI = lower moisture
        assertTrue(Refractometry.moistureFromRi20(1.49) > Refractometry.moistureFromRi20(1.50))
        // temperature correction: +0.00023 per °C above 20
        assertEquals(1.49115, Refractometry.riTo20C(1.4900, 25.0), 1e-9)
        assertFalse(Refractometry.fromRefractiveIndex(1.33, 20.0).isOk) // water — out of range
    }

    @Test fun fallingBallRecoversKnownViscosity() {
        val eta = 10.0; val d = 3.0; val rs = 7.8; val rf = 1.42; val tube = 30.0
        val vInf = (rs - rf) * 1000 * Units.G * Math.pow(d / 1000, 2.0) / (18 * eta) * 1000 // mm/s
        val vMeas = vInf * FallingBall.faxen(d / tube)
        val r = FallingBall.compute(FallingBall.Input(d, rs, rf, tube, vMeas, vMeas * 0.01, 1.0, 25.0)) as LabResult.Ok
        assertEquals(eta, r.value.pas!!, 1e-9)
        assertTrue(r.value.reynolds!! < 0.1)
        assertEquals(10000.0, r.value.mPas!!, 1e-6)
    }

    @Test fun fallingBallValidity() {
        // wall ratio too large
        assertFalse(FallingBall.compute(FallingBall.Input(16.0, 7.8, 1.42, 30.0, 1.0, null, 1.0, 25.0)).isOk)
        // ball lighter than fluid
        assertFalse(FallingBall.compute(FallingBall.Input(3.0, 1.0, 1.42, 30.0, 1.0, null, 1.0, 25.0)).isOk)
        // water-like fluid → high Reynolds → refused
        assertFalse(FallingBall.compute(FallingBall.Input(3.0, 7.8, 1.0, 30.0, 500.0, null, 1.0, 25.0)).isOk)
        // still accelerating → refused
        assertFalse(FallingBall.compute(FallingBall.Input(3.0, 7.8, 1.42, 30.0, 1.0, null, 1.4, 25.0)).isOk)
    }

    @Test fun bubbleRiseNeedsCalibration() {
        assertFalse(BubbleRise.compute(null, 1.42, 3.0, 1.0, 10.0, 25.0).isOk)
        val cal = (BubbleRise.calibrate(5.0, 1.40, 3.0, 2.0, 10.0, 25.0) as LabResult.Ok).value
        // same bubble, half the speed, same density → double viscosity
        val r = BubbleRise.compute(cal, 1.40, 3.0, 1.0, 10.0, 25.0, refViscosityPas = 5.0) as LabResult.Ok
        assertEquals(10.0, r.value.pas!!, 1e-9)
        assertEquals(2.0, r.value.relativeToReference!!, 1e-9)
        assertFalse(BubbleRise.compute(cal, 1.40, 3.0, 1.0, 12.0, 25.0).isOk) // different tube
    }

    @Test fun inclineRelative() {
        val ref = InclineFlow.Run(2.0, 30.0, 5.0, 1.40, 25.0)
        val s = InclineFlow.Run(1.0, 30.0, 5.0, 1.40, 25.0)
        val r = InclineFlow.relative(s, ref, 8.0) as LabResult.Ok
        assertEquals(2.0, r.value.relativeToReference!!, 1e-9)
        assertEquals(16.0, r.value.pas!!, 1e-9)
        assertFalse(InclineFlow.relative(s, null).isOk)
        assertFalse(InclineFlow.relative(s.copy(angleDeg = 35.0), ref).isOk)
    }

    @Test fun moistureModelGovernance() {
        val rnd = Random(1)
        // too few samples → refused
        assertFalse(MoistureRegressionModel.train(listOf("density"), List(5) { doubleArrayOf(1.4) }, DoubleArray(5) { 17.0 }).isOk)
        // synthetic documented samples: moisture = 100 − 58·density + noise
        val x = List(20) { doubleArrayOf(1.40 + 0.002 * it) }
        val y = DoubleArray(20) { 100 - 58 * x[it][0] + rnd.nextDouble(-0.05, 0.05) }
        val m = (MoistureRegressionModel.train(listOf("density"), x, y) as LabResult.Ok).value
        assertTrue(m.looRmse < 0.1)
        val p = m.predict(doubleArrayOf(1.42)) as LabResult.Ok
        assertEquals(100 - 58 * 1.42, p.value.moisturePercent, 0.1)
        assertEquals(ps.ame.honeylab.core.common.Provenance.ESTIMATED, p.value.provenance)
        assertFalse(m.predict(doubleArrayOf(1.60)).isOk) // extrapolation refused
    }
}
