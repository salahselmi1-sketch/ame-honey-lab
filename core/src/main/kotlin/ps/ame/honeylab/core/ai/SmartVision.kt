package ps.ame.honeylab.core.ai

import ps.ame.honeylab.core.color.ColorScience
import ps.ame.honeylab.core.color.Rgb
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.image.Components
import ps.ame.honeylab.core.image.Roi
import kotlin.math.max
import kotlin.math.min

data class DetectedRegion(val roi: Roi, val areaFraction: Double, val fill: Double, val confidence: Double)

data class SceneDetection(val honey: DetectedRegion?, val whiteCard: DetectedRegion?, val whiteBalanceGains: DoubleArray?)

/**
 * Automatic scene understanding for honey photos:
 *  - white reference card: the largest bright, unsaturated, rectangular region;
 *  - honey: the largest region of warm hue (yellow/amber/brown) with sufficient saturation;
 *  - white balance gains from the card (makes colours comparable between photos; NOT a full colour calibration).
 */
object SmartVision {
    private const val MAX_SIDE = 240

    fun detect(img: ArgbImage): SceneDetection {
        val step = max(1, max(img.width, img.height) / MAX_SIDE)
        val w = img.width / step; val h = img.height / step
        val white = BooleanArray(w * h); val honey = BooleanArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val c = Rgb.fromArgb(img.pixels[(y * step) * img.width + x * step])
            val hsv = ColorScience.toHsv(c)
            if (hsv.v > 0.75 && hsv.s < 0.12) white[y * w + x] = true
            else if (hsv.h in 12.0..62.0 && hsv.s > 0.30 && hsv.v > 0.12) honey[y * w + x] = true
        }
        fun best(mask: BooleanArray, minFrac: Double): DetectedRegion? {
            val b = Components.label(mask, w, h, (w * h * minFrac).toInt().coerceAtLeast(4)).firstOrNull() ?: return null
            val fill = b.area.toDouble() / (b.width * b.height)
            val frac = b.area.toDouble() / (w * h)
            val conf = (fill.coerceIn(0.0, 1.0) * min(1.0, frac / 0.05)).coerceIn(0.0, 1.0)
            // shrink 10 % inside the bounding box to avoid edges/glass rims
            val mx = (b.width * 0.1).toInt(); val my = (b.height * 0.1).toInt()
            val r = Roi((b.minX + mx) * step, (b.minY + my) * step, max(1, (b.width - 2 * mx) * step), max(1, (b.height - 2 * my) * step))
            return DetectedRegion(r.clampTo(img.width, img.height), frac, fill, conf)
        }
        val card = best(white, 0.005)?.takeIf { it.fill > 0.6 }
        val hon = best(honey, 0.02)
        val gains = card?.let { cr ->
            var r = 0.0; var g = 0.0; var b = 0.0; var n = 0
            val c = cr.roi
            var y = c.y
            while (y < c.y + c.h) { var x = c.x; while (x < c.x + c.w) { val p = Rgb.fromArgb(img.pixels[y * img.width + x]); r += p.r; g += p.g; b += p.b; n++; x += step }; y += step }
            if (n == 0) null else { val m = (r + g + b) / (3 * n); doubleArrayOf(m / (r / n), m / (g / n), m / (b / n)) }
        }
        return SceneDetection(hon, card, gains)
    }

    /** Applies white-balance gains (from the reference card) to a copy of the image. */
    fun whiteBalance(img: ArgbImage, gains: DoubleArray): ArgbImage = ArgbImage(img.width, img.height, IntArray(img.pixels.size) { i ->
        val p = img.pixels[i]
        val r = (((p shr 16) and 0xFF) * gains[0]).toInt().coerceIn(0, 255)
        val g = (((p shr 8) and 0xFF) * gains[1]).toInt().coerceIn(0, 255)
        val b = ((p and 0xFF) * gains[2]).toInt().coerceIn(0, 255)
        (p and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
    })
}
