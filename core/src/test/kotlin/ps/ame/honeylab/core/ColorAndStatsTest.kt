package ps.ame.honeylab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ps.ame.honeylab.core.color.ColorAnalyzer
import ps.ame.honeylab.core.color.ColorCalibration
import ps.ame.honeylab.core.color.ColorScience
import ps.ame.honeylab.core.color.Lab
import ps.ame.honeylab.core.color.PfundEstimator
import ps.ame.honeylab.core.color.Rgb
import ps.ame.honeylab.core.color.UsdaColorClass
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.stats.LinearFit
import ps.ame.honeylab.core.stats.PolynomialFit
import ps.ame.honeylab.core.stats.Statistics

class ColorAndStatsTest {

    @Test fun deltaE2000SharmaPairs() {
        // Sharma, Wu & Dalal (2005) test data
        assertEquals(2.0425, ColorScience.deltaE2000(Lab(50.0, 2.6772, -79.7751), Lab(50.0, 0.0, -82.7485)), 1e-4)
        assertEquals(2.3669, ColorScience.deltaE2000(Lab(50.0, 0.0, 0.0), Lab(50.0, -1.0, 2.0)), 1e-4)
        assertEquals(27.1492, ColorScience.deltaE2000(Lab(50.0, 2.5, 0.0), Lab(73.0, 25.0, -18.0)), 1e-4)
        assertEquals(0.0, ColorScience.deltaE2000(Lab(60.0, 10.0, 30.0), Lab(60.0, 10.0, 30.0)), 1e-12)
    }

    @Test fun srgbToLab() {
        val w = ColorScience.toLab(Rgb(255.0, 255.0, 255.0))
        assertEquals(100.0, w.l, 0.01); assertEquals(0.0, w.a, 0.01); assertEquals(0.0, w.b, 0.01)
        val k = ColorScience.toLab(Rgb(0.0, 0.0, 0.0))
        assertEquals(0.0, k.l, 1e-6)
        // sRGB red ≈ L 53.24, a 80.09, b 67.20
        val r = ColorScience.toLab(Rgb(255.0, 0.0, 0.0))
        assertEquals(53.24, r.l, 0.05); assertEquals(80.09, r.a, 0.1); assertEquals(67.20, r.b, 0.1)
    }

    @Test fun hsv() {
        val h = ColorScience.toHsv(Rgb(255.0, 128.0, 0.0))
        assertEquals(30.1, h.h, 0.2); assertEquals(1.0, h.s, 1e-9); assertEquals(1.0, h.v, 1e-9)
        assertEquals(240.0, ColorScience.toHsv(Rgb(0.0, 0.0, 255.0)).h, 1e-9)
    }

    @Test fun colorAnalyzerUniformPatch() {
        val px = IntArray(400) { (0xFF shl 24) or (200 shl 16) or (140 shl 8) or 40 }
        val r = ColorAnalyzer.analyze(px) as LabResult.Ok
        assertEquals(100.0, r.value.homogeneity, 1e-6)
        assertFalse(r.value.calibrated)
        assertFalse(ColorAnalyzer.analyze(IntArray(400) { -1 }).isOk) // all clipped white
    }

    @Test fun colorCalibrationRecoversDistortion() {
        val refs = listOf(Rgb(200.0, 150.0, 60.0), Rgb(120.0, 80.0, 30.0), Rgb(240.0, 220.0, 180.0), Rgb(60.0, 60.0, 60.0),
            Rgb(180.0, 60.0, 50.0), Rgb(70.0, 140.0, 70.0), Rgb(60.0, 90.0, 170.0), Rgb(230.0, 230.0, 230.0))
        // camera applies a channel gain in linear space
        fun distort(c: Rgb) = Rgb(ColorScience.linearToSrgb(0.8 * ColorScience.srgbToLinear(c.r)), ColorScience.linearToSrgb(0.9 * ColorScience.srgbToLinear(c.g)), ColorScience.linearToSrgb(1.0 * ColorScience.srgbToLinear(c.b)))
        val measured = refs.map { distort(it) }
        val cal = (ColorCalibration.fit(measured, refs) as LabResult.Ok).value
        assertTrue("residual ${cal.residualDeltaE}", cal.residualDeltaE < 0.5)
        val test = Rgb(150.0, 110.0, 50.0)
        assertTrue(ColorScience.deltaE2000(ColorScience.toLab(cal.correct(distort(test))), ColorScience.toLab(test)) < 1.0)
        assertFalse(ColorCalibration.fit(measured.take(4), refs.take(4)).isOk)
    }

    @Test fun pfundRequiresCurveAndCalibration() {
        assertFalse(PfundEstimator.estimate(50.0, null, true).isOk)
        val curve = (PfundEstimator.buildCurve(doubleArrayOf(90.0, 80.0, 70.0, 60.0, 50.0), doubleArrayOf(10.0, 30.0, 50.0, 70.0, 90.0)) as LabResult.Ok).value
        assertFalse(PfundEstimator.estimate(65.0, curve, false).isOk)
        val e = (PfundEstimator.estimate(65.0, curve, true) as LabResult.Ok).value
        assertEquals(60.0, e.mm, 1e-6)
        assertEquals(UsdaColorClass.LIGHT_AMBER, e.usdaClass)
        assertEquals(UsdaColorClass.WATER_WHITE, UsdaColorClass.of(5.0))
        assertEquals(UsdaColorClass.DARK_AMBER, UsdaColorClass.of(140.0))
    }

    @Test fun statistics() {
        val s = Statistics.summarize(doubleArrayOf(2.0, 4.0, 4.0, 4.0, 5.0, 5.0, 7.0, 9.0))
        assertEquals(5.0, s.mean, 1e-12)
        assertEquals(2.13809, s.sd, 1e-4)
        assertEquals(2.365 * 2.13809 / Math.sqrt(8.0), s.ci95, 1e-3)
        assertEquals(12.706, Statistics.tCritical95(1), 1e-9)
        assertEquals(1.0, Statistics.pearson(doubleArrayOf(1.0, 2.0, 3.0), doubleArrayOf(2.0, 4.0, 6.0)), 1e-12)
        val out = Statistics.madOutliers(doubleArrayOf(10.0, 10.1, 9.9, 10.0, 10.2, 25.0))
        assertTrue(out[5]); assertFalse(out[0])
    }

    @Test fun linearAndPolynomialFits() {
        val f = LinearFit.fit(doubleArrayOf(0.0, 1.0, 2.0, 3.0), doubleArrayOf(1.0, 3.0, 5.0, 7.0))
        assertEquals(1.0, f.intercept, 1e-12); assertEquals(2.0, f.slope, 1e-12); assertEquals(1.0, f.r2, 1e-12)
        assertEquals(1.5, f.inverse(4.0), 1e-12)
        val x = doubleArrayOf(0.0, 1.0, 2.0, 3.0, 4.0)
        val p = PolynomialFit.fit(x, DoubleArray(5) { 1 + 2 * x[it] + 0.5 * x[it] * x[it] }, 2)
        assertEquals(0.5, p.coefficients[2], 1e-9)
        assertEquals(2 + 2 * 0.5 * 3, p.derivative(3.0), 1e-9)
        assertTrue(p.rmse < 1e-9)
    }
}
