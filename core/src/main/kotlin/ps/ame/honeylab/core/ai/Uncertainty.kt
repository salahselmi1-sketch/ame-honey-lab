package ps.ame.honeylab.core.ai

import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Units
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.stats.Distributions
import ps.ame.honeylab.core.stats.Matrix
import ps.ame.honeylab.core.viscosity.FallingBall
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt
import kotlin.random.Random

// ------------------------------------------------------------------ Monte Carlo uncertainty propagation

data class InputDist(val name: String, val mean: Double, val sd: Double)

data class McResult(val mean: Double, val sd: Double, val p025: Double, val p975: Double, val validFraction: Double, val draws: Int) {
    val halfWidth95 get() = (p975 - p025) / 2
}

object MonteCarlo {
    /**
     * Propagates normally distributed inputs through [f]. Draws where f returns null/NaN (physically invalid) are counted.
     */
    fun propagate(inputs: List<InputDist>, draws: Int = 5000, seed: Int = 42, f: (DoubleArray) -> Double?): LabResult<McResult> {
        val rnd = Random(seed)
        val out = ArrayList<Double>(draws)
        val x = DoubleArray(inputs.size)
        repeat(draws) {
            for (i in inputs.indices) x[i] = inputs[i].mean + inputs[i].sd * Distributions.gaussian(rnd)
            f(x)?.takeIf { it.isFinite() }?.let { out += it }
        }
        if (out.size < draws / 2) return LabResult.Refused(blocking("mc_mostly_invalid"))
        val s = out.toDoubleArray().sortedArray()
        val m = s.average()
        val sd = sqrt(s.sumOf { (it - m) * (it - m) } / (s.size - 1))
        return LabResult.Ok(McResult(m, sd, Distributions.percentile(s, 0.025), Distributions.percentile(s, 0.975), s.size.toDouble() / draws, draws))
    }

    /** Falling-ball viscosity (Pa·s) with all input uncertainties. */
    fun fallingBall(dMm: InputDist, rhoBall: InputDist, rhoHoney: InputDist, tubeMm: InputDist, vMmS: InputDist): LabResult<McResult> =
        propagate(listOf(dMm, rhoBall, rhoHoney, tubeMm, vMmS)) { a ->
            val d = a[0]; val dr = a[1] - a[2]; val lam = d / a[3]; val v = a[4]
            if (d <= 0 || dr <= 0 || v <= 0 || lam <= 0 || lam > 0.5) null
            else {
                val vInf = Units.mmToM(v) / FallingBall.faxen(lam)
                dr * 1000 * Units.G * Units.mmToM(d).pow(2) / (18 * vInf)
            }
        }

    fun density(massEmpty: InputDist, massFull: InputDist, volume: InputDist): LabResult<McResult> =
        propagate(listOf(massEmpty, massFull, volume)) { a -> if (a[2] <= 0 || a[1] <= a[0]) null else (a[1] - a[0]) / a[2] }
}

// ------------------------------------------------------------------ Measurement fusion

data class FusedValue(val value: Double, val uncertainty: Double, val chi2: Double, val dof: Int, val pValue: Double, val consistent: Boolean)

object Fusion {
    /**
     * Inverse-variance weighted mean of independent measurements of the same quantity (values with standard uncertainties).
     * Consistency is tested with χ² (p < 0.05 → inconsistent: do not trust the fused value; re-measure).
     */
    fun inverseVariance(values: DoubleArray, sigmas: DoubleArray): LabResult<FusedValue> {
        if (values.size < 2 || values.size != sigmas.size) return LabResult.Refused(blocking("need_two_values"))
        if (sigmas.any { it <= 0 || !it.isFinite() }) return LabResult.Refused(blocking("invalid_input"))
        val w = DoubleArray(values.size) { 1 / (sigmas[it] * sigmas[it]) }
        val sw = w.sum()
        val mean = values.indices.sumOf { w[it] * values[it] } / sw
        val chi = values.indices.sumOf { w[it] * (values[it] - mean) * (values[it] - mean) }
        val dof = values.size - 1
        val p = Distributions.chiSquareSf(chi, dof)
        return LabResult.Ok(FusedValue(mean, sqrt(1 / sw), chi, dof, p, p >= 0.05))
    }
}

/**
 * 1-D Kalman filter fusing gyroscope rate (fast, drifting) with accelerometer/gravity tilt (noisy, unbiased).
 * State = [angle, gyroBias].
 */
class KalmanTilt(private val qAngle: Double = 0.001, private val qBias: Double = 0.003, private val rMeasure: Double = 0.03) {
    var angle = 0.0; private set
    var bias = 0.0; private set
    private var p00 = 1.0; private var p01 = 0.0; private var p10 = 0.0; private var p11 = 1.0
    private var initialised = false

    /** @param rateDegS gyro rate about the tilt axis (deg/s); @param measuredDeg tilt from gravity (deg); @param dt seconds */
    fun update(rateDegS: Double, measuredDeg: Double, dt: Double): Double {
        if (!initialised) { angle = measuredDeg; initialised = true; return angle }
        angle += dt * (rateDegS - bias)
        p00 += dt * (dt * p11 - p01 - p10 + qAngle); p01 -= dt * p11; p10 -= dt * p11; p11 += qBias * dt
        val s = p00 + rMeasure
        val k0 = p00 / s; val k1 = p10 / s
        val y = measuredDeg - angle
        angle += k0 * y; bias += k1 * y
        val p00t = p00; val p01t = p01
        p00 -= k0 * p00t; p01 -= k0 * p01t; p10 -= k1 * p00t; p11 -= k1 * p01t
        return angle
    }
}

// ------------------------------------------------------------------ Multivariate anomaly detection

data class AnomalyScore(val d2: Double, val pValue: Double, val contributions: List<Pair<Int, Double>>, val n: Int) {
    val anomalous get() = pValue < 0.01
}

/**
 * Mahalanobis distance to a population of documented samples, with covariance shrinkage toward the diagonal
 * (stable with few samples). Requires n ≥ max(10, 3p).
 */
class MultivariateAnomaly private constructor(private val mean: DoubleArray, private val inv: Array<DoubleArray>, private val sd: DoubleArray, val n: Int) {
    fun score(x: DoubleArray): AnomalyScore {
        val d = DoubleArray(x.size) { x[it] - mean[it] }
        val d2 = Matrix.quadForm(d, inv)
        val contrib = d.indices.map { it to abs(d[it] / sd[it]) }.sortedByDescending { it.second }
        return AnomalyScore(d2, Distributions.chiSquareSf(d2, x.size), contrib, n)
    }

    companion object {
        fun fit(rows: List<DoubleArray>, shrinkage: Double? = null): LabResult<MultivariateAnomaly> {
            if (rows.isEmpty()) return LabResult.Refused(blocking("need_reference_samples", 10))
            val p = rows[0].size
            val need = maxOf(10, 3 * p)
            if (rows.size < need) return LabResult.Refused(blocking("need_reference_samples", need))
            val n = rows.size
            val mean = DoubleArray(p) { j -> rows.sumOf { it[j] } / n }
            val cov = Array(p) { i -> DoubleArray(p) { j -> rows.sumOf { (it[i] - mean[i]) * (it[j] - mean[j]) } / (n - 1) } }
            val lam = shrinkage ?: (p.toDouble() / n).coerceIn(0.05, 0.5)
            for (i in 0 until p) for (j in 0 until p) if (i != j) cov[i][j] *= (1 - lam)
            for (i in 0 until p) if (cov[i][i] <= 0) return LabResult.Refused(blocking("zero_variance_feature"))
            val inv = try { Matrix.inverse(cov) } catch (e: IllegalArgumentException) { return LabResult.Refused(blocking("collinear_features")) }
            return LabResult.Ok(MultivariateAnomaly(mean, inv, DoubleArray(p) { sqrt(cov[it][it]) }, n))
        }
    }
}
