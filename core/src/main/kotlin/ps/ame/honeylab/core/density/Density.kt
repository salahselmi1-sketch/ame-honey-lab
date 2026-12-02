package ps.ame.honeylab.core.density

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.warning
import kotlin.math.sqrt

data class DensityResult(
    val densityGml: Double,
    val uncertaintyGml: Double,
    val specificGravity: Double,
    val waterDensityGml: Double,
    val temperatureC: Double,
    val issues: List<Issue>,
)

object DensityCalculator {
    /**
     * Density of air-free water (Tanaka et al., Metrologia 38 (2001) 301), valid 0–40 °C. Returns g/mL.
     */
    fun waterDensity(tC: Double): Double {
        val a1 = -3.983035; val a2 = 301.797; val a3 = 522528.9; val a4 = 69.34881; val a5 = 999.974950
        val rho = a5 * (1 - (tC + a1) * (tC + a1) * (tC + a2) / (a3 * (tC + a4)))
        return rho / 1000.0
    }

    /**
     * @param massEmptyG mass of the empty container
     * @param massFullG mass with honey
     * @param volumeMl honey volume (calibrated pycnometer / volumetric flask is strongly recommended)
     * @param balanceResolutionG readability of the balance (standard uncertainty taken as resolution/√3)
     * @param volumeUncMl standard uncertainty of the volume
     */
    fun compute(massEmptyG: Double, massFullG: Double, volumeMl: Double, temperatureC: Double, balanceResolutionG: Double, volumeUncMl: Double): LabResult<DensityResult> {
        if (volumeMl <= 0 || massFullG <= massEmptyG || massEmptyG < 0) return LabResult.Refused(blocking("invalid_input"))
        if (temperatureC !in 0.0..40.0) return LabResult.Refused(blocking("temperature_out_of_range", "0–40 °C"))
        if (balanceResolutionG <= 0 || volumeUncMl < 0) return LabResult.Refused(blocking("invalid_input"))
        val m = massFullG - massEmptyG
        val rho = m / volumeMl
        val uM = sqrt(2.0) * balanceResolutionG / sqrt(3.0)
        val rel = sqrt((uM / m) * (uM / m) + (volumeUncMl / volumeMl) * (volumeUncMl / volumeMl))
        val u95 = 2.0 * rho * rel
        val issues = mutableListOf<Issue>()
        if (rho < 1.30 || rho > 1.50) issues += warning("density_atypical_for_honey", "%.3f".format(rho))
        if (rel > 0.005) issues += warning("density_low_precision", "%.2f".format(100 * rel))
        val w = waterDensity(temperatureC)
        return LabResult.Ok(DensityResult(rho, u95, rho / w, w, temperatureC, issues), issues)
    }
}
