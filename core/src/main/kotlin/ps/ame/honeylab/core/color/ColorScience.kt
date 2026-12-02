package ps.ame.honeylab.core.color

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.warning
import ps.ame.honeylab.core.stats.LinearAlgebra
import ps.ame.honeylab.core.stats.LinearFit
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class Rgb(val r: Double, val g: Double, val b: Double) { // 0..255
    companion object {
        fun fromArgb(argb: Int) = Rgb(((argb shr 16) and 0xFF).toDouble(), ((argb shr 8) and 0xFF).toDouble(), (argb and 0xFF).toDouble())
    }
}

data class Hsv(val h: Double, val s: Double, val v: Double) // h 0..360, s,v 0..1
data class Xyz(val x: Double, val y: Double, val z: Double) // Y of white = 100
data class Lab(val l: Double, val a: Double, val b: Double) {
    val chroma: Double get() = sqrt(a * a + b * b)
    val hueDeg: Double get() { val h = Math.toDegrees(atan2(b, a)); return if (h < 0) h + 360 else h }
}

/**
 * Colour conversions (sRGB, D65, CIE 1976 L*a*b*, CIEDE2000).
 * NOTE: L*a*b* computed from an uncalibrated phone photo is only a device-dependent approximation.
 * Use [ColorCalibration] with a reference chart to obtain meaningful L*a*b* values.
 */
object ColorScience {
    private const val XN = 95.047
    private const val YN = 100.0
    private const val ZN = 108.883

    fun toHsv(c: Rgb): Hsv {
        val r = c.r / 255.0; val g = c.g / 255.0; val b = c.b / 255.0
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b)); val d = mx - mn
        val h = when {
            d == 0.0 -> 0.0
            mx == r -> 60.0 * (((g - b) / d).mod(6.0))
            mx == g -> 60.0 * (((b - r) / d) + 2.0)
            else -> 60.0 * (((r - g) / d) + 4.0)
        }
        val s = if (mx == 0.0) 0.0 else d / mx
        return Hsv(h, s, mx)
    }

    fun srgbToLinear(c: Double): Double {
        val v = c / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    fun linearToSrgb(v: Double): Double {
        val c = if (v <= 0.0031308) 12.92 * v else 1.055 * v.pow(1.0 / 2.4) - 0.055
        return (c * 255.0).coerceIn(0.0, 255.0)
    }

    fun toXyz(c: Rgb): Xyz {
        val r = srgbToLinear(c.r); val g = srgbToLinear(c.g); val b = srgbToLinear(c.b)
        return Xyz(
            (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) * 100,
            (0.2126729 * r + 0.7151522 * g + 0.0721750 * b) * 100,
            (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) * 100,
        )
    }

    private fun f(t: Double): Double {
        val d = 6.0 / 29.0
        return if (t > d * d * d) cbrt(t) else t / (3 * d * d) + 4.0 / 29.0
    }

    fun xyzToLab(x: Xyz): Lab {
        val fx = f(x.x / XN); val fy = f(x.y / YN); val fz = f(x.z / ZN)
        return Lab(116 * fy - 16, 500 * (fx - fy), 200 * (fy - fz))
    }

    fun toLab(c: Rgb): Lab = xyzToLab(toXyz(c))

    fun deltaE76(a: Lab, b: Lab): Double {
        val dl = a.l - b.l; val da = a.a - b.a; val db = a.b - b.b
        return sqrt(dl * dl + da * da + db * db)
    }

    /** CIEDE2000 colour difference (Sharma, Wu, Dalal 2005 implementation notes). */
    fun deltaE2000(lab1: Lab, lab2: Lab): Double {
        val l1 = lab1.l; val a1 = lab1.a; val b1 = lab1.b
        val l2 = lab2.l; val a2 = lab2.a; val b2 = lab2.b
        val c1 = sqrt(a1 * a1 + b1 * b1); val c2 = sqrt(a2 * a2 + b2 * b2)
        val cBar = (c1 + c2) / 2.0
        val cBar7 = cBar.pow(7)
        val g = 0.5 * (1 - sqrt(cBar7 / (cBar7 + 25.0.pow(7))))
        val a1p = (1 + g) * a1; val a2p = (1 + g) * a2
        val c1p = sqrt(a1p * a1p + b1 * b1); val c2p = sqrt(a2p * a2p + b2 * b2)
        fun hp(b: Double, ap: Double): Double {
            if (b == 0.0 && ap == 0.0) return 0.0
            val h = Math.toDegrees(atan2(b, ap)); return if (h < 0) h + 360 else h
        }
        val h1p = hp(b1, a1p); val h2p = hp(b2, a2p)
        val dLp = l2 - l1
        val dCp = c2p - c1p
        val dhp = when {
            c1p * c2p == 0.0 -> 0.0
            abs(h2p - h1p) <= 180 -> h2p - h1p
            h2p - h1p > 180 -> h2p - h1p - 360
            else -> h2p - h1p + 360
        }
        val dHp = 2 * sqrt(c1p * c2p) * sin(Math.toRadians(dhp / 2))
        val lBarP = (l1 + l2) / 2
        val cBarP = (c1p + c2p) / 2
        val hBarP = when {
            c1p * c2p == 0.0 -> h1p + h2p
            abs(h1p - h2p) <= 180 -> (h1p + h2p) / 2
            h1p + h2p < 360 -> (h1p + h2p + 360) / 2
            else -> (h1p + h2p - 360) / 2
        }
        val t = 1 - 0.17 * cos(Math.toRadians(hBarP - 30)) + 0.24 * cos(Math.toRadians(2 * hBarP)) +
            0.32 * cos(Math.toRadians(3 * hBarP + 6)) - 0.20 * cos(Math.toRadians(4 * hBarP - 63))
        val dTheta = 30 * exp(-((hBarP - 275) / 25).pow(2))
        val cBarP7 = cBarP.pow(7)
        val rc = 2 * sqrt(cBarP7 / (cBarP7 + 25.0.pow(7)))
        val sl = 1 + (0.015 * (lBarP - 50).pow(2)) / sqrt(20 + (lBarP - 50).pow(2))
        val sc = 1 + 0.045 * cBarP
        val sh = 1 + 0.015 * cBarP * t
        val rt = -sin(Math.toRadians(2 * dTheta)) * rc
        val x = dLp / sl; val y = dCp / sc; val z = dHp / sh
        return sqrt(x * x + y * y + z * z + rt * y * z)
    }

}

/** Colour statistics of a region of interest. */
data class ColorStats(
    val meanRgb: Rgb,
    val meanHsv: Hsv,
    val meanLab: Lab,
    /** Std-dev of L* across pixels: lower = more uniform. */
    val sdL: Double,
    /** Homogeneity 0..100 (100 = perfectly uniform), derived from mean ΔE76 of pixels to the mean colour. */
    val homogeneity: Double,
    /** Mean ΔE76 of pixels from the ROI mean. */
    val meanDeltaE: Double,
    val calibrated: Boolean,
    val pixelCount: Int,
)

object ColorAnalyzer {
    /**
     * Analyse ARGB pixels. If [calibration] is given, corrected colours are used and the result is flagged calibrated.
     * Saturated (clipped) pixels are excluded because their colour is unknown.
     */
    fun analyze(pixels: IntArray, calibration: ColorCalibration? = null): LabResult<ColorStats> {
        val labs = ArrayList<Lab>(pixels.size)
        var sr = 0.0; var sg = 0.0; var sb = 0.0
        var clipped = 0
        for (p in pixels) {
            var c = Rgb.fromArgb(p)
            if (c.r >= 254 || c.g >= 254 || c.b >= 254 || (c.r <= 1 && c.g <= 1 && c.b <= 1)) { clipped++; continue }
            if (calibration != null) c = calibration.correct(c)
            sr += c.r; sg += c.g; sb += c.b
            labs.add(ColorScience.toLab(c))
        }
        if (labs.size < 50) return LabResult.Refused(blocking("roi_too_small_or_clipped"))
        val n = labs.size.toDouble()
        val mean = Rgb(sr / n, sg / n, sb / n)
        val meanLab = ColorScience.toLab(mean)
        var sl = 0.0; var sde = 0.0
        val ml = labs.sumOf { it.l } / n
        for (l in labs) { sl += (l.l - ml) * (l.l - ml); sde += ColorScience.deltaE76(l, meanLab) }
        val sdL = sqrt(sl / (n - 1))
        val meanDe = sde / n
        // ΔE ≈ 2.3 is a common "just noticeable difference"; map 0 → 100, ≥ 23 → 0
        val homog = (100.0 * (1.0 - meanDe / 23.0)).coerceIn(0.0, 100.0)
        val warnings = mutableListOf<Issue>()
        if (clipped > pixels.size * 0.05) warnings += warning("clipped_pixels", (100 * clipped / pixels.size))
        if (calibration == null) warnings += warning("color_uncalibrated")
        return LabResult.Ok(
            ColorStats(mean, ColorScience.toHsv(mean), meanLab, sdL, homog, meanDe, calibration != null, labs.size),
            warnings
        )
    }
}

/**
 * Affine colour-correction matrix (3×4) fitted from photographed reference patches with known sRGB values
 * (e.g. a printed/commercial colour checker whose published sRGB values are entered by the user).
 */
class ColorCalibration(private val m: Array<DoubleArray>, val residualDeltaE: Double, val patchCount: Int) {
    fun correct(c: Rgb): Rgb {
        val r = srgbLin(c.r); val g = srgbLin(c.g); val b = srgbLin(c.b)
        fun row(i: Int) = m[i][0] * r + m[i][1] * g + m[i][2] * b + m[i][3]
        return Rgb(ColorScience.linearToSrgb(row(0)), ColorScience.linearToSrgb(row(1)), ColorScience.linearToSrgb(row(2)))
    }

    fun matrix(): Array<DoubleArray> = Array(3) { m[it].copyOf() }

    companion object {
        private fun srgbLin(v: Double) = ColorScience.srgbToLinear(v)

        /** Requires at least 6 patches for a 12-parameter fit with redundancy. */
        fun fit(measured: List<Rgb>, reference: List<Rgb>): LabResult<ColorCalibration> {
            if (measured.size != reference.size) return LabResult.Refused(blocking("calibration_size_mismatch"))
            if (measured.size < 6) return LabResult.Refused(blocking("calibration_need_patches", 6))
            val x = Array(measured.size) { i ->
                val c = measured[i]; doubleArrayOf(srgbLin(c.r), srgbLin(c.g), srgbLin(c.b), 1.0)
            }
            val mat = Array(3) { ch ->
                val y = DoubleArray(reference.size) { i ->
                    val c = reference[i]; srgbLin(if (ch == 0) c.r else if (ch == 1) c.g else c.b)
                }
                LinearAlgebra.leastSquares(x, y)
            }
            val cal = ColorCalibration(mat, 0.0, measured.size)
            var de = 0.0
            for (i in measured.indices) de += ColorScience.deltaE2000(ColorScience.toLab(cal.correct(measured[i])), ColorScience.toLab(reference[i]))
            val res = ColorCalibration(mat, de / measured.size, measured.size)
            val warns = if (res.residualDeltaE > 5.0) listOf(warning("calibration_high_residual", "%.1f".format(res.residualDeltaE))) else emptyList()
            return LabResult.Ok(res, warns)
        }

        fun fromMatrix(m: Array<DoubleArray>, residual: Double, n: Int) = ColorCalibration(m, residual, n)
    }
}

/** USDA honey colour classes by Pfund scale (mm). */
enum class UsdaColorClass(val maxPfundMm: Double) {
    WATER_WHITE(8.0), EXTRA_WHITE(17.0), WHITE(34.0), EXTRA_LIGHT_AMBER(50.0),
    LIGHT_AMBER(85.0), AMBER(114.0), DARK_AMBER(Double.MAX_VALUE);

    companion object {
        fun of(pfundMm: Double): UsdaColorClass = entries.first { pfundMm <= it.maxPfundMm }
    }
}

data class PfundEstimate(val mm: Double, val halfWidth95: Double, val usdaClass: UsdaColorClass, val calibrationPoints: Int, val r2: Double)

/**
 * Pfund estimation from a calibrated colour feature (default: L*) via a user-built calibration curve made with
 * honeys whose Pfund value was measured with a real Pfund grader / photometer.
 */
object PfundEstimator {
    const val MIN_POINTS = 5

    fun buildCurve(featureValues: DoubleArray, pfundMm: DoubleArray): LabResult<LinearFit> {
        if (featureValues.size < MIN_POINTS) return LabResult.Refused(blocking("pfund_need_points", MIN_POINTS))
        val fit = LinearFit.fit(featureValues, pfundMm)
        val w = if (fit.r2 < 0.9) listOf(warning("pfund_low_r2", "%.2f".format(fit.r2))) else emptyList()
        return LabResult.Ok(fit, w)
    }

    fun estimate(feature: Double, curve: LinearFit?, colorCalibrated: Boolean): LabResult<PfundEstimate> {
        if (curve == null) return LabResult.Refused(blocking("pfund_no_curve"))
        if (!colorCalibrated) return LabResult.Refused(blocking("color_calibration_required"))
        val mm = curve.predict(feature).coerceAtLeast(0.0)
        val hw = curve.predictionHalfWidth(feature)
        return LabResult.Ok(PfundEstimate(mm, hw, UsdaColorClass.of(mm), curve.n, curve.r2))
    }
}
