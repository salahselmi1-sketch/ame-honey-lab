package ps.ame.honeylab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.guidance.CaptureGuidance
import ps.ame.honeylab.core.guidance.FrameObservation
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.image.Components
import ps.ame.honeylab.core.image.CrystallizationAnalyzer
import ps.ame.honeylab.core.image.FermentationAnalyzer
import ps.ame.honeylab.core.image.GrayImage
import ps.ame.honeylab.core.image.ImpurityDetector
import ps.ame.honeylab.core.image.ImpurityKind
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.image.Threshold
import ps.ame.honeylab.core.image.TransparencyAnalyzer
import ps.ame.honeylab.core.microscopy.ImageScale
import ps.ame.honeylab.core.microscopy.MicroscopyAnalyzer
import ps.ame.honeylab.core.moisture.RefractometerScaleReader
import ps.ame.honeylab.core.motion.BlobTracker
import ps.ame.honeylab.core.motion.Inclination
import ps.ame.honeylab.core.motion.Kinematic
import ps.ame.honeylab.core.motion.Polarity
import ps.ame.honeylab.core.spectral.SpectralMath
import ps.ame.honeylab.core.spectral.Spectrum
import ps.ame.honeylab.core.spectral.SpectrumExtractor
import ps.ame.honeylab.core.spectral.WavelengthCalibration
import kotlin.random.Random

private fun argb(r: Int, g: Int, b: Int) = (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

private fun honey(w: Int, h: Int, noise: Int = 2, seed: Int = 3): ArgbImage {
    val rnd = Random(seed)
    return ArgbImage(w, h, IntArray(w * h) { val n = rnd.nextInt(-noise, noise + 1); argb(200 + n, 140 + n, 40 + n) })
}

private fun ArgbImage.disc(cx: Int, cy: Int, r: Int, color: Int): ArgbImage {
    val p = pixels.copyOf()
    for (y in cy - r..cy + r) for (x in cx - r..cx + r) if (x in 0 until width && y in 0 until height && (x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) p[y * width + x] = color
    return ArgbImage(width, height, p)
}

class ImageAnalysisTest {

    @Test fun connectedComponents() {
        val w = 20; val h = 10
        val m = BooleanArray(w * h)
        for (y in 1..3) for (x in 1..3) m[y * w + x] = true            // 9 px
        for (y in 5..8) for (x in 10..14) m[y * w + x] = true          // 20 px
        m[0 * w + 19] = true                                            // 1 px
        val b = Components.label(m, w, h, minArea = 2)
        assertEquals(2, b.size)
        assertEquals(20, b[0].area); assertEquals(9, b[1].area)
        assertEquals(12.0, b[0].cx, 1e-9); assertEquals(6.5, b[0].cy, 1e-9)
    }

    @Test fun connectedComponentsUShape() {
        // U shape requires label merging
        val w = 7; val h = 5
        val m = BooleanArray(w * h)
        for (y in 0 until h) { m[y * w + 0] = true; m[y * w + 6] = true }
        for (x in 0 until w) m[4 * w + x] = true
        val b = Components.label(m, w, h)
        assertEquals(1, b.size); assertEquals(5 + 5 + 5, b[0].area)
    }

    @Test fun otsuBimodal() {
        val hist = IntArray(256); hist[50] = 1000; hist[200] = 1000
        val t = Threshold.otsu(hist)
        assertTrue(t in 50 until 200)
    }

    @Test fun impuritiesFoundAndLocated() {
        var img = honey(200, 200)
        img = img.disc(50, 50, 3, argb(40, 30, 10)).disc(120, 90, 4, argb(40, 30, 10)).disc(100, 190, 3, argb(40, 30, 10))
        val r = (ImpurityDetector.detect(img, mmPerPixel = 0.1) as LabResult.Ok).value
        val dark = r.objects.filter { it.dark }
        assertEquals(3, dark.size)
        assertEquals(1, r.count(ImpurityKind.SEDIMENT))
        assertTrue(dark.all { it.sizeMm != null })
        // clean honey → no objects
        assertEquals(0, (ImpurityDetector.detect(honey(200, 200)) as LabResult.Ok).value.objects.size)
    }

    @Test fun crystallizationUniformIsZero() {
        val r = (CrystallizationAnalyzer.analyze(honey(200, 200)) as LabResult.Ok).value
        assertEquals(0.0, r.crystallizedAreaPercent, 1e-9)
    }

    @Test fun crystallizationHalfTextured() {
        val rnd = Random(7)
        val w = 200; val h = 200
        val img = ArgbImage(w, h, IntArray(w * h) { i ->
            val y = i / w
            if (y >= h / 2) { val n = rnd.nextInt(-60, 61); argb(220 + n / 3, 200 + n, 150 + n) } else argb(200, 140, 40)
        })
        val r = (CrystallizationAnalyzer.analyze(img) as LabResult.Ok).value
        assertTrue("got ${r.crystallizedAreaPercent}", r.crystallizedAreaPercent in 40.0..60.0)
        assertTrue(r.uniformity < 50)
        assertFalse(CrystallizationAnalyzer.rate(doubleArrayOf(0.0, 1.0), doubleArrayOf(1.0, 2.0)).isOk)
    }

    @Test fun fermentationBubbles() {
        var img = honey(300, 300)
        val rnd = Random(5)
        repeat(12) { img = img.disc(30 + rnd.nextInt(240), 60 + rnd.nextInt(200), 4, argb(250, 240, 220)) }
        val r = (FermentationAnalyzer.analyze(img) as LabResult.Ok).value
        assertTrue("bubbles ${r.bubbleCount}", r.bubbleCount in 9..12)
        assertTrue(r.alerts.any { it.code == "bubbles_not_proof_of_fermentation" })
    }

    @Test fun layersDetected() {
        val w = 100; val h = 300
        val img = ArgbImage(w, h, IntArray(w * h) { i -> if (i / w < 150) argb(220, 170, 60) else argb(120, 70, 20) })
        val r = (FermentationAnalyzer.analyze(img) as LabResult.Ok).value
        assertEquals(1, r.layerBoundaries.size)
        assertEquals(150.0, r.layerBoundaries[0].toDouble(), 6.0)
    }

    @Test fun transparency() {
        val blank = ArgbImage(50, 50, IntArray(2500) { argb(200, 200, 200) })
        val sample = ArgbImage(50, 50, IntArray(2500) { argb(100, 100, 100) })
        val dark = ArgbImage(50, 50, IntArray(2500) { argb(0, 0, 0) })
        val r = (TransparencyAnalyzer.analyze(sample, blank, dark) as LabResult.Ok).value
        assertEquals(0.5, r.tGray, 1e-9)
        assertEquals(0.30103, r.aG, 1e-4)
        assertFalse(TransparencyAnalyzer.analyze(sample, ArgbImage(50, 50, IntArray(2500) { -1 }), null).isOk)
    }

    @Test fun trackerMeasuresVelocity() {
        val frames = ArrayList<GrayImage>(); val t = DoubleArray(20)
        for (k in 0 until 20) {
            t[k] = k / 30.0
            val cy = 20 + 5 * k
            val g = FloatArray(80 * 140) { 180f }
            for (y in cy - 4..cy + 4) for (x in 36..44) if ((x - 40) * (x - 40) + (y - cy) * (y - cy) <= 16) g[y * 80 + x] = 30f
            frames += GrayImage(80, 140, g)
        }
        val pts = (BlobTracker.track(frames, t, polarity = Polarity.DARKER) as LabResult.Ok).value
        assertEquals(20, pts.size)
        val pos = BlobTracker.axisPositionsMm(pts, 0.1)
        val k = (Kinematic.fromPositions(pts.map { it.tS }.toDoubleArray(), pos) as LabResult.Ok).value
        assertEquals(15.0, k.velocityMmS, 0.05) // 5 px/frame × 30 fps × 0.1 mm/px
        assertEquals(1.0, k.terminalRatio, 0.02)
    }

    @Test fun inclination() {
        assertEquals(0.0, Inclination.fromGravity(0.0, 0.0, 9.81).tiltFromHorizontalDeg, 1e-9)
        assertEquals(30.0, Inclination.fromGravity(0.0, 9.81 * Math.sin(Math.toRadians(30.0)), 9.81 * Math.cos(Math.toRadians(30.0))).tiltFromHorizontalDeg, 1e-9)
        assertTrue(Inclination.isStable(doubleArrayOf(10.0, 10.1, 10.0, 9.9, 10.0)))
        assertFalse(Inclination.isStable(doubleArrayOf(10.0, 12.0, 8.0, 11.0, 9.0)))
    }

    @Test fun refractometerScaleReader() {
        val w = 60; val h = 200
        val g = GrayImage(w, h, FloatArray(w * h) { if (it / w < 120) 230f else 40f })
        assertFalse(RefractometerScaleReader.read(g, null).isOk)
        val cal = RefractometerScaleReader.ScaleCalibration(row1 = 20.0, value1 = 12.0, row2 = 180.0, value2 = 28.0) // 0.1 %/px
        val r = (RefractometerScaleReader.read(g, cal) as LabResult.Ok).value
        assertEquals(119.5, r.boundaryRow, 1.0)
        assertEquals(21.95, r.value, 0.15)
        assertFalse(RefractometerScaleReader.read(GrayImage(w, h, FloatArray(w * h) { 128f }), cal).isOk)
    }

    @Test fun spectralPipeline() {
        val cal = (WavelengthCalibration.fit(doubleArrayOf(100.0, 400.0, 700.0), doubleArrayOf(435.833, 546.074, 656.315), 1) as LabResult.Ok).value
        assertEquals(435.833, cal.nm(100.0), 1e-6)
        assertFalse(WavelengthCalibration.fit(doubleArrayOf(100.0), doubleArrayOf(435.8), 1).isOk)
        val grid = DoubleArray(51) { 400.0 + 6 * it }
        val ref = Spectrum(grid, DoubleArray(51) { 200.0 })
        val s = Spectrum(grid, DoubleArray(51) { 100.0 })
        val t = (SpectralMath.transmission(s, ref, null) as LabResult.Ok).value
        assertEquals(0.5, t.transmittance.values[10], 1e-9)
        assertEquals(1.0, SpectralMath.correlation(Spectrum(grid, DoubleArray(51) { it.toDouble() }), Spectrum(grid, DoubleArray(51) { 2.0 * it + 3 })), 1e-12)
        assertEquals(0.0, SpectralMath.spectralAngle(ref, s), 1e-7)
        assertFalse(SpectralMath.anomaly(s, listOf(ref, ref)).isOk)
        val lib = List(5) { k -> Spectrum(grid, DoubleArray(51) { 100.0 + k }) }
        val a = (SpectralMath.anomaly(Spectrum(grid, DoubleArray(51) { 150.0 }), lib) as LabResult.Ok).value
        assertEquals(1.0, a.outOfBandFraction, 1e-9)
        val peaks = SpectrumExtractor.findPeaks(DoubleArray(100) { if (it == 30 || it == 70) 100.0 else 1.0 })
        assertEquals(listOf(30, 70), peaks)
    }

    @Test fun microscopyScaleAndCounting() {
        var img = ArgbImage(300, 300, IntArray(90000) { argb(230, 230, 230) })
        for ((x, y) in listOf(50 to 50, 150 to 60, 80 to 200, 220 to 220)) img = img.disc(x, y, 10, argb(90, 80, 60))
        val noScale = (MicroscopyAnalyzer.analyze(img, null) as LabResult.Ok).value
        assertEquals(4, noScale.particles.size)
        assertTrue(noScale.pollenCandidates.isEmpty())
        val scale = (ImageScale.fromReference(1000.0, 500.0, 0) as LabResult.Ok).value // 2 µm/px
        val r = (MicroscopyAnalyzer.analyze(img, scale) as LabResult.Ok).value
        assertEquals(42.0, r.sizeSummaryUm!!.mean, 3.0) // diameter ≈ 21 px × 2 µm
        assertEquals(4, r.pollenCandidates.size)
    }

    @Test fun guidanceDetectsProblems() {
        val dark = GrayImage(100, 100, FloatArray(10000) { 10f })
        val codes = CaptureGuidance.evaluate(FrameObservation(dark, null, null, null, null, null, null)).map { it.code }
        assertTrue(codes.contains("too_dark")); assertTrue(codes.contains("out_of_focus")); assertTrue(codes.contains("sample_not_marked"))
        val rnd = Random(2)
        val good = GrayImage(100, 100, FloatArray(10000) { 100f + rnd.nextInt(-40, 41) })
        val ok = CaptureGuidance.evaluate(FrameObservation(good, null, 0.2, 0.01, 300.0, Roi(10, 10, 40, 40), Roi(60, 10, 30, 30)))
        assertTrue(ok.none { it.severity == ps.ame.honeylab.core.common.Issue.Severity.BLOCKING })
        val moving = CaptureGuidance.evaluate(FrameObservation(good, null, 0.2, 0.5, 300.0, Roi(10, 10, 40, 40), Roi(60, 10, 30, 30)))
        assertTrue(moving.any { it.code == "hold_still" })
    }
}
