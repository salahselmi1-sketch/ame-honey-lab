package ps.ame.honeylab.core.ai

import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.inference.FindingSeverity
import ps.ame.honeylab.core.inference.Finding
import ps.ame.honeylab.core.inference.Rule
import ps.ame.honeylab.core.inference.SuspicionWeight
import ps.ame.honeylab.core.inference.TestKind

data class TestRecommendation(val test: TestKind, val score: Double, val rulesUnlocked: Int, val requestedByFindings: Int, val unlocksSufficiency: Boolean)

/**
 * Ranks missing tests by expected information value per unit cost:
 *   value = Σ severity weight of enabled rules that the test would make evaluable
 *         + 4 × findings that explicitly request it
 *         + 6 (moisture, strictly required) or 3 (visual tests) if needed for the engine to stop abstaining
 *   score = value / costRank
 */
object NextBestTest {
    private val sufficiencyTests = setOf(TestKind.MOISTURE_REFRACTOMETER, TestKind.COLOR, TestKind.IMPURITIES, TestKind.FERMENTATION_VISUAL)

    fun rank(missing: List<TestKind>, rules: List<Rule>, findings: List<Finding>, present: Set<Parameter>, sufficient: Boolean): List<TestRecommendation> =
        missing.map { t ->
            val produced = t.produces.toSet()
            val unlocked = rules.filter { r -> r.enabled && r.conditions.any { it.parameter in produced || it.parameter2 in produced } }
            val ruleValue = unlocked.sumOf { r ->
                val sev = when (r.severity) { FindingSeverity.ALERT -> 3.0; FindingSeverity.WARNING -> 2.0; FindingSeverity.INFO -> 1.0 }
                sev + if (r.suspicion != SuspicionWeight.NONE) 1.0 else 0.0
            }
            val requested = findings.count { it.suggestTest == t }
            val unlocksSuff = !sufficient && t in sufficiencyTests
            // moisture is strictly required for a conclusion; visual tests are interchangeable (2 of 3)
            val suffBonus = if (!unlocksSuff) 0.0 else if (t == TestKind.MOISTURE_REFRACTOMETER) 6.0 else 3.0
            val value = ruleValue + 4.0 * requested + suffBonus
            TestRecommendation(t, value / t.costRank, unlocked.size, requested, unlocksSuff)
        }.sortedWith(compareByDescending<TestRecommendation> { it.score }.thenBy { it.test.costRank })
}
