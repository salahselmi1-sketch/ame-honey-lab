package ps.ame.honeylab.core.moisture

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.info
import ps.ame.honeylab.core.common.warning
import ps.ame.honeylab.core.image.GrayImage
import ps.ame.honeylab.core.stats.LinearAlgebra
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

data class MoistureResult(
    val moisturePercent: Double,
    val uncertainty: Double?,
    val provenance: Provenance,
    val method: String,
    val issues: List<Issue>,
)

/**
 * Refractometric moisture (IHC harmonised method, after Wedmore 1955 / Chataway table):
 *   W = (−0.2681 − log10(nD20 − 1)) / 0.002243
 * Temperature correction of the refractive index: nD20 = nDt + 0.00023 · (t − 20).
 */
object Refractometry {
    const val RI_TEMP_COEFF = 0.00023

    fun riTo20C(ri: Double, tC: Double) = ri + RI_TEMP_COEFF * (tC - 20.0)

    fun moistureFromRi20(ri20: Double): Double = (-0.2681 - log10(ri20 - 1.0)) / 0.002243

    fun ri20FromMoisture(w: Double): Double = 1.0 + 10.0.pow(-0.2681 - 0.002243 * w)

    fun fromRefractiveIndex(ri: Double, tC: Double, instrumentUncertaintyRi: Double = 0.0002): LabResult<MoistureResult> {
        if (ri < 1.40 || ri > 1.55) return LabResult.Refused(blocking("ri_out_of_range"))
        val issues = mutableListOf<Issue>()
        if (abs(tC - 20) > 20) issues += warning("refractometer_temperature_far")
        val ri20 = riTo20C(ri, tC)
        val w = moistureFromRi20(ri20)
        if (w < 13.0 || w > 25.0) issues += warning("moisture_outside_table_range")
        // dW/dn = −1/(ln10·0.002243·(n−1))
        val dWdn = 1.0 / (Math.log(10.0) * 0.002243 * (ri20 - 1.0))
        val u = 2.0 * dWdn * instrumentUncertaintyRi
        return LabResult.Ok(MoistureResult(w, u, Provenance.ENTERED, "refractive_index_wedmore", issues), issues)
    }

    /** Honey refractometers that read moisture % directly (already temperature compensated or at 20 °C). */
    fun fromDirectReading(moisturePercent: Double, instrumentUncertainty: Double = 0.2, atc: Boolean = true, tC: Double = 20.0): LabResult<MoistureResult> {
        if (moisturePercent !in 10.0..30.0) return LabResult.Refused(blocking("moisture_out_of_range"))
        val issues = mutableListOf<Issue>()
        if (!atc && abs(tC - 20.0) > 1.0) issues += warning("refractometer_no_atc")
        return LabResult.Ok(MoistureResult(moisturePercent, instrumentUncertainty, Provenance.ENTERED, "refractometer_direct", issues), issues)
    }
}

/**
 * Reads a refractometer scale photographed through the eyepiece. The light/dark boundary is located as the row
 * of maximum vertical gradient of the row-mean profile; the user calibrates two scale marks (pixel row → value).
 */
object RefractometerScaleReader {
    data class ScaleCalibration(val row1: Double, val value1: Double, val row2: Double, val value2: Double) {
        init { require(row1 != row2) }
        fun valueAt(row: Double) = value1 + (row - row1) * (value2 - value1) / (row2 - row1)
        val unitsPerPixel get() = abs((value2 - value1) / (row2 - row1))
    }

    data class Reading(val boundaryRow: Double, val value: Double, val edgeStrength: Double, val uncertainty: Double)

    fun read(img: GrayImage, cal: ScaleCalibration?): LabResult<Reading> {
        if (cal == null) return LabResult.Refused(blocking("scale_calibration_required"))
        val rows = img.rowMeans()
        val k = 3
        var best = -1; var bestG = 0.0
        val grads = DoubleArray(rows.size)
        for (y in k until rows.size - k) {
            val g = abs(rows[y + k] - rows[y - k]); grads[y] = g
            if (g > bestG) { bestG = g; best = y }
        }
        if (best < 0) return LabResult.Refused(blocking("boundary_not_found"))
        val contrast = (rows.maxOrNull() ?: 0.0) - (rows.minOrNull() ?: 0.0)
        if (contrast < 30 || bestG < 0.3 * contrast) return LabResult.Refused(blocking("boundary_not_found"))
        // A sharp edge gives a plateau of equal gradients (width 2k); use the plateau centre,
        // otherwise refine the single peak with a parabola through its neighbours.
        var lo = best; var hi = best
        while (lo - 1 >= k && grads[lo - 1] >= 0.98 * bestG) lo--
        while (hi + 1 < rows.size - k && grads[hi + 1] >= 0.98 * bestG) hi++
        val row = if (hi > lo) (lo + hi) / 2.0 else {
            val gm = grads[best - 1]; val g0 = grads[best]; val gp = grads[best + 1]
            val denom = gm - 2 * g0 + gp
            best + (if (denom != 0.0) 0.5 * (gm - gp) / denom else 0.0).coerceIn(-0.5, 0.5)
        }
        // Edge width (rows above half max) → uncertainty
        var wRows = 0
        for (g in grads) if (g > bestG / 2) wRows++
        val unc = 2.0 * cal.unitsPerPixel * (wRows / 2.0).coerceAtLeast(1.0)
        return LabResult.Ok(Reading(row, cal.valueAt(row), bestG, unc), listOf(info("camera_reading_verify_visually")))
    }
}

/**
 * Estimated moisture from physical properties (e.g. density, viscosity at 25 °C, colour) using a multiple linear
 * regression trained ONLY on the user's documented samples with reference moisture. Never shown as measured.
 */
class MoistureRegressionModel private constructor(
    val featureNames: List<String>,
    val coefficients: DoubleArray,
    /** Leave-one-out cross-validated RMSE (% moisture). */
    val looRmse: Double,
    val trainingSize: Int,
    private val featureMin: DoubleArray,
    private val featureMax: DoubleArray,
) {
    fun predict(features: DoubleArray): LabResult<MoistureResult> {
        if (features.size != featureNames.size) return LabResult.Refused(blocking("feature_mismatch"))
        val issues = mutableListOf<Issue>(info("moisture_estimated_not_measured"))
        for (i in features.indices) {
            val span = featureMax[i] - featureMin[i]
            if (features[i] < featureMin[i] - 0.1 * span || features[i] > featureMax[i] + 0.1 * span)
                return LabResult.Refused(blocking("outside_training_range", featureNames[i]))
        }
        var y = coefficients[0]
        for (i in features.indices) y += coefficients[i + 1] * features[i]
        return LabResult.Ok(MoistureResult(y, 2.0 * looRmse, Provenance.ESTIMATED, "regression_${featureNames.joinToString("+")}", issues), issues)
    }

    fun export(): Map<String, Any> = mapOf(
        "features" to featureNames, "coefficients" to coefficients.toList(), "looRmse" to looRmse,
        "n" to trainingSize, "min" to featureMin.toList(), "max" to featureMax.toList(),
    )

    companion object {
        const val MIN_SAMPLES_PER_FEATURE = 5
        const val MIN_SAMPLES = 10
        /** Model is rejected if cross-validated error exceeds this (% moisture). */
        const val MAX_ACCEPTABLE_RMSE = 1.0

        fun restore(features: List<String>, coef: DoubleArray, rmse: Double, n: Int, mn: DoubleArray, mx: DoubleArray) =
            MoistureRegressionModel(features, coef, rmse, n, mn, mx)

        fun train(featureNames: List<String>, x: List<DoubleArray>, yMoisture: DoubleArray): LabResult<MoistureRegressionModel> {
            val n = x.size
            val p = featureNames.size
            if (n != yMoisture.size || x.any { it.size != p }) return LabResult.Refused(blocking("feature_mismatch"))
            val need = maxOf(MIN_SAMPLES, MIN_SAMPLES_PER_FEATURE * p)
            if (n < need) return LabResult.Refused(blocking("insufficient_training_samples", need, n))
            fun design(rows: List<DoubleArray>) = Array(rows.size) { i -> DoubleArray(p + 1) { j -> if (j == 0) 1.0 else rows[i][j - 1] } }
            val beta = try { LinearAlgebra.leastSquares(design(x), yMoisture) } catch (e: IllegalArgumentException) {
                return LabResult.Refused(blocking("collinear_features"))
            }
            var sse = 0.0
            for (k in 0 until n) {
                val trX = x.filterIndexed { i, _ -> i != k }
                val trY = yMoisture.filterIndexed { i, _ -> i != k }.toDoubleArray()
                val b = try { LinearAlgebra.leastSquares(design(trX), trY) } catch (e: IllegalArgumentException) { return LabResult.Refused(blocking("collinear_features")) }
                var pred = b[0]; for (j in 0 until p) pred += b[j + 1] * x[k][j]
                sse += (pred - yMoisture[k]).pow(2)
            }
            val rmse = sqrt(sse / n)
            if (rmse > MAX_ACCEPTABLE_RMSE) return LabResult.Refused(blocking("model_error_too_high", "%.2f".format(rmse)))
            val mn = DoubleArray(p) { j -> x.minOf { it[j] } }
            val mx = DoubleArray(p) { j -> x.maxOf { it[j] } }
            return LabResult.Ok(MoistureRegressionModel(featureNames, beta, rmse, n, mn, mx))
        }
    }
}
