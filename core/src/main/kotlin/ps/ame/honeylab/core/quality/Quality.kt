package ps.ame.honeylab.core.quality

import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.inference.ActionType
import ps.ame.honeylab.core.inference.InferenceReport
import ps.ame.honeylab.core.inference.QualityAxis
import ps.ame.honeylab.core.inference.SuspicionWeight
import ps.ame.honeylab.core.inference.TestKind
import kotlin.math.roundToInt

/** Score for one axis, or not assessed (null) — missing data is NEVER treated as a pass. */
data class AxisScore(val axis: QualityAxis, val score: Int?, val basedOn: List<Parameter>, val penaltiesFrom: List<String>)

enum class SuspicionClass {
    NO_UNUSUAL_INDICATORS, REMEASURE, LAB_TEST_RECOMMENDED, INSUFFICIENT_DATA, LAB_DOCUMENTED
}

data class QualityReport(
    val axes: List<AxisScore>,
    /** Internal app index 0–100 — NOT a purity certificate. Null when completeness < [QualityScorer.MIN_COMPLETENESS]. */
    val internalIndex: Int?,
    val completenessPercent: Int,
    val reliabilityPercent: Int,
    val suspicion: SuspicionClass,
    /** True only when a documented laboratory authenticity result exists. */
    val authenticityProven: Boolean,
)

object QualityScorer {
    const val MIN_COMPLETENESS = 50

    val axisParameters: Map<QualityAxis, List<Parameter>> = mapOf(
        QualityAxis.VISUAL to listOf(Parameter.COLOR_L, Parameter.TRANSMITTANCE_REL, Parameter.CRYSTAL_AREA_FRACTION),
        QualityAxis.PHYSICAL to listOf(Parameter.DENSITY, Parameter.VISCOSITY_DYNAMIC, Parameter.VISCOSITY_RELATIVE, Parameter.SPECTRAL_SIMILARITY),
        QualityAxis.MOISTURE to listOf(Parameter.MOISTURE),
        QualityAxis.FERMENTATION to listOf(Parameter.BUBBLE_COUNT, Parameter.FOAM_AREA_FRACTION, Parameter.FREE_ACIDITY),
        QualityAxis.CLEANLINESS to listOf(Parameter.IMPURITY_AREA_FRACTION, Parameter.WATER_INSOLUBLE),
        QualityAxis.STORAGE to listOf(Parameter.HMF, Parameter.DIASTASE),
        QualityAxis.CHEMISTRY to listOf(Parameter.FRUCTOSE_PLUS_GLUCOSE, Parameter.SUCROSE, Parameter.ELECTRICAL_CONDUCTIVITY, Parameter.SUGAR_ADULTERATION_TEST),
    )

    private val weights = mapOf(
        QualityAxis.VISUAL to 10, QualityAxis.PHYSICAL to 10, QualityAxis.MOISTURE to 20, QualityAxis.FERMENTATION to 15,
        QualityAxis.CLEANLINESS to 15, QualityAxis.STORAGE to 15, QualityAxis.CHEMISTRY to 15,
    )

    fun reliabilityOf(m: Measurement): Double = when (m.provenance) {
        Provenance.ENTERED -> 0.9
        Provenance.MEASURED -> if (m.calibrated) 1.0 else 0.5
        Provenance.RELATIVE_INDEX -> 0.6
        Provenance.ESTIMATED -> 0.4
    }

    fun score(measurements: List<Measurement>, report: InferenceReport): QualityReport {
        val present = measurements.filter { it.provenance != Provenance.ESTIMATED }.map { it.parameter }.toSet()
        val axes = QualityAxis.entries.map { axis ->
            val params = axisParameters[axis].orEmpty().filter { it in present }
            if (params.isEmpty()) AxisScore(axis, null, emptyList(), emptyList())
            else {
                val fs = report.findings.filter { it.axis == axis && it.action == ActionType.FINDING }
                AxisScore(axis, (100 - fs.sumOf { it.penalty }).coerceIn(0, 100), params, fs.map { it.ruleId })
            }
        }
        val totalTests = TestKind.entries.size
        val completeness = (100.0 * (totalTests - report.missing.size) / totalTests).roundToInt()
        val reliability = if (measurements.isEmpty()) 0 else (100.0 * measurements.map { reliabilityOf(it) }.average()).roundToInt()
        val assessed = axes.filter { it.score != null }
        val index = if (completeness >= MIN_COMPLETENESS && assessed.isNotEmpty()) {
            val wSum = assessed.sumOf { weights[it.axis]!! }
            (assessed.sumOf { it.score!! * weights[it.axis]!! }.toDouble() / wSum).roundToInt()
        } else null
        val suspicion = classifySuspicion(report, present)
        // Authenticity is only "documented" by an entered laboratory adulteration test with a negative result.
        val labNegative = measurements.any { it.parameter == Parameter.SUGAR_ADULTERATION_TEST && it.provenance == Provenance.ENTERED && it.value < 0.5 }
        return QualityReport(axes, index, completeness, reliability, suspicion, labNegative)
    }

    /**
     * Section 12 classification. Never returns "adulterated" or "100 % natural": the strongest statement is that a
     * documented laboratory result exists.
     */
    fun classifySuspicion(report: InferenceReport, present: Set<Parameter>): SuspicionClass {
        val w = report.findings.map { it.suspicion }
        if (Parameter.SUGAR_ADULTERATION_TEST in present) return SuspicionClass.LAB_DOCUMENTED
        if (SuspicionWeight.LAB_POSITIVE in w) return SuspicionClass.LAB_DOCUMENTED
        val relevant = listOf(Parameter.MOISTURE, Parameter.DENSITY, Parameter.VISCOSITY_DYNAMIC, Parameter.VISCOSITY_RELATIVE,
            Parameter.SPECTRAL_SIMILARITY, Parameter.CRYSTAL_AREA_FRACTION, Parameter.SUCROSE, Parameter.FRUCTOSE_PLUS_GLUCOSE,
            Parameter.ELECTRICAL_CONDUCTIVITY)
        if (relevant.count { it in present } < 2) return SuspicionClass.INSUFFICIENT_DATA
        if (SuspicionWeight.LAB_TEST in w || w.count { it == SuspicionWeight.REMEASURE } >= 2) return SuspicionClass.LAB_TEST_RECOMMENDED
        if (SuspicionWeight.REMEASURE in w) return SuspicionClass.REMEASURE
        return SuspicionClass.NO_UNUSUAL_INDICATORS
    }
}
