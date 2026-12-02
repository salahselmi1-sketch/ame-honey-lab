package ps.ame.honeylab.core.image

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Packed ARGB image (same layout as android.graphics.Bitmap.getPixels). */
class ArgbImage(val width: Int, val height: Int, val pixels: IntArray) {
    init { require(pixels.size == width * height) { "pixel buffer size mismatch" } }

    fun crop(r: Roi): ArgbImage {
        val c = r.clampTo(width, height)
        val out = IntArray(c.w * c.h)
        for (y in 0 until c.h) System.arraycopy(pixels, (c.y + y) * width + c.x, out, y * c.w, c.w)
        return ArgbImage(c.w, c.h, out)
    }

    fun toGray(): GrayImage {
        val g = FloatArray(width * height)
        for (i in pixels.indices) {
            val p = pixels[i]
            g[i] = 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF)
        }
        return GrayImage(width, height, g)
    }
}

data class Roi(val x: Int, val y: Int, val w: Int, val h: Int) {
    fun clampTo(width: Int, height: Int): Roi {
        val nx = x.coerceIn(0, width - 1); val ny = y.coerceIn(0, height - 1)
        return Roi(nx, ny, w.coerceIn(1, width - nx), h.coerceIn(1, height - ny))
    }
    val area get() = w * h
}

/** Grayscale float image, values 0..255. */
class GrayImage(val width: Int, val height: Int, val data: FloatArray) {
    init { require(data.size == width * height) }

    operator fun get(x: Int, y: Int) = data[y * width + x]

    fun mean(): Double { var s = 0.0; for (v in data) s += v; return s / data.size }

    fun std(): Double {
        val m = mean(); var s = 0.0
        for (v in data) s += (v - m) * (v - m)
        return sqrt(s / data.size)
    }

    fun histogram(): IntArray {
        val h = IntArray(256)
        for (v in data) h[v.toInt().coerceIn(0, 255)]++
        return h
    }

    /** Box blur via integral image; radius r → (2r+1)² window. */
    fun boxBlur(r: Int): GrayImage {
        val ii = DoubleArray((width + 1) * (height + 1))
        val w1 = width + 1
        for (y in 0 until height) {
            var row = 0.0
            for (x in 0 until width) {
                row += data[y * width + x]
                ii[(y + 1) * w1 + x + 1] = ii[y * w1 + x + 1] + row
            }
        }
        val out = FloatArray(data.size)
        for (y in 0 until height) for (x in 0 until width) {
            val x0 = max(0, x - r); val y0 = max(0, y - r)
            val x1 = min(width - 1, x + r); val y1 = min(height - 1, y + r)
            val s = ii[(y1 + 1) * w1 + x1 + 1] - ii[y0 * w1 + x1 + 1] - ii[(y1 + 1) * w1 + x0] + ii[y0 * w1 + x0]
            out[y * width + x] = (s / ((x1 - x0 + 1) * (y1 - y0 + 1))).toFloat()
        }
        return GrayImage(width, height, out)
    }

    /** Variance of the 4-neighbour Laplacian — standard focus/sharpness measure. */
    fun laplacianVariance(): Double {
        if (width < 3 || height < 3) return 0.0
        var s = 0.0; var s2 = 0.0; var n = 0
        for (y in 1 until height - 1) for (x in 1 until width - 1) {
            val l = (data[(y - 1) * width + x] + data[(y + 1) * width + x] + data[y * width + x - 1] + data[y * width + x + 1] - 4 * data[y * width + x]).toDouble()
            s += l; s2 += l * l; n++
        }
        val m = s / n
        return s2 / n - m * m
    }

    /** Local standard deviation in a (2r+1)² window — used as a texture measure. */
    fun localStd(r: Int): GrayImage {
        val m = boxBlur(r)
        val sq = GrayImage(width, height, FloatArray(data.size) { data[it] * data[it] }).boxBlur(r)
        return GrayImage(width, height, FloatArray(data.size) { sqrt(max(0f, sq.data[it] - m.data[it] * m.data[it])) })
    }

    fun rowMeans(): DoubleArray = DoubleArray(height) { y -> var s = 0.0; for (x in 0 until width) s += data[y * width + x]; s / width }

    fun meanAbsDiff(other: GrayImage): Double {
        require(other.width == width && other.height == height)
        var s = 0.0
        for (i in data.indices) s += abs(data[i] - other.data[i])
        return s / data.size
    }

    /** Nearest-neighbour downscale so the longer side ≤ maxSide (keeps processing fast on phones). */
    fun downscale(maxSide: Int): GrayImage {
        val f = max(width, height).toDouble() / maxSide
        if (f <= 1.0) return this
        val nw = (width / f).toInt().coerceAtLeast(1); val nh = (height / f).toInt().coerceAtLeast(1)
        return GrayImage(nw, nh, FloatArray(nw * nh) { i ->
            val x = ((i % nw) * f).toInt().coerceAtMost(width - 1); val y = ((i / nw) * f).toInt().coerceAtMost(height - 1)
            data[y * width + x]
        })
    }
}

object Threshold {
    /** Otsu's method on a 256-bin histogram. */
    fun otsu(hist: IntArray): Int {
        val total = hist.sum().toDouble()
        var sum = 0.0
        for (i in 0 until 256) sum += i * hist[i].toDouble()
        var sumB = 0.0; var wB = 0.0; var best = 0.0; var thr = 0
        for (t in 0 until 256) {
            wB += hist[t]; if (wB == 0.0) continue
            val wF = total - wB; if (wF == 0.0) break
            sumB += t * hist[t].toDouble()
            val mB = sumB / wB; val mF = (sum - sumB) / wF
            val between = wB * wF * (mB - mF) * (mB - mF)
            if (between > best) { best = between; thr = t }
        }
        return thr
    }
}

/** A connected blob found in a binary mask. */
data class Blob(
    val label: Int,
    val area: Int,
    val minX: Int, val minY: Int, val maxX: Int, val maxY: Int,
    val cx: Double, val cy: Double,
    val perimeter: Int,
) {
    val width get() = maxX - minX + 1
    val height get() = maxY - minY + 1
    /** Equivalent circular diameter in pixels. */
    val equivalentDiameter get() = 2.0 * sqrt(area / Math.PI)
    /** 4πA/P² (1 = circle). Pixel-perimeter approximation; capped at 1. */
    val circularity get() = if (perimeter == 0) 0.0 else min(1.0, 4 * Math.PI * area / (perimeter.toDouble() * perimeter))
    val aspectRatio get() = max(width, height).toDouble() / min(width, height)
}

object Components {
    /** 8-connected component labelling (two-pass with union-find). */
    fun label(mask: BooleanArray, width: Int, height: Int, minArea: Int = 1): List<Blob> {
        require(mask.size == width * height)
        val labels = IntArray(mask.size)
        var par = IntArray(64)
        var next = 1
        fun root(a: Int): Int { var x = a; while (par[x] != x) { par[x] = par[par[x]]; x = par[x] }; return x }
        val neigh = IntArray(4)
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            if (!mask[i]) continue
            neigh[0] = if (x > 0) labels[i - 1] else 0
            neigh[1] = if (y > 0 && x > 0) labels[i - width - 1] else 0
            neigh[2] = if (y > 0) labels[i - width] else 0
            neigh[3] = if (y > 0 && x < width - 1) labels[i - width + 1] else 0
            var l = 0
            for (n in neigh) if (n != 0) l = if (l == 0) n else min(l, n)
            if (l == 0) {
                if (next >= par.size) par = par.copyOf(par.size * 2)
                l = next; par[next] = next; next++
            }
            labels[i] = l
            for (n in neigh) if (n != 0 && n != l) {
                val ra = root(n); val rb = root(l)
                if (ra != rb) par[max(ra, rb)] = min(ra, rb)
            }
        }
        val area = HashMap<Int, IntArray>() // area, minX, minY, maxX, maxY, perimeter
        val sx = HashMap<Int, DoubleArray>()
        for (y in 0 until height) for (x in 0 until width) {
            val i = y * width + x
            if (labels[i] == 0) continue
            val r = root(labels[i]); labels[i] = r
            val a = area.getOrPut(r) { intArrayOf(0, x, y, x, y, 0) }
            a[0]++; a[1] = min(a[1], x); a[2] = min(a[2], y); a[3] = max(a[3], x); a[4] = max(a[4], y)
            val isEdge = x == 0 || y == 0 || x == width - 1 || y == height - 1 ||
                !mask[i - 1] || !mask[i + 1] || !mask[i - width] || !mask[i + width]
            if (isEdge) a[5]++
            val s = sx.getOrPut(r) { DoubleArray(2) }
            s[0] += x; s[1] += y
        }
        return area.entries.filter { it.value[0] >= minArea }.map { (k, a) ->
            val s = sx[k]!!
            Blob(k, a[0], a[1], a[2], a[3], a[4], s[0] / a[0], s[1] / a[0], a[5])
        }.sortedByDescending { it.area }
    }
}
