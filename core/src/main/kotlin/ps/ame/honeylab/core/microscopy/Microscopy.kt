package ps.ame.honeylab.core.microscopy

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.info
import ps.ame.honeylab.core.common.warning
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.image.Blob
import ps.ame.honeylab.core.image.Components
import ps.ame.honeylab.core.image.Threshold
import ps.ame.honeylab.core.stats.Statistics
import ps.ame.honeylab.core.stats.Summary

/** Image scale from a stage micrometer or ruler: known length (µm) spanning [pixels]. */
data class ImageScale(val umPerPixel: Double, val method: String, val createdMs: Long) {
    companion object {
        fun fromReference(knownLengthUm: Double, pixels: Double, nowMs: Long): LabResult<ImageScale> {
            if (knownLengthUm <= 0 || pixels < 20) return LabResult.Refused(blocking("scale_reference_too_short"))
            return LabResult.Ok(ImageScale(knownLengthUm / pixels, "stage_micrometer", nowMs))
        }
    }
    val mmPerPixel get() = umPerPixel / 1000.0
}

data class Particle(val blob: Blob, val diameterUm: Double?, val circularity: Double, val aspectRatio: Double)

data class ParticleAnalysis(
    val particles: List<Particle>,
    val sizeSummaryUm: Summary?,
    /** Objects within the typical size window of pollen grains given by the user (default 10–100 µm). */
    val pollenCandidates: List<Particle>,
    val issues: List<Issue>,
)

/** A labelled pollen grain stored in the user's reference library. */
data class PollenLabel(val particleIndex: Int, val taxon: String, val source: LabelSource)

enum class LabelSource { MANUAL, MODEL_SUGGESTED, MODEL_CONFIRMED_BY_USER }

/** Pluggable classifier (TFLite / LiteRT model imported by the user). No model ships with the app. */
interface PollenClassifier {
    val modelId: String
    fun classify(crop: ArgbImage): List<Pair<String, Float>>
}

object MicroscopyAnalyzer {
    /**
     * Segments objects on a bright-field image (objects darker than background).
     * Sizes are given in µm only when a scale is supplied.
     */
    fun analyze(img: ArgbImage, scale: ImageScale?, pollenMinUm: Double = 10.0, pollenMaxUm: Double = 100.0, minAreaPx: Int = 12): LabResult<ParticleAnalysis> {
        val g = img.toGray()
        val bg = g.boxBlur((minOf(g.width, g.height) / 8).coerceAtLeast(5))
        val diff = FloatArray(g.data.size) { (bg.data[it] - g.data[it]).coerceAtLeast(0f) }
        val hist = IntArray(256)
        for (v in diff) hist[v.toInt().coerceIn(0, 255)]++
        val t = Threshold.otsu(hist).coerceAtLeast(10)
        val mask = BooleanArray(diff.size) { diff[it] > t }
        val blobs = Components.label(mask, g.width, g.height, minAreaPx)
            .filter { it.minX > 0 && it.minY > 0 && it.maxX < g.width - 1 && it.maxY < g.height - 1 } // drop cut-off objects
        val ps = blobs.map { Particle(it, scale?.let { s -> it.equivalentDiameter * s.umPerPixel }, it.circularity, it.aspectRatio) }
        val issues = mutableListOf<Issue>()
        if (scale == null) issues += warning("microscope_scale_missing")
        issues += info("pollen_identification_needs_expert_or_model")
        val summary = if (scale != null && ps.isNotEmpty()) Statistics.summarize(ps.mapNotNull { it.diameterUm }.toDoubleArray()) else null
        val pollen = if (scale != null) ps.filter { (it.diameterUm ?: 0.0) in pollenMinUm..pollenMaxUm && it.circularity > 0.5 } else emptyList()
        return LabResult.Ok(ParticleAnalysis(ps, summary, pollen, issues), issues)
    }

    /** Relative frequency of taxa from (manual or confirmed) labels, % of labelled grains. */
    fun pollenSpectrum(labels: List<PollenLabel>): Map<String, Double> {
        val counted = labels.filter { it.source != LabelSource.MODEL_SUGGESTED }
        if (counted.isEmpty()) return emptyMap()
        return counted.groupingBy { it.taxon }.eachCount().mapValues { 100.0 * it.value / counted.size }
    }

    /**
     * Melissopalynology commonly requires several hundred grains counted for a reliable spectrum;
     * the threshold is configurable by the user (default 300).
     */
    fun isCountSufficient(labels: List<PollenLabel>, minimum: Int = 300) = labels.count { it.source != LabelSource.MODEL_SUGGESTED } >= minimum

}
