package ps.ame.honeylab.core.spectral

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.info
import ps.ame.honeylab.core.common.warning
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.stats.PolynomialFit
import ps.ame.honeylab.core.stats.Statistics
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.log10
import kotlin.math.sqrt

/** Intensity profile along the dispersion axis (pixel columns). */
class RawSpectrum(val intensity: DoubleArray)

/** Spectrum on a wavelength grid (nm). */
data class Spectrum(val wavelengthsNm: DoubleArray, val values: DoubleArray) {
    init { require(wavelengthsNm.size == values.size) }
}

/** Known emission lines commonly used for wavelength calibration of DIY spectrometers. */
object ReferenceLines {
    /** Mercury lines visible in compact fluorescent lamps (nm, NIST ASD). */
    val HG_CFL = mapOf("Hg 404.66" to 404.656, "Hg 435.83" to 435.833, "Hg 546.07" to 546.074, "Hg 576.96" to 576.960, "Hg 579.07" to 579.066)
    /** Europium-doped phosphor red line typical of CFLs (approximate, broad). */
    val EU_RED_CFL = mapOf("Eu ~611.6" to 611.6)
    /** Common laser pointers — nominal values; manufacturing tolerance ±5–10 nm. */
    val LASERS_NOMINAL = mapOf("Laser 405" to 405.0, "Laser 532" to 532.0, "Laser 650" to 650.0)
}

object SpectrumExtractor {
    const val MIN_NM = 400.0
    const val MAX_NM = 700.0

    /**
     * Averages rows [rowStart, rowEnd) of the spectral band image (dispersion horizontal) to an intensity profile.
     * Saturated pixels are counted and reported.
     */
    fun extract(img: ArgbImage, rowStart: Int, rowEnd: Int): LabResult<RawSpectrum> {
        if (rowStart < 0 || rowEnd > img.height || rowEnd - rowStart < 3) return LabResult.Refused(blocking("invalid_band"))
        val out = DoubleArray(img.width)
        var sat = 0
        for (x in 0 until img.width) {
            var s = 0.0
            for (y in rowStart until rowEnd) {
                val p = img.pixels[y * img.width + x]
                val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
                if (r >= 254 || g >= 254 || b >= 254) sat++
                s += r + g + b
            }
            out[x] = s / (rowEnd - rowStart)
        }
        val issues = if (sat > 0.01 * img.width * (rowEnd - rowStart)) listOf(warning("spectrum_saturated")) else emptyList()
        return LabResult.Ok(RawSpectrum(out), issues)
    }

    /** Indices of local maxima above [minProminence] × max (used to help the user pick calibration peaks). */
    fun findPeaks(profile: DoubleArray, minProminence: Double = 0.15, minDistance: Int = 5): List<Int> {
        val mx = profile.maxOrNull() ?: return emptyList()
        val peaks = ArrayList<Int>()
        for (i in 1 until profile.size - 1) {
            if (profile[i] >= profile[i - 1] && profile[i] > profile[i + 1] && profile[i] >= minProminence * mx) {
                if (peaks.isNotEmpty() && i - peaks.last() < minDistance) {
                    if (profile[i] > profile[peaks.last()]) peaks[peaks.size - 1] = i
                } else peaks += i
            }
        }
        return peaks
    }

    /** Parabolic sub-pixel peak centre. */
    fun refinePeak(profile: DoubleArray, i: Int): Double {
        if (i <= 0 || i >= profile.size - 1) return i.toDouble()
        val a = profile[i - 1]; val b = profile[i]; val c = profile[i + 1]
        val d = a - 2 * b + c
        return if (d == 0.0) i.toDouble() else i + 0.5 * (a - c) / d
    }
}

/** Pixel → wavelength calibration. Degree 1 needs ≥ 2 lines; degree 2 needs ≥ 3 (≥ 4 recommended). */
class WavelengthCalibration private constructor(val fit: PolynomialFit, val lines: Int) {
    fun nm(px: Double) = fit.eval(px)
    val rmseNm get() = fit.rmse

    companion object {
        fun fit(pixels: DoubleArray, wavelengthsNm: DoubleArray, degree: Int = 1): LabResult<WavelengthCalibration> {
            if (pixels.size < degree + 1) return LabResult.Refused(blocking("need_calibration_lines", degree + 1))
            if (pixels.size != wavelengthsNm.size) return LabResult.Refused(blocking("invalid_input"))
            val f = PolynomialFit.fit(pixels, wavelengthsNm, degree)
            // monotonic check
            val a = f.eval(pixels.min()); val b = f.eval(pixels.max())
            if (abs(a - b) < 50) return LabResult.Refused(blocking("calibration_not_dispersive"))
            val issues = mutableListOf<Issue>()
            if (pixels.size == degree + 1) issues += warning("calibration_no_redundancy")
            if (f.rmse > 3.0) issues += warning("wavelength_rmse_high", "%.1f".format(f.rmse))
            return LabResult.Ok(WavelengthCalibration(f, pixels.size), issues)
        }

        fun restore(coef: DoubleArray, lines: Int): WavelengthCalibration {
            // Rebuild via exact fit through synthetic points
            val xs = DoubleArray(coef.size + 2) { it * 100.0 }
            val ys = DoubleArray(xs.size) { i -> var r = 0.0; for (k in coef.indices.reversed()) r = r * xs[i] + coef[k]; r }
            return WavelengthCalibration(PolynomialFit.fit(xs, ys, coef.size - 1), lines)
        }
    }
}

object SpectralMath {
    /** Resample a raw profile onto a regular nm grid within the visible range only. */
    fun toGrid(raw: RawSpectrum, cal: WavelengthCalibration, stepNm: Double = 2.0): Spectrum {
        val nm = DoubleArray(raw.intensity.size) { cal.nm(it.toDouble()) }
        val asc = nm.first() < nm.last()
        val xs = if (asc) nm else nm.reversedArray()
        val ys = if (asc) raw.intensity else raw.intensity.reversedArray()
        val lo = maxOf(SpectrumExtractor.MIN_NM, xs.first()); val hi = minOf(SpectrumExtractor.MAX_NM, xs.last())
        val n = ((hi - lo) / stepNm).toInt() + 1
        val grid = DoubleArray(n.coerceAtLeast(0)) { lo + it * stepNm }
        val v = DoubleArray(grid.size) { interp(xs, ys, grid[it]) }
        return Spectrum(grid, v)
    }

    fun interp(xs: DoubleArray, ys: DoubleArray, x: Double): Double {
        if (x <= xs.first()) return ys.first()
        if (x >= xs.last()) return ys.last()
        var lo = 0; var hi = xs.size - 1
        while (hi - lo > 1) { val m = (lo + hi) / 2; if (xs[m] <= x) lo = m else hi = m }
        val t = (x - xs[lo]) / (xs[hi] - xs[lo])
        return ys[lo] + t * (ys[hi] - ys[lo])
    }

    data class TransmissionResult(val transmittance: Spectrum, val absorbance: Spectrum, val issues: List<Issue>)

    /** T(λ) = (S − D)/(R − D); A = −log10 T. Wavelengths where (R − D) is too weak are masked as NaN. */
    fun transmission(sample: Spectrum, reference: Spectrum, dark: Spectrum?, minSignal: Double = 5.0): LabResult<TransmissionResult> {
        if (!sample.wavelengthsNm.contentEquals(reference.wavelengthsNm)) return LabResult.Refused(blocking("grid_mismatch"))
        val issues = mutableListOf<Issue>(info("relative_absorbance_only"))
        if (dark == null) issues += warning("dark_frame_missing")
        val n = sample.values.size
        val t = DoubleArray(n); val a = DoubleArray(n)
        var masked = 0
        for (i in 0 until n) {
            val d = dark?.values?.get(i) ?: 0.0
            val den = reference.values[i] - d
            if (den < minSignal) { t[i] = Double.NaN; a[i] = Double.NaN; masked++; continue }
            t[i] = ((sample.values[i] - d) / den).coerceAtLeast(1e-4)
            a[i] = -log10(t[i])
        }
        if (masked > n / 3) issues += warning("weak_reference_signal")
        return LabResult.Ok(TransmissionResult(Spectrum(sample.wavelengthsNm, t), Spectrum(sample.wavelengthsNm, a), issues))
    }

    /** Pearson correlation over finite points. */
    fun correlation(a: Spectrum, b: Spectrum): Double {
        val (x, y) = paired(a, b)
        return if (x.size < 3) Double.NaN else Statistics.pearson(x, y)
    }

    /** Spectral angle (radians); 0 = identical shape. */
    fun spectralAngle(a: Spectrum, b: Spectrum): Double {
        val (x, y) = paired(a, b)
        var ab = 0.0; var aa = 0.0; var bb = 0.0
        for (i in x.indices) { ab += x[i] * y[i]; aa += x[i] * x[i]; bb += y[i] * y[i] }
        if (aa == 0.0 || bb == 0.0) return Double.NaN
        return acos((ab / sqrt(aa * bb)).coerceIn(-1.0, 1.0))
    }

    private fun paired(a: Spectrum, b: Spectrum): Pair<DoubleArray, DoubleArray> {
        require(a.wavelengthsNm.contentEquals(b.wavelengthsNm)) { "grid mismatch" }
        val idx = a.values.indices.filter { a.values[it].isFinite() && b.values[it].isFinite() }
        return DoubleArray(idx.size) { a.values[idx[it]] } to DoubleArray(idx.size) { b.values[idx[it]] }
    }

    data class AnomalyReport(val outOfBandFraction: Double, val maxZ: Double, val wavelengthOfMaxZ: Double, val libraryCount: Int)

    /**
     * Compare against a library of reference spectra (same grid): per-wavelength mean ± k·sd envelope.
     * Needs ≥ 3 reference spectra.
     */
    fun anomaly(sample: Spectrum, library: List<Spectrum>, k: Double = 3.0): LabResult<AnomalyReport> {
        if (library.size < 3) return LabResult.Refused(blocking("need_reference_spectra", 3))
        if (library.any { !it.wavelengthsNm.contentEquals(sample.wavelengthsNm) }) return LabResult.Refused(blocking("grid_mismatch"))
        var out = 0; var valid = 0; var maxZ = 0.0; var maxNm = Double.NaN
        for (i in sample.values.indices) {
            val v = sample.values[i]; if (!v.isFinite()) continue
            val col = library.map { it.values[i] }.filter { it.isFinite() }.toDoubleArray()
            if (col.size < 3) continue
            val m = col.average(); val s = Statistics.sd(col).coerceAtLeast(1e-6)
            val z = abs(v - m) / s
            valid++
            if (z > k) out++
            if (z > maxZ) { maxZ = z; maxNm = sample.wavelengthsNm[i] }
        }
        if (valid == 0) return LabResult.Refused(blocking("no_valid_points"))
        return LabResult.Ok(AnomalyReport(out.toDouble() / valid, maxZ, maxNm, library.size))
    }
}
