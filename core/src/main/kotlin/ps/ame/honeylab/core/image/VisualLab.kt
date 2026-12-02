package ps.ame.honeylab.core.image

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.info
import ps.ame.honeylab.core.common.warning
import ps.ame.honeylab.core.stats.LinearFit
import ps.ame.honeylab.core.stats.Statistics
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

// ---------------------------------------------------------------- Transparency

data class TransparencyResult(
    /** Relative transmittance per channel (0..1+) vs. the blank. */
    val tR: Double, val tG: Double, val tB: Double,
    val tGray: Double,
    /** Relative absorbance A = −log10(T), per channel. Not a spectrophotometric absorbance. */
    val aR: Double, val aG: Double, val aB: Double,
    /** Relative optical turbidity index: fine-scale heterogeneity of transmitted light (dimensionless, ≥ 0). */
    val turbidityIndex: Double,
    val darkFrameUsed: Boolean,
)

object TransparencyAnalyzer {
    private fun meanChannels(img: ArgbImage): DoubleArray {
        var r = 0.0; var g = 0.0; var b = 0.0
        for (p in img.pixels) { r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF }
        val n = img.pixels.size.toDouble()
        return doubleArrayOf(r / n, g / n, b / n)
    }

    /**
     * [sample]: backlit sample ROI. [blank]: same container/geometry filled with water or empty, same exposure.
     * [dark]: optional frame with light source off. Exposure/ISO/white-balance must be locked by the camera layer.
     */
    fun analyze(sample: ArgbImage, blank: ArgbImage, dark: ArgbImage?): LabResult<TransparencyResult> {
        val s = meanChannels(sample); val b = meanChannels(blank)
        val d = dark?.let { meanChannels(it) } ?: doubleArrayOf(0.0, 0.0, 0.0)
        val issues = mutableListOf<Issue>()
        if (dark == null) issues += warning("dark_frame_missing")
        for (c in 0..2) {
            if (b[c] >= 250.0) return LabResult.Refused(blocking("blank_saturated"))
            if (b[c] - d[c] < 20.0) return LabResult.Refused(blocking("blank_too_dark"))
        }
        val t = DoubleArray(3) { ((s[it] - d[it]) / (b[it] - d[it])).coerceAtLeast(1e-4) }
        if (t.any { it > 1.05 }) issues += warning("transmittance_above_blank")
        val gray = 0.299 * t[0] + 0.587 * t[1] + 0.114 * t[2]
        val g = sample.toGray()
        val tex = g.localStd(2).mean()
        val turb = if (g.mean() > 1.0) tex / g.mean() else Double.NaN
        return LabResult.Ok(
            TransparencyResult(t[0], t[1], t[2], gray, -log10(t[0]), -log10(t[1]), -log10(t[2]), turb, dark != null),
            issues
        )
    }
}

// ---------------------------------------------------------------- Impurities

enum class ImpurityKind {
    /** Small dark particle in suspension. */
    SUSPENDED_PARTICLE,
    /** Large visible object (by area threshold). */
    LARGE_VISIBLE_OBJECT,
    /** Particle in the bottom zone of the container. */
    SEDIMENT,
    /** Light-coloured, opaque fragment near the surface. Appearance resembles wax; NOT a chemical identification. */
    LIGHT_FLOATING_FRAGMENT,
}

data class DetectedObject(val kind: ImpurityKind, val blob: Blob, val dark: Boolean, val sizeMm: Double?)

data class ImpurityResult(
    val objects: List<DetectedObject>,
    val areaFractionPercent: Double,
    /** Counts in top / middle / bottom thirds of the ROI. */
    val verticalDistribution: IntArray,
    val mask: BooleanArray,
    val width: Int,
    val height: Int,
) {
    fun count(kind: ImpurityKind) = objects.count { it.kind == kind }
}

object ImpurityDetector {
    /**
     * Detects local contrast anomalies against a smoothly varying honey background.
     * @param mmPerPixel optional scale from the calibration centre.
     */
    fun detect(img: ArgbImage, mmPerPixel: Double? = null, sensitivity: Double = 4.0, largeObjectAreaPx: Int = 400): LabResult<ImpurityResult> {
        if (img.width < 32 || img.height < 32) return LabResult.Refused(blocking("roi_too_small_or_clipped"))
        val g = img.toGray()
        val bg = g.boxBlur(max(4, minOf(img.width, img.height) / 20))
        val diff = FloatArray(g.data.size) { g.data[it] - bg.data[it] }
        val absd = DoubleArray(diff.size) { abs(diff[it].toDouble()) }
        val mad = Statistics.median(absd).coerceAtLeast(1.0)
        val thr = sensitivity * 1.4826 * mad
        val darkMask = BooleanArray(diff.size) { diff[it] < -thr && diff[it] < -8f }
        val brightMask = BooleanArray(diff.size) { diff[it] > thr && diff[it] > 8f }
        val minArea = 6
        val darkBlobs = Components.label(darkMask, g.width, g.height, minArea)
        val brightBlobs = Components.label(brightMask, g.width, g.height, minArea)
        val objs = ArrayList<DetectedObject>()
        val h = g.height
        fun sizeMm(b: Blob) = mmPerPixel?.let { b.equivalentDiameter * it }
        for (b in darkBlobs) {
            val kind = when {
                b.area >= largeObjectAreaPx -> ImpurityKind.LARGE_VISIBLE_OBJECT
                b.cy > h * 0.85 -> ImpurityKind.SEDIMENT
                else -> ImpurityKind.SUSPENDED_PARTICLE
            }
            objs += DetectedObject(kind, b, true, sizeMm(b))
        }
        for (b in brightBlobs) {
            // bright, non-circular fragments in the upper part; round bright blobs are treated as bubbles elsewhere
            if (b.circularity < 0.6 && b.cy < h * 0.4) objs += DetectedObject(ImpurityKind.LIGHT_FLOATING_FRAGMENT, b, false, sizeMm(b))
            else if (b.area >= largeObjectAreaPx) objs += DetectedObject(ImpurityKind.LARGE_VISIBLE_OBJECT, b, false, sizeMm(b))
        }
        val mask = BooleanArray(diff.size) { darkMask[it] }
        val area = objs.sumOf { it.blob.area }
        val dist = IntArray(3)
        for (o in objs) dist[(3 * o.blob.cy / h).toInt().coerceIn(0, 2)]++
        val warns = mutableListOf(info("impurity_visual_only"))
        if (mmPerPixel == null) warns += info("no_scale_sizes_in_pixels")
        return LabResult.Ok(ImpurityResult(objs, 100.0 * area / diff.size, dist, mask, g.width, g.height), warns)
    }
}

// ---------------------------------------------------------------- Crystallization

data class CrystallizationResult(
    val crystallizedAreaPercent: Double,
    /** 0..100: 100 = crystallization evenly spread over the sample. */
    val uniformity: Double,
    /** Per-grid-cell crystallized fraction (rows × cols). */
    val grid: Array<DoubleArray>,
    val crystalCount: Int,
    /** Median crystal equivalent diameter in mm if a scale is available. */
    val medianCrystalMm: Double?,
    val method: String,
)

object CrystallizationAnalyzer {
    /**
     * Texture-based segmentation: crystals scatter light, raising local variance and brightness.
     * If [liquidRef] / [crystalRef] ROIs (user-marked) are given, a reference-based threshold is used; otherwise Otsu,
     * refused when the texture histogram is not separable enough (avoids inventing crystals in clear honey).
     */
    fun analyze(img: ArgbImage, mmPerPixel: Double? = null, liquidRef: Roi? = null, crystalRef: Roi? = null, gridN: Int = 4): LabResult<CrystallizationResult> {
        val g0 = img.toGray().downscale(640)
        val tex = g0.localStd(3)
        val warns = mutableListOf<Issue>(info("crystallization_not_adulteration"))
        val sc = g0.width.toDouble() / img.width
        val thr: Double
        val method: String
        if (liquidRef != null && crystalRef != null) {
            fun meanIn(r: Roi): Double {
                val c = Roi((r.x * sc).toInt(), (r.y * sc).toInt(), (r.w * sc).toInt().coerceAtLeast(1), (r.h * sc).toInt().coerceAtLeast(1)).clampTo(tex.width, tex.height)
                var s = 0.0
                for (y in c.y until c.y + c.h) for (x in c.x until c.x + c.w) s += tex[x, y]
                return s / c.area
            }
            val l = meanIn(liquidRef); val c = meanIn(crystalRef)
            if (c - l < 1.0) return LabResult.Refused(blocking("crystal_refs_not_distinct"))
            thr = (l + c) / 2; method = "reference"
        } else {
            val maxV = (tex.data.maxOrNull() ?: 0f).coerceAtLeast(1f)
            val hist = IntArray(256)
            for (v in tex.data) hist[(255f * v / maxV).toInt().coerceIn(0, 255)]++
            val t = Threshold.otsu(hist)
            // separability η = σ²_between / σ²_total
            val total = hist.sum().toDouble()
            var mT = 0.0; for (i in 0..255) mT += i * hist[i] / total
            var vT = 0.0; for (i in 0..255) vT += (i - mT) * (i - mT) * hist[i] / total
            var w0 = 0.0; var m0 = 0.0
            for (i in 0..t) { w0 += hist[i] / total; m0 += i * hist[i] / total }
            val w1 = 1 - w0
            val eta = if (vT == 0.0 || w0 == 0.0 || w1 == 0.0) 0.0 else {
                val mu0 = m0 / w0; val mu1 = (mT - m0) / w1
                w0 * w1 * (mu0 - mu1) * (mu0 - mu1) / vT
            }
            val mx = tex.data.maxOrNull()?.toDouble() ?: 0.0
            if (mx < 4.0 || eta < 0.6) {
                warns += info("no_distinct_crystal_texture")
                return LabResult.Ok(CrystallizationResult(0.0, 100.0, Array(gridN) { DoubleArray(gridN) }, 0, null, "otsu_uniform"), warns)
            }
            thr = t * maxV / 255.0; method = "otsu"
            warns += warning("crystal_auto_threshold")
        }
        val mask = BooleanArray(tex.data.size) { tex.data[it] > thr }
        val frac = 100.0 * mask.count { it } / mask.size
        val grid = Array(gridN) { DoubleArray(gridN) }
        val cellW = tex.width / gridN; val cellH = tex.height / gridN
        if (cellW > 0 && cellH > 0) for (gy in 0 until gridN) for (gx in 0 until gridN) {
            var c = 0
            for (y in gy * cellH until (gy + 1) * cellH) for (x in gx * cellW until (gx + 1) * cellW) if (mask[y * tex.width + x]) c++
            grid[gy][gx] = 100.0 * c / (cellW * cellH)
        }
        val cells = grid.flatMap { it.toList() }.toDoubleArray()
        val m = cells.average()
        val cv = if (m > 0) Statistics.sd(cells) / m else 0.0
        val uniformity = (100.0 * (1.0 - cv)).coerceIn(0.0, 100.0)
        val blobs = Components.label(mask, tex.width, tex.height, 3)
        val med = if (mmPerPixel != null && blobs.isNotEmpty()) Statistics.median(blobs.map { it.equivalentDiameter / sc * mmPerPixel }.toDoubleArray()) else null
        if (mmPerPixel == null) warns += info("no_scale_sizes_in_pixels")
        return LabResult.Ok(CrystallizationResult(frac, uniformity, grid, blobs.size, med, method), warns)
    }

    /** Crystallization rate (% area per day) from a time series. Needs ≥ 3 observations. */
    fun rate(daysSinceStart: DoubleArray, areaPercent: DoubleArray): LabResult<LinearFit> {
        if (daysSinceStart.size < 3) return LabResult.Refused(blocking("need_time_series", 3))
        return LabResult.Ok(LinearFit.fit(daysSinceStart, areaPercent))
    }
}

// ---------------------------------------------------------------- Fermentation indicators

data class FermentationIndicators(
    val bubbleCount: Int,
    val meanBubbleDiameterPx: Double,
    val meanBubbleDiameterMm: Double?,
    val foamAreaPercentTopZone: Double,
    val layerBoundaries: List<Int>,
    val alerts: List<Issue>,
)

object FermentationAnalyzer {
    fun analyze(img: ArgbImage, mmPerPixel: Double? = null): LabResult<FermentationIndicators> {
        val g = img.toGray().downscale(800)
        val sc = g.width.toDouble() / img.width
        val bg = g.boxBlur(max(4, minOf(g.width, g.height) / 25))
        val diff = FloatArray(g.data.size) { g.data[it] - bg.data[it] }
        val absd = DoubleArray(diff.size) { abs(diff[it].toDouble()) }
        val thr = max(10.0, 4.0 * 1.4826 * Statistics.median(absd))
        val bright = BooleanArray(diff.size) { diff[it] > thr }
        val blobs = Components.label(bright, g.width, g.height, 4)
        val bubbles = blobs.filter { it.circularity >= 0.55 && it.aspectRatio <= 2.0 }
        val meanD = if (bubbles.isEmpty()) 0.0 else bubbles.map { it.equivalentDiameter / sc }.average()
        // Foam: textured bright band in the top 15 %
        val topH = (g.height * 0.15).toInt().coerceAtLeast(1)
        val tex = g.localStd(2)
        var foam = 0
        for (y in 0 until topH) for (x in 0 until g.width) if (tex[x, y] > 12f && g[x, y] > bg[x, y]) foam++
        val foamPct = 100.0 * foam / (topH * g.width)
        // Layers: significant steps in the smoothed row-mean profile
        val rows = g.rowMeans()
        val k = max(2, g.height / 50)
        val sm = DoubleArray(rows.size) { i -> var s = 0.0; var n = 0; for (j in i - k..i + k) if (j in rows.indices) { s += rows[j]; n++ }; s / n }
        val grad = DoubleArray(sm.size) { i -> if (i in k until sm.size - k) sm[i + k] - sm[i - k] else 0.0 }
        // Robust noise level of the gradient profile (MAD), so a single real step does not inflate the threshold
        val valid = DoubleArray((sm.size - 2 * k).coerceAtLeast(1)) { abs(grad[(it + k).coerceAtMost(grad.size - 1)]) }
        val gthr = max(15.0, 6.0 * 1.4826 * Statistics.median(valid))
        val bounds = ArrayList<Int>()
        var i = 0
        while (i < grad.size) {
            if (abs(grad[i]) > gthr) {
                var best = i
                while (i < grad.size && abs(grad[i]) > gthr) { if (abs(grad[i]) > abs(grad[best])) best = i; i++ }
                bounds += (best / sc).toInt()
            } else i++
        }
        val alerts = mutableListOf<Issue>(info("bubbles_not_proof_of_fermentation"))
        if (foamPct > 20.0) alerts += warning("foam_layer_detected", "%.0f".format(foamPct))
        if (bubbles.size > 50) alerts += warning("many_bubbles", bubbles.size)
        if (bounds.isNotEmpty()) alerts += warning("layers_detected", bounds.size + 1)
        if (alerts.size > 1) alerts += warning("suggest_further_fermentation_tests")
        return LabResult.Ok(
            FermentationIndicators(bubbles.size, meanD, mmPerPixel?.let { meanD * it }, foamPct, bounds, alerts),
        )
    }

    /** Compare two observations of the same sample; positive deltas mean increase. */
    fun compare(earlier: FermentationIndicators, later: FermentationIndicators): List<Issue> {
        val out = mutableListOf<Issue>()
        if (later.bubbleCount > earlier.bubbleCount * 1.5 + 5) out += warning("bubbles_increasing", earlier.bubbleCount, later.bubbleCount)
        if (later.foamAreaPercentTopZone > earlier.foamAreaPercentTopZone + 10) out += warning("foam_increasing")
        if (later.layerBoundaries.size > earlier.layerBoundaries.size) out += warning("new_layers")
        return out
    }
}

/** Utility for "colour change during storage": ΔE2000 time series and linear drift. */
object StorageTrend {
    fun drift(days: DoubleArray, values: DoubleArray): LabResult<LinearFit> =
        if (days.size < 3) LabResult.Refused(blocking("need_time_series", 3)) else LabResult.Ok(LinearFit.fit(days, values))

}
