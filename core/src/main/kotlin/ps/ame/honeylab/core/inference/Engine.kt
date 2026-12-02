package ps.ame.honeylab.core.inference

import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.LimitCheck
import ps.ame.honeylab.core.standards.ReferenceLimit
import ps.ame.honeylab.core.standards.StandardsSeed
import ps.ame.honeylab.core.stats.Statistics
import kotlin.math.abs
import kotlin.math.sqrt

enum class CondOp { GT, GTE, LT, LTE, PRESENT, MISSING, ESTIMATED_ONLY, ABS_DIFF_GT, LIMIT_FAIL, LIMIT_PASS }

data class Condition(val parameter: Parameter, val op: CondOp, val value: Double = 0.0, val parameter2: Parameter? = null)

enum class FindingSeverity { INFO, WARNING, ALERT }
enum class ActionType { FINDING, SUGGEST_TEST, CONTRADICTION }

enum class QualityAxis { VISUAL, PHYSICAL, MOISTURE, FERMENTATION, CLEANLINESS, STORAGE, CHEMISTRY }

/** How a finding contributes to the adulteration-suspicion classification. */
enum class SuspicionWeight { NONE, REMEASURE, LAB_TEST, LAB_POSITIVE }

/** A user-editable inference rule. All conditions are AND-ed. */
data class Rule(
    val id: String,
    val nameEn: String,
    val nameAr: String,
    val conditions: List<Condition>,
    val action: ActionType,
    val severity: FindingSeverity,
    val explanationEn: String,
    val explanationAr: String,
    val axis: QualityAxis? = null,
    val penalty: Int = 0,
    val suspicion: SuspicionWeight = SuspicionWeight.NONE,
    val suggestTest: TestKind? = null,
    val source: String = "",
    val enabled: Boolean = true,
    val builtIn: Boolean = false,
    val version: Int = 1,
)

enum class TestKind(val produces: List<Parameter>, val costRank: Int) {
    COLOR(listOf(Parameter.COLOR_L, Parameter.COLOR_A, Parameter.COLOR_B), 1),
    IMPURITIES(listOf(Parameter.IMPURITY_AREA_FRACTION, Parameter.IMPURITY_COUNT), 1),
    FERMENTATION_VISUAL(listOf(Parameter.BUBBLE_COUNT, Parameter.FOAM_AREA_FRACTION, Parameter.LAYER_COUNT), 1),
    TRANSPARENCY(listOf(Parameter.TRANSMITTANCE_REL, Parameter.TURBIDITY_INDEX), 2),
    CRYSTALLIZATION(listOf(Parameter.CRYSTAL_AREA_FRACTION), 2),
    MOISTURE_REFRACTOMETER(listOf(Parameter.MOISTURE), 2),
    DENSITY(listOf(Parameter.DENSITY), 3),
    VISCOSITY(listOf(Parameter.VISCOSITY_DYNAMIC, Parameter.VISCOSITY_RELATIVE), 3),
    SPECTRAL(listOf(Parameter.SPECTRAL_SIMILARITY), 4),
    LAB_SUGARS(listOf(Parameter.FRUCTOSE_PLUS_GLUCOSE, Parameter.SUCROSE), 8),
    LAB_HMF_DIASTASE(listOf(Parameter.HMF, Parameter.DIASTASE), 8),
    LAB_ACIDITY_EC(listOf(Parameter.FREE_ACIDITY, Parameter.ELECTRICAL_CONDUCTIVITY, Parameter.PH), 7),
    LAB_ADULTERATION(listOf(Parameter.SUGAR_ADULTERATION_TEST), 10),
}

data class Evidence(val parameter: Parameter, val value: Double, val unit: String, val provenance: Provenance)

data class Finding(
    val ruleId: String,
    val action: ActionType,
    val severity: FindingSeverity,
    val titleEn: String, val titleAr: String,
    val explanationEn: String, val explanationAr: String,
    val evidence: List<Evidence>,
    val axis: QualityAxis?,
    val penalty: Int,
    val suspicion: SuspicionWeight,
    val suggestTest: TestKind?,
    val source: String,
    /** Rule-based findings are deterministic; a numeric confidence is only given for validated statistical tests. */
    val confidence: Double? = null,
    val confidenceSource: String? = null,
)

/** Documented reference samples of the same honey type for anomaly detection. */
data class ReferencePopulation(val parameter: Parameter, val values: DoubleArray)

data class InferenceContext(
    val measurements: List<Measurement>,
    val scopes: Set<HoneyScope>,
    val limits: List<ReferenceLimit>,
    val rules: List<Rule>,
    val references: List<ReferencePopulation> = emptyList(),
)

data class InferenceReport(
    val findings: List<Finding>,
    val limitChecks: List<LimitCheck>,
    val missing: List<TestKind>,
    val nextTest: TestKind?,
    val sufficient: Boolean,
    /** All missing tests ranked by expected information value per cost. */
    val recommendations: List<ps.ame.honeylab.core.ai.TestRecommendation> = emptyList(),
)

class InferenceEngine {

    /** Best value per parameter: MEASURED/ENTERED preferred over ESTIMATED; latest wins. */
    fun bestValues(ms: List<Measurement>): Map<Parameter, Measurement> =
        ms.groupBy { it.parameter }.mapValues { (_, l) ->
            l.sortedWith(compareBy<Measurement> { rank(it.provenance) }.thenByDescending { it.timestampMs }).first()
        }

    private fun rank(p: Provenance) = when (p) {
        Provenance.MEASURED -> 0; Provenance.ENTERED -> 0; Provenance.RELATIVE_INDEX -> 1; Provenance.ESTIMATED -> 2
    }

    fun run(ctx: InferenceContext): InferenceReport {
        val best = bestValues(ctx.measurements)
        val findings = ArrayList<Finding>()
        val limitChecks = ArrayList<LimitCheck>()
        for ((p, m) in best) if (m.provenance != Provenance.ESTIMATED) limitChecks += StandardsSeed.check(ctx.limits, ctx.scopes, p, m.value)

        for (rule in ctx.rules.filter { it.enabled }) {
            val ev = evaluate(rule, best, ctx, limitChecks) ?: continue
            findings += Finding(rule.id, rule.action, rule.severity, rule.nameEn, rule.nameAr, rule.explanationEn, rule.explanationAr,
                ev, rule.axis, rule.penalty, rule.suspicion, rule.suggestTest, rule.source)
        }
        findings += contradictions(ctx.measurements)
        findings += anomalies(best, ctx.references)

        val have = best.keys
        val missing = TestKind.entries.filter { t -> t.produces.none { it in have } }
        // Sufficient = at least moisture (measured/entered) and two visual analyses
        val sufficient = best[Parameter.MOISTURE]?.provenance.let { it == Provenance.MEASURED || it == Provenance.ENTERED } &&
            listOf(TestKind.COLOR, TestKind.IMPURITIES, TestKind.FERMENTATION_VISUAL).count { it !in missing } >= 2
        val ranked = ps.ame.honeylab.core.ai.NextBestTest.rank(missing, ctx.rules, findings, have, sufficient)
        return InferenceReport(findings.sortedByDescending { it.severity.ordinal }, limitChecks, missing, ranked.firstOrNull()?.test, sufficient, ranked)
    }

    private fun evaluate(rule: Rule, best: Map<Parameter, Measurement>, ctx: InferenceContext, checks: List<LimitCheck>): List<Evidence>? {
        if (rule.conditions.isEmpty()) return null
        val ev = ArrayList<Evidence>()
        for (c in rule.conditions) {
            val m = best[c.parameter]
            val ok = when (c.op) {
                CondOp.PRESENT -> m != null
                CondOp.MISSING -> m == null
                CondOp.ESTIMATED_ONLY -> m != null && m.provenance == Provenance.ESTIMATED
                CondOp.GT -> m != null && m.provenance != Provenance.ESTIMATED && m.value > c.value
                CondOp.GTE -> m != null && m.provenance != Provenance.ESTIMATED && m.value >= c.value
                CondOp.LT -> m != null && m.provenance != Provenance.ESTIMATED && m.value < c.value
                CondOp.LTE -> m != null && m.provenance != Provenance.ESTIMATED && m.value <= c.value
                CondOp.ABS_DIFF_GT -> {
                    val m2 = c.parameter2?.let { best[it] }
                    m != null && m2 != null && abs(m.value - m2.value) > c.value
                }
                CondOp.LIMIT_FAIL -> checks.any { it.limit.parameter == c.parameter && !it.pass }
                CondOp.LIMIT_PASS -> checks.any { it.limit.parameter == c.parameter } && checks.none { it.limit.parameter == c.parameter && !it.pass }
            }
            if (!ok) return null
            if (m != null) ev += Evidence(m.parameter, m.value, m.unit, m.provenance)
            c.parameter2?.let { best[it] }?.let { ev += Evidence(it.parameter, it.value, it.unit, it.provenance) }
        }
        return ev
    }

    /** Same parameter measured by different methods disagreeing beyond combined expanded uncertainty. */
    fun contradictions(ms: List<Measurement>): List<Finding> {
        val out = ArrayList<Finding>()
        val groups = ms.groupBy { if (it.parameter == Parameter.MOISTURE_ESTIMATED) Parameter.MOISTURE else it.parameter }
        for ((p, l) in groups) {
            if (l.size < 2) continue
            for (i in l.indices) for (j in i + 1 until l.size) {
                val a = l[i]; val b = l[j]
                if (a.method == b.method) continue
                val ua = a.uncertainty ?: continue; val ub = b.uncertainty ?: continue
                val comb = sqrt(ua * ua + ub * ub)
                if (abs(a.value - b.value) > comb && comb > 0) {
                    out += Finding("builtin_contradiction_${p.key}", ActionType.CONTRADICTION, FindingSeverity.WARNING,
                        "Contradictory results: ${p.key}", "نتائج متناقضة: ${p.key}",
                        "Two methods (${a.method}, ${b.method}) disagree by more than their combined uncertainty. Re-measure.",
                        "طريقتان (${a.method}، ${b.method}) تختلفان بأكثر من عدم اليقين المشترك. أعد القياس.",
                        listOf(Evidence(a.parameter, a.value, a.unit, a.provenance), Evidence(b.parameter, b.value, b.unit, b.provenance)),
                        null, 0, SuspicionWeight.REMEASURE, null, "Metrology: |x1−x2| > √(U1²+U2²)")
                }
            }
        }
        return out
    }

    /** z-score against documented samples of the same type (≥ 5 samples required per parameter). */
    fun anomalies(best: Map<Parameter, Measurement>, refs: List<ReferencePopulation>): List<Finding> {
        val out = ArrayList<Finding>()
        for (r in refs) {
            if (r.values.size < 5) continue
            val m = best[r.parameter] ?: continue
            if (m.provenance == Provenance.ESTIMATED) continue
            val mean = r.values.average(); val sd = Statistics.sd(r.values)
            if (sd <= 0) continue
            val z = (m.value - mean) / sd
            if (abs(z) >= 3.0) {
                out += Finding("builtin_anomaly_${r.parameter.key}", ActionType.FINDING, if (abs(z) >= 4) FindingSeverity.ALERT else FindingSeverity.WARNING,
                    "Unusual value: ${r.parameter.key}", "قيمة غير معتادة: ${r.parameter.key}",
                    "Value deviates ${"%.1f".format(z)} SD from ${r.values.size} documented samples of this honey type.",
                    "القيمة تنحرف ${"%.1f".format(z)} انحرافاً معيارياً عن ${r.values.size} عينة موثقة من هذا النوع.",
                    listOf(Evidence(m.parameter, m.value, m.unit, m.provenance)), QualityAxis.PHYSICAL, 10,
                    if (abs(z) >= 4) SuspicionWeight.LAB_TEST else SuspicionWeight.REMEASURE, null,
                    "z-score vs documented reference population",
                    confidence = null, confidenceSource = null)
            }
        }
        return out
    }
}
