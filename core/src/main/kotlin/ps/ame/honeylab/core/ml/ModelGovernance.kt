package ps.ame.honeylab.core.ml

import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import kotlin.math.sqrt

enum class SampleReview { PENDING, APPROVED, REJECTED }

/** A training example. Only APPROVED samples are ever used for training (no automatic learning). */
data class TrainingSample(val id: Long, val features: DoubleArray, val label: String, val review: SampleReview)

enum class ModelStatus { IMPORTED, TESTED, ACTIVE, RETIRED, FAILED_TEST }

data class ModelVersion(
    val id: String,
    val task: String,
    val version: Int,
    val origin: String, // "local_training" | "imported:<file>"
    val sha256: String,
    val status: ModelStatus,
    val testAccuracy: Double? = null,
    val testSize: Int? = null,
    val createdMs: Long = 0,
)

data class Evaluation(val accuracy: Double, val n: Int, val confusion: Map<String, Map<String, Int>>, val recall: Map<String, Double>)

object Evaluator {
    fun evaluate(truth: List<String>, predicted: List<String>): Evaluation {
        require(truth.size == predicted.size && truth.isNotEmpty())
        val conf = HashMap<String, HashMap<String, Int>>()
        var ok = 0
        for (i in truth.indices) {
            conf.getOrPut(truth[i]) { HashMap() }.merge(predicted[i], 1, Int::plus)
            if (truth[i] == predicted[i]) ok++
        }
        val recall = conf.mapValues { (t, row) -> (row[t] ?: 0).toDouble() / row.values.sum() }
        return Evaluation(ok.toDouble() / truth.size, truth.size, conf, recall)
    }
}

/**
 * Lightweight on-device classifier (standardised nearest-centroid). Suitable for local training on phones; larger
 * CNN models are trained externally and imported as LiteRT/TFLite files.
 */
class NearestCentroidClassifier private constructor(
    val labels: List<String>, private val centroids: List<DoubleArray>, private val mean: DoubleArray, private val sd: DoubleArray,
) {
    fun predict(x: DoubleArray): Pair<String, Double> {
        val z = DoubleArray(x.size) { (x[it] - mean[it]) / sd[it] }
        var best = 0; var bestD = Double.MAX_VALUE; var second = Double.MAX_VALUE
        for ((k, c) in centroids.withIndex()) {
            var d = 0.0; for (i in z.indices) d += (z[i] - c[i]) * (z[i] - c[i])
            d = sqrt(d)
            if (d < bestD) { second = bestD; bestD = d; best = k } else if (d < second) second = d
        }
        val margin = if (second == Double.MAX_VALUE) 1.0 else (second - bestD) / (second + 1e-9)
        return labels[best] to margin
    }

    /** Serialisable form (labels, centroids, standardisation) for storage in the model registry. */
    fun export(): Map<String, Any> = mapOf("labels" to labels, "centroids" to centroids.map { it.toList() }, "mean" to mean.toList(), "sd" to sd.toList())

    companion object {
        const val MIN_PER_CLASS = 5

        fun restore(labels: List<String>, centroids: List<DoubleArray>, mean: DoubleArray, sd: DoubleArray) =
            NearestCentroidClassifier(labels, centroids, mean, sd)

        fun train(samples: List<TrainingSample>): LabResult<NearestCentroidClassifier> {
            val approved = samples.filter { it.review == SampleReview.APPROVED }
            val byLabel = approved.groupBy { it.label }
            if (byLabel.size < 2) return LabResult.Refused(blocking("need_two_classes"))
            if (byLabel.values.any { it.size < MIN_PER_CLASS }) return LabResult.Refused(blocking("need_per_class", MIN_PER_CLASS))
            val p = approved.first().features.size
            if (approved.any { it.features.size != p }) return LabResult.Refused(blocking("feature_mismatch"))
            val mean = DoubleArray(p) { j -> approved.sumOf { it.features[j] } / approved.size }
            val sd = DoubleArray(p) { j -> sqrt(approved.sumOf { (it.features[j] - mean[j]) * (it.features[j] - mean[j]) } / (approved.size - 1)).coerceAtLeast(1e-9) }
            val labels = byLabel.keys.sorted()
            val cents = labels.map { l ->
                val s = byLabel[l]!!
                DoubleArray(p) { j -> s.sumOf { (it.features[j] - mean[j]) / sd[j] } / s.size }
            }
            return LabResult.Ok(NearestCentroidClassifier(labels, cents, mean, sd))
        }

        /** Leave-one-out evaluation on approved samples. */
        fun crossValidate(samples: List<TrainingSample>): LabResult<Evaluation> {
            val approved = samples.filter { it.review == SampleReview.APPROVED }
            val t = ArrayList<String>(); val pr = ArrayList<String>()
            for (i in approved.indices) {
                val train = approved.filterIndexed { k, _ -> k != i }
                val m = train(train)
                if (m !is LabResult.Ok) return m as LabResult.Refused
                t += approved[i].label; pr += m.value.predict(approved[i].features).first
            }
            if (t.isEmpty()) return LabResult.Refused(blocking("need_two_classes"))
            return LabResult.Ok(Evaluator.evaluate(t, pr))
        }
    }
}

/** Model lifecycle: import/train → test → user approves → active; rollback restores the previous version. */
class ModelRegistry(versions: List<ModelVersion>) {
    private val list = versions.toMutableList()
    val all: List<ModelVersion> get() = list.toList()

    fun active(task: String) = list.firstOrNull { it.task == task && it.status == ModelStatus.ACTIVE }

    fun register(v: ModelVersion) { list += v.copy(status = ModelStatus.IMPORTED) }

    fun recordTest(id: String, accuracy: Double, n: Int, minAccuracy: Double) {
        val i = list.indexOfFirst { it.id == id }; check(i >= 0)
        list[i] = list[i].copy(status = if (accuracy >= minAccuracy && n >= 10) ModelStatus.TESTED else ModelStatus.FAILED_TEST, testAccuracy = accuracy, testSize = n)
    }

    /** Explicit user approval. Only TESTED models can be activated. */
    fun approve(id: String) {
        val i = list.indexOfFirst { it.id == id }; check(i >= 0)
        check(list[i].status == ModelStatus.TESTED) { "model must pass testing before approval" }
        for (k in list.indices) if (list[k].task == list[i].task && list[k].status == ModelStatus.ACTIVE) list[k] = list[k].copy(status = ModelStatus.RETIRED)
        list[i] = list[i].copy(status = ModelStatus.ACTIVE)
    }

    /** Re-activates the most recent RETIRED version of the task. */
    fun rollback(task: String): Boolean {
        val cur = active(task)?.version ?: Int.MAX_VALUE
        val prev = list.filter { it.task == task && it.status == ModelStatus.RETIRED && it.version < cur }.maxByOrNull { it.version } ?: return false
        for (k in list.indices) if (list[k].task == task && list[k].status == ModelStatus.ACTIVE) list[k] = list[k].copy(status = ModelStatus.RETIRED)
        val i = list.indexOf(prev)
        list[i] = prev.copy(status = ModelStatus.ACTIVE)
        return true
    }
}
