package ps.ame.honeylab.core.viscosity

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Units
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.info
import ps.ame.honeylab.core.common.warning
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class ViscosityResult(
    /** Dynamic viscosity in Pa·s, or null when only a relative index is valid. */
    val pas: Double?,
    /** Expanded (≈95 %) uncertainty of [pas] in Pa·s. */
    val uncertaintyPas: Double?,
    /** Viscosity relative to the reference (η_sample / η_ref), when a reference was used. */
    val relativeToReference: Double?,
    val reynolds: Double?,
    val temperatureC: Double,
    val method: String,
    val issues: List<Issue>,
) {
    val mPas: Double? get() = pas?.let { Units.paSToMPaS(it) }
}

/**
 * Falling-ball viscometry (Stokes' law) with the Faxén wall-correction for a sphere on the axis of a cylinder:
 *   v_measured = v_∞ · (1 − 2.104 λ + 2.09 λ³ − 0.95 λ⁵),  λ = d/D
 *   η = (ρ_s − ρ_f) g d² / (18 v_∞)
 * Validity checks: λ ≤ 0.3 recommended (refused > 0.5), Re = ρ_f v d / η < 0.1 recommended (refused > 1),
 * terminal velocity (second/first half velocity ratio within ±5 %).
 */
object FallingBall {
    data class Input(
        val ballDiameterMm: Double,
        val ballDensityGcm3: Double,
        val fluidDensityGcm3: Double,
        val tubeInnerDiameterMm: Double,
        val terminalVelocityMmS: Double,
        val velocityCi95MmS: Double?,
        val terminalRatio: Double?,
        val temperatureC: Double,
        val ballDiameterUncMm: Double = 0.01,
        val densityUncGcm3: Double = 0.005,
    )

    fun faxen(lambda: Double) = 1 - 2.104 * lambda + 2.09 * lambda.pow(3) - 0.95 * lambda.pow(5)

    fun compute(i: Input): LabResult<ViscosityResult> {
        val issues = mutableListOf<Issue>()
        if (i.ballDiameterMm <= 0 || i.tubeInnerDiameterMm <= 0 || i.terminalVelocityMmS <= 0) return LabResult.Refused(blocking("invalid_input"))
        val dRho = (i.ballDensityGcm3 - i.fluidDensityGcm3)
        if (dRho <= 0) return LabResult.Refused(blocking("ball_not_denser"))
        val lambda = i.ballDiameterMm / i.tubeInnerDiameterMm
        if (lambda > 0.5) return LabResult.Refused(blocking("wall_ratio_too_large", "%.2f".format(lambda)))
        if (lambda > 0.3) issues += warning("wall_ratio_high", "%.2f".format(lambda))
        if (i.terminalRatio != null && abs(i.terminalRatio - 1) > 0.05) {
            if (abs(i.terminalRatio - 1) > 0.15) return LabResult.Refused(blocking("not_terminal_velocity"))
            issues += warning("velocity_not_constant")
        }
        val d = Units.mmToM(i.ballDiameterMm)
        val vMeas = Units.mmToM(i.terminalVelocityMmS)
        val vInf = vMeas / faxen(lambda)
        val drhoSI = dRho * 1000.0
        val eta = drhoSI * Units.G * d * d / (18.0 * vInf)
        val re = i.fluidDensityGcm3 * 1000.0 * vInf * d / eta
        if (re > 1.0) return LabResult.Refused(blocking("reynolds_too_high", "%.3f".format(re)))
        if (re > 0.1) issues += warning("reynolds_marginal", "%.3f".format(re))
        val relV = (i.velocityCi95MmS ?: 0.0) / i.terminalVelocityMmS
        val relD = 2 * i.ballDiameterUncMm / i.ballDiameterMm
        val relRho = sqrt(2.0) * i.densityUncGcm3 / dRho
        val relU = sqrt(relV * relV + relD * relD + relRho * relRho)
        issues += info("viscosity_temperature_dependent")
        return LabResult.Ok(ViscosityResult(eta, eta * relU, null, re, i.temperatureC, "falling_ball_stokes_faxen", issues))
    }
}

/**
 * Rising-bubble method. Theory: U = K·Δρ·g·d²/η with K between 1/18 (rigid interface) and 1/12 (mobile interface),
 * and wall effects. Because K is not known a priori, the method REQUIRES calibration with a reference liquid of known
 * viscosity in the same tube with a bubble of similar size.
 */
object BubbleRise {
    data class Calibration(val k: Double, val bubbleDiameterMm: Double, val tubeDiameterMm: Double, val temperatureC: Double)

    fun calibrate(refViscosityPas: Double, refDensityGcm3: Double, bubbleDiameterMm: Double, riseVelocityMmS: Double, tubeDiameterMm: Double, temperatureC: Double): LabResult<Calibration> {
        if (refViscosityPas <= 0 || bubbleDiameterMm <= 0 || riseVelocityMmS <= 0) return LabResult.Refused(blocking("invalid_input"))
        val d = Units.mmToM(bubbleDiameterMm); val u = Units.mmToM(riseVelocityMmS)
        val k = refViscosityPas * u / (refDensityGcm3 * 1000.0 * Units.G * d * d)
        return LabResult.Ok(Calibration(k, bubbleDiameterMm, tubeDiameterMm, temperatureC))
    }

    fun compute(cal: Calibration?, densityGcm3: Double, bubbleDiameterMm: Double, riseVelocityMmS: Double, tubeDiameterMm: Double, temperatureC: Double, refViscosityPas: Double? = null): LabResult<ViscosityResult> {
        if (cal == null) return LabResult.Refused(blocking("bubble_calibration_required"))
        if (bubbleDiameterMm <= 0 || riseVelocityMmS <= 0) return LabResult.Refused(blocking("invalid_input"))
        val issues = mutableListOf<Issue>()
        if (abs(tubeDiameterMm - cal.tubeDiameterMm) > 0.5) return LabResult.Refused(blocking("tube_differs_from_calibration"))
        if (abs(bubbleDiameterMm - cal.bubbleDiameterMm) / cal.bubbleDiameterMm > 0.2) issues += warning("bubble_size_differs")
        if (abs(temperatureC - cal.temperatureC) > 1.0) issues += info("temperature_differs_from_calibration")
        val d = Units.mmToM(bubbleDiameterMm); val u = Units.mmToM(riseVelocityMmS)
        val eta = cal.k * densityGcm3 * 1000.0 * Units.G * d * d / u
        val rel = refViscosityPas?.let { eta / it }
        issues += info("viscosity_temperature_dependent")
        // Uncertainty dominated by bubble diameter (squared); assume 5 % on d → 10 % on η unless better known
        return LabResult.Ok(ViscosityResult(eta, eta * 0.10, rel, null, temperatureC, "bubble_rise_calibrated", issues))
    }
}

/**
 * Inclined-plane flow (gravity-driven film). For identical volume, plate and geometry, front velocity ∝ ρ·g·sinθ / η, hence
 *   η_s / η_ref = (v_ref / v_s) · (ρ_s sinθ_s) / (ρ_ref sinθ_ref).
 * Without a reference run only kinematics are reported.
 */
object InclineFlow {
    data class Run(val velocityMmS: Double, val angleDeg: Double, val volumeMl: Double, val densityGcm3: Double, val temperatureC: Double)

    fun relative(sample: Run, reference: Run?, referenceViscosityPas: Double? = null): LabResult<ViscosityResult> {
        if (reference == null) return LabResult.Refused(blocking("incline_reference_required"))
        if (sample.velocityMmS <= 0 || reference.velocityMmS <= 0) return LabResult.Refused(blocking("invalid_input"))
        val issues = mutableListOf<Issue>()
        if (abs(sample.angleDeg - reference.angleDeg) > 2.0) return LabResult.Refused(blocking("angle_differs", "%.1f".format(abs(sample.angleDeg - reference.angleDeg))))
        if (abs(sample.volumeMl - reference.volumeMl) / reference.volumeMl > 0.05) return LabResult.Refused(blocking("volume_differs"))
        if (abs(sample.temperatureC - reference.temperatureC) > 1.0) issues += warning("temperature_differs_from_reference")
        val ratio = (reference.velocityMmS / sample.velocityMmS) *
            (sample.densityGcm3 * sin(Math.toRadians(sample.angleDeg))) / (reference.densityGcm3 * sin(Math.toRadians(reference.angleDeg)))
        val eta = referenceViscosityPas?.let { it * ratio }
        if (eta != null) issues += info("incline_estimate_from_reference")
        return LabResult.Ok(ViscosityResult(eta, eta?.let { it * 0.15 }, ratio, null, sample.temperatureC, "incline_relative", issues))
    }
}
