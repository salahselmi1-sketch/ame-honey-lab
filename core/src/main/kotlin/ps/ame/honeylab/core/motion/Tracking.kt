package ps.ame.honeylab.core.motion

import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.image.Components
import ps.ame.honeylab.core.image.GrayImage
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.stats.LinearFit
import ps.ame.honeylab.core.stats.PolynomialFit
import ps.ame.honeylab.core.stats.Statistics
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

data class TrackPoint(val tS: Double, val xPx: Double, val yPx: Double, val diameterPx: Double)

data class Kinematics(
    /** Mean velocity over the fitted segment, mm/s (positive along the motion axis). */
    val velocityMmS: Double,
    /** 95 % CI half-width of velocity. */
    val velocityCi95: Double,
    val accelerationMmS2: Double,
    val distanceMm: Double,
    val durationS: Double,
    /** Ratio of velocities second-half/first-half — ≈1 means terminal (constant) velocity. */
    val terminalRatio: Double,
    val r2: Double,
    val points: Int,
)

object Kinematic {
    /** Fits position (mm) vs time along one axis. */
    fun fromPositions(t: DoubleArray, posMm: DoubleArray): LabResult<Kinematics> {
        if (t.size < 6) return LabResult.Refused(blocking("track_too_short", 6))
        val lin = LinearFit.fit(t, posMm)
        val quad = PolynomialFit.fit(t, posMm, 2)
        val h = t.size / 2
        val v1 = LinearFit.fit(t.copyOfRange(0, h), posMm.copyOfRange(0, h)).slope
        val v2 = LinearFit.fit(t.copyOfRange(h, t.size), posMm.copyOfRange(h, t.size)).slope
        val ci = if (lin.n > 2) Statistics.tCritical95(lin.n - 2) * lin.seSlope else Double.NaN
        return LabResult.Ok(
            Kinematics(
                velocityMmS = lin.slope, velocityCi95 = ci,
                accelerationMmS2 = 2 * quad.coefficients[2],
                distanceMm = abs(posMm.last() - posMm.first()), durationS = t.last() - t.first(),
                terminalRatio = if (v1 != 0.0) v2 / v1 else Double.NaN, r2 = lin.r2, points = t.size,
            )
        )
    }
}

enum class Polarity { DARKER, BRIGHTER, ANY }

/**
 * Tracks a single moving object (falling ball, rising bubble) through frames.
 * The static background is estimated as the per-pixel median of the frames, so the moving object disappears from it.
 */
object BlobTracker {
    fun medianBackground(frames: List<GrayImage>, maxFrames: Int = 15): GrayImage {
        val step = (frames.size / maxFrames).coerceAtLeast(1)
        val pick = frames.indices.step(step).map { frames[it] }
        val w = frames[0].width; val h = frames[0].height
        val buf = FloatArray(pick.size)
        return GrayImage(w, h, FloatArray(w * h) { i ->
            for (k in pick.indices) buf[k] = pick[k].data[i]
            buf.sort(); buf[buf.size / 2]
        })
    }

    fun track(frames: List<GrayImage>, timesS: DoubleArray, roi: Roi? = null, polarity: Polarity = Polarity.ANY, minArea: Int = 8, thr: Float = 25f): LabResult<List<TrackPoint>> {
        if (frames.size < 6 || frames.size != timesS.size) return LabResult.Refused(blocking("track_too_short", 6))
        val w = frames[0].width; val h = frames[0].height
        if (frames.any { it.width != w || it.height != h }) return LabResult.Refused(blocking("frame_size_mismatch"))
        val bg = medianBackground(frames)
        val r = (roi ?: Roi(0, 0, w, h)).clampTo(w, h)
        val out = ArrayList<TrackPoint>()
        var last: TrackPoint? = null
        for ((k, f) in frames.withIndex()) {
            val mask = BooleanArray(r.w * r.h)
            for (y in 0 until r.h) for (x in 0 until r.w) {
                val d = f[r.x + x, r.y + y] - bg[r.x + x, r.y + y]
                mask[y * r.w + x] = when (polarity) {
                    Polarity.DARKER -> d < -thr
                    Polarity.BRIGHTER -> d > thr
                    Polarity.ANY -> abs(d) > thr
                }
            }
            val blobs = Components.label(mask, r.w, r.h, minArea)
            if (blobs.isEmpty()) continue
            val pick = if (last == null) blobs.first() else blobs.minBy {
                val dx = it.cx + r.x - last!!.xPx; val dy = it.cy + r.y - last!!.yPx; dx * dx + dy * dy
            }
            val p = TrackPoint(timesS[k], pick.cx + r.x, pick.cy + r.y, pick.equivalentDiameter)
            out += p; last = p
        }
        if (out.size < 6) return LabResult.Refused(blocking("object_lost"))
        return LabResult.Ok(out)
    }

    /** Position along the dominant motion axis in mm. */
    fun axisPositionsMm(points: List<TrackPoint>, mmPerPixel: Double): DoubleArray {
        val dx = points.last().xPx - points.first().xPx; val dy = points.last().yPx - points.first().yPx
        val len = sqrt(dx * dx + dy * dy).coerceAtLeast(1e-9)
        val ux = dx / len; val uy = dy / len
        return DoubleArray(points.size) { ((points[it].xPx - points[0].xPx) * ux + (points[it].yPx - points[0].yPx) * uy) * mmPerPixel }
    }
}

/** Flow-front tracking on an inclined plate (honey vs. a reference frame of the empty plate). */
object FlowFrontTracker {
    /**
     * @param flowDownImage true if honey flows toward increasing y in the image.
     * @return front position (px) per frame, NaN where not found.
     */
    fun frontPositions(frames: List<GrayImage>, emptyPlate: GrayImage, flowDownImage: Boolean = true, thr: Float = 20f, minLineFraction: Double = 0.03): DoubleArray {
        val w = emptyPlate.width; val h = emptyPlate.height
        return DoubleArray(frames.size) { k ->
            val f = frames[k]
            var front = Double.NaN
            val ys = if (flowDownImage) (h - 1 downTo 0) else (0 until h)
            for (y in ys) {
                var c = 0
                for (x in 0 until w) if (abs(f[x, y] - emptyPlate[x, y]) > thr) c++
                if (c >= w * minLineFraction) { front = y.toDouble(); break }
            }
            if (!flowDownImage && !front.isNaN()) front = (h - 1 - front)
            front
        }
    }
}

/** Phone inclination from the gravity vector (accelerometer / gravity sensor), degrees. */
object Inclination {
    data class Angles(val tiltFromHorizontalDeg: Double, val pitchDeg: Double, val rollDeg: Double)

    fun fromGravity(x: Double, y: Double, z: Double): Angles {
        val g = sqrt(x * x + y * y + z * z)
        require(g > 1e-6) { "zero gravity vector" }
        val tilt = Math.toDegrees(acos((z / g).coerceIn(-1.0, 1.0)))
        val pitch = Math.toDegrees(atan2(-y, sqrt(x * x + z * z)))
        val roll = Math.toDegrees(atan2(x, z))
        return Angles(tilt, pitch, roll)
    }

    /** Stability: standard deviation of tilt over a window must be below [maxSdDeg]. */
    fun isStable(tiltSamples: DoubleArray, maxSdDeg: Double = 0.3): Boolean =
        tiltSamples.size >= 5 && Statistics.sd(tiltSamples) <= maxSdDeg

}
