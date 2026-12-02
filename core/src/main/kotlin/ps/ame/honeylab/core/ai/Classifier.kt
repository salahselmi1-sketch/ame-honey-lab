package ps.ame.honeylab.core.ai

import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.ml.SampleReview
import ps.ame.honeylab.core.ml.TrainingSample
import ps.ame.honeylab.core.stats.Distributions
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/** A prediction that may abstain. Probabilities are only meaningful together with the validation metrics. */
data class Prediction(
    val label: String?,
    val probabilities: List<Pair<String, Double>>,
    /** p-value that the input belongs to the predicted class distribution (diagonal chi-square). */
    val typicality: Double,
    val abstainReason: String?,
) {
    val abstained get() = label == null
}

data class ValidationReport(
    val n: Int,
    /** Fraction of cases where the model answered (did not abstain). */
    val coverage: Double,
    /** Accuracy on answered cases. */
    val selectiveAccuracy: Double,
    /** Accuracy if forced to answer every case. */
    val rawAccuracy: Double,
    /** Brier score of the probabilities (0 = perfect). */
    val brier: Double,
)

/**
 * Gaussian naive Bayes with explicit abstention:
 *  - abstains when the top posterior probability is below [minConfidence];
 *  - abstains when the sample is atypical for the predicted class (out-of-distribution, p < [minTypicality]).
 * Trained ONLY on approved samples.
 */
class GaussianNaiveBayes private constructor(
    val labels: List<String>,
    private val priors: DoubleArray,
    private val means: Array<DoubleArray>,
    private val vars: Array<DoubleArray>,
    val minConfidence: Double,
    val minTypicality: Double,
) {
    val featureCount get() = means[0].size

    fun predict(x: DoubleArray): Prediction {
        require(x.size == featureCount) { "feature count" }
        val logp = DoubleArray(labels.size) { k ->
            var s = ln(priors[k])
            for (j in x.indices) s += Distributions.normalPdfLog(x[j], means[k][j], vars[k][j])
            s
        }
        val mx = logp.max()
        val w = logp.map { exp(it - mx) }
        val z = w.sum()
        val probs = labels.indices.map { labels[it] to w[it] / z }.sortedByDescending { it.second }
        val best = labels.indexOf(probs[0].first)
        var chi = 0.0
        for (j in x.indices) chi += (x[j] - means[best][j]) * (x[j] - means[best][j]) / vars[best][j]
        val typ = Distributions.chiSquareSf(chi, featureCount)
        val reason = when {
            typ < minTypicality -> "out_of_distribution"
            probs[0].second < minConfidence -> "low_confidence"
            else -> null
        }
        return Prediction(if (reason == null) probs[0].first else null, probs, typ, reason)
    }

    fun export(): Map<String, Any> = mapOf(
        "labels" to labels, "priors" to priors.toList(), "means" to means.map { it.toList() }, "vars" to vars.map { it.toList() },
        "minConfidence" to minConfidence, "minTypicality" to minTypicality,
    )

    companion object {
        const val MIN_PER_CLASS = 5

        fun restore(labels: List<String>, priors: DoubleArray, means: List<DoubleArray>, vars: List<DoubleArray>, minConfidence: Double, minTypicality: Double) =
            GaussianNaiveBayes(labels, priors, means.toTypedArray(), vars.toTypedArray(), minConfidence, minTypicality)

        fun train(samples: List<TrainingSample>, minConfidence: Double = 0.7, minTypicality: Double = 0.001): LabResult<GaussianNaiveBayes> {
            val ok = samples.filter { it.review == SampleReview.APPROVED }
            val byLabel = ok.groupBy { it.label }
            if (byLabel.size < 2) return LabResult.Refused(blocking("need_two_classes"))
            if (byLabel.values.any { it.size < MIN_PER_CLASS }) return LabResult.Refused(blocking("need_per_class", MIN_PER_CLASS))
            val p = ok.first().features.size
            if (ok.any { it.features.size != p }) return LabResult.Refused(blocking("feature_mismatch"))
            // variance floor: 1e-3 of the pooled variance (avoids zero-variance overconfidence)
            val pooled = DoubleArray(p) { j ->
                val m = ok.sumOf { it.features[j] } / ok.size
                ok.sumOf { (it.features[j] - m) * (it.features[j] - m) } / max(1, ok.size - 1)
            }
            val labels = byLabel.keys.sorted()
            val means = Array(labels.size) { k -> val s = byLabel[labels[k]]!!; DoubleArray(p) { j -> s.sumOf { it.features[j] } / s.size } }
            val vars = Array(labels.size) { k ->
                val s = byLabel[labels[k]]!!
                DoubleArray(p) { j -> max(s.sumOf { (it.features[j] - means[k][j]) * (it.features[j] - means[k][j]) } / (s.size - 1), max(1e-9, 1e-3 * pooled[j])) }
            }
            val priors = DoubleArray(labels.size) { byLabel[labels[it]]!!.size.toDouble() / ok.size }
            return LabResult.Ok(GaussianNaiveBayes(labels, priors, means, vars, minConfidence, minTypicality))
        }

        /** Leave-one-out validation including abstention behaviour and probability calibration (Brier score). */
        fun validate(samples: List<TrainingSample>, minConfidence: Double = 0.7, minTypicality: Double = 0.001): LabResult<ValidationReport> {
            val ok = samples.filter { it.review == SampleReview.APPROVED }
            var answered = 0; var correctAnswered = 0; var correctRaw = 0; var brier = 0.0
            for (i in ok.indices) {
                val m = train(ok.filterIndexed { k, _ -> k != i }, minConfidence, minTypicality)
                if (m !is LabResult.Ok) return m as LabResult.Refused
                val pr = m.value.predict(ok[i].features)
                val truth = ok[i].label
                if (pr.probabilities[0].first == truth) correctRaw++
                if (!pr.abstained) { answered++; if (pr.label == truth) correctAnswered++ }
                for ((l, pv) in pr.probabilities) { val y = if (l == truth) 1.0 else 0.0; brier += (pv - y) * (pv - y) }
            }
            if (ok.isEmpty()) return LabResult.Refused(blocking("need_two_classes"))
            return LabResult.Ok(ValidationReport(ok.size, answered.toDouble() / ok.size,
                if (answered == 0) 0.0 else correctAnswered.toDouble() / answered, correctRaw.toDouble() / ok.size, brier / ok.size))
        }
    }
}
