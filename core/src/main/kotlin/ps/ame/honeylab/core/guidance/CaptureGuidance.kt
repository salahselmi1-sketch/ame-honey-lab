package ps.ame.honeylab.core.guidance

import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.common.info
import ps.ame.honeylab.core.common.warning
import ps.ame.honeylab.core.image.GrayImage
import ps.ame.honeylab.core.image.Roi
import kotlin.math.abs

/** Live inputs gathered by the camera/sensor layer for one analysed preview frame. */
data class FrameObservation(
    val gray: GrayImage,
    val previous: GrayImage?,
    /** Tilt from horizontal (deg) from the gravity sensor, null if unavailable. */
    val tiltDeg: Double?,
    /** Recent angular speed magnitude (rad/s) from the gyroscope, null if unavailable. */
    val gyroRadS: Double?,
    /** Ambient light (lux) if the sensor exists. */
    val lux: Double?,
    val sampleRoi: Roi?,
    val referenceRoi: Roi?,
    /** Distance check: expected and measured pixel length of a calibration marker, if any. */
    val markerExpectedPx: Double? = null,
    val markerMeasuredPx: Double? = null,
)

data class GuidanceConfig(
    val requiredTiltDeg: Double? = null,
    val tiltToleranceDeg: Double = 1.5,
    val maxGyroRadS: Double = 0.05,
    val maxFrameDiff: Double = 3.0,
    val minMean: Double = 40.0,
    val maxMean: Double = 220.0,
    val maxClippedFraction: Double = 0.02,
    val minSharpness: Double = 15.0,
    val requireReference: Boolean = true,
    val distanceTolerance: Double = 0.05,
)

/**
 * Evaluates a preview frame and returns issues. Codes map to localized text + voice prompts
 * (strings: guide_<code>). BLOCKING issues pause the measurement.
 */
object CaptureGuidance {
    fun evaluate(o: FrameObservation, c: GuidanceConfig = GuidanceConfig()): List<Issue> {
        val out = ArrayList<Issue>()
        val g = o.gray
        // Orientation
        if (c.requiredTiltDeg != null) {
            if (o.tiltDeg == null) out += blocking("tilt_sensor_unavailable")
            else if (abs(o.tiltDeg - c.requiredTiltDeg) > c.tiltToleranceDeg) out += blocking("adjust_tilt", "%.1f".format(o.tiltDeg), "%.1f".format(c.requiredTiltDeg))
        }
        // Stability
        if (o.gyroRadS != null && o.gyroRadS > c.maxGyroRadS) out += blocking("hold_still")
        if (o.previous != null && o.previous.width == g.width && o.previous.height == g.height && g.meanAbsDiff(o.previous) > c.maxFrameDiff) out += blocking("scene_moving")
        // Exposure
        val mean = g.mean()
        if (mean < c.minMean) out += blocking("too_dark")
        if (mean > c.maxMean) out += blocking("too_bright")
        val clipped = g.data.count { it >= 250f }.toDouble() / g.data.size
        if (clipped > c.maxClippedFraction) out += warning("reflections_or_glare", "%.1f".format(100 * clipped))
        if (o.lux != null && o.lux < 50) out += info("ambient_light_low")
        // Focus
        if (g.laplacianVariance() < c.minSharpness) out += blocking("out_of_focus")
        // Sample and reference visible
        if (o.sampleRoi == null) out += blocking("sample_not_marked")
        else {
            val s = roiStats(g, o.sampleRoi)
            if (s.second < 2.0 && s.first > 245) out += blocking("sample_not_visible")
            // Shadows: strong left/right brightness imbalance inside the sample ROI
            if (shadowImbalance(g, o.sampleRoi) > 0.35) out += warning("shadow_on_sample")
        }
        if (c.requireReference && o.referenceRoi == null) out += blocking("reference_not_marked")
        // Distance via calibration marker
        if (o.markerExpectedPx != null && o.markerMeasuredPx != null) {
            val rel = abs(o.markerMeasuredPx - o.markerExpectedPx) / o.markerExpectedPx
            if (rel > c.distanceTolerance) out += blocking(if (o.markerMeasuredPx < o.markerExpectedPx) "move_closer" else "move_away")
        }
        return out
    }

    private fun roiStats(g: GrayImage, r: Roi): Pair<Double, Double> {
        val c = r.clampTo(g.width, g.height)
        var s = 0.0; var s2 = 0.0; val n = c.area
        for (y in c.y until c.y + c.h) for (x in c.x until c.x + c.w) { val v = g[x, y].toDouble(); s += v; s2 += v * v }
        val m = s / n
        return m to kotlin.math.sqrt((s2 / n - m * m).coerceAtLeast(0.0))
    }

    private fun shadowImbalance(g: GrayImage, r: Roi): Double {
        val c = r.clampTo(g.width, g.height)
        if (c.w < 4) return 0.0
        val left = roiStats(g, Roi(c.x, c.y, c.w / 2, c.h)).first
        val right = roiStats(g, Roi(c.x + c.w / 2, c.y, c.w - c.w / 2, c.h)).first
        val mx = maxOf(left, right)
        return if (mx <= 0) 0.0 else abs(left - right) / mx
    }
}
