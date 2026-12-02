package ps.ame.honeylab.core.stats

import kotlin.math.abs
import kotlin.math.sqrt

/** Descriptive statistics for repeated measurements. */
data class Summary(
    val n: Int,
    val mean: Double,
    val sd: Double,
    val sem: Double,
    /** Half-width of the 95 % confidence interval of the mean (Student t). NaN when n < 2. */
    val ci95: Double,
    val min: Double,
    val max: Double,
) {
    /** Relative standard deviation in %. */
    val rsdPercent: Double get() = if (mean != 0.0) 100.0 * sd / abs(mean) else Double.NaN
}

object Statistics {

    fun mean(x: DoubleArray): Double {
        require(x.isNotEmpty()) { "empty" }
        var s = 0.0
        for (v in x) s += v
        return s / x.size
    }

    /** Sample standard deviation (n-1). */
    fun sd(x: DoubleArray): Double {
        if (x.size < 2) return Double.NaN
        val m = mean(x)
        var s = 0.0
        for (v in x) s += (v - m) * (v - m)
        return sqrt(s / (x.size - 1))
    }

    fun summarize(x: DoubleArray): Summary {
        require(x.isNotEmpty()) { "empty" }
        val m = mean(x)
        val s = sd(x)
        val sem = if (x.size >= 2) s / sqrt(x.size.toDouble()) else Double.NaN
        val ci = if (x.size >= 2) tCritical95(x.size - 1) * sem else Double.NaN
        return Summary(x.size, m, s, sem, ci, x.min(), x.max())
    }

    private val T95 = doubleArrayOf(
        12.706, 4.303, 3.182, 2.776, 2.571, 2.447, 2.365, 2.306, 2.262, 2.228,
        2.201, 2.179, 2.160, 2.145, 2.131, 2.120, 2.110, 2.101, 2.093, 2.086,
        2.080, 2.074, 2.069, 2.064, 2.060, 2.056, 2.052, 2.048, 2.045, 2.042
    )

    /** Two-sided 95 % Student t critical value. */
    fun tCritical95(df: Int): Double {
        require(df >= 1)
        return when {
            df <= 30 -> T95[df - 1]
            df <= 40 -> 2.021
            df <= 60 -> 2.000
            df <= 120 -> 1.980
            else -> 1.960
        }
    }

    /** Pearson correlation coefficient. */
    fun pearson(a: DoubleArray, b: DoubleArray): Double {
        require(a.size == b.size && a.size >= 2)
        val ma = mean(a); val mb = mean(b)
        var sab = 0.0; var saa = 0.0; var sbb = 0.0
        for (i in a.indices) {
            val da = a[i] - ma; val db = b[i] - mb
            sab += da * db; saa += da * da; sbb += db * db
        }
        if (saa == 0.0 || sbb == 0.0) return Double.NaN
        return sab / sqrt(saa * sbb)
    }

    /** Robust outlier flags using the median absolute deviation (modified z-score > 3.5). */
    fun madOutliers(x: DoubleArray): BooleanArray {
        if (x.size < 3) return BooleanArray(x.size)
        val med = median(x)
        val mad = median(DoubleArray(x.size) { abs(x[it] - med) })
        if (mad == 0.0) return BooleanArray(x.size) { x[it] != med }
        return BooleanArray(x.size) { 0.6745 * abs(x[it] - med) / mad > 3.5 }
    }

    fun median(x: DoubleArray): Double {
        require(x.isNotEmpty())
        val s = x.sortedArray()
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else 0.5 * (s[n / 2 - 1] + s[n / 2])
    }
}

/** Ordinary least-squares linear fit y = a + b·x with standard errors. */
data class LinearFit(
    val intercept: Double,
    val slope: Double,
    val r2: Double,
    val n: Int,
    /** Residual standard error. */
    val se: Double,
    val seSlope: Double,
    val seIntercept: Double,
    private val xMean: Double,
    private val sxx: Double,
) {
    fun predict(x: Double) = intercept + slope * x

    /** 95 % prediction interval half-width for a new single observation at x. */
    fun predictionHalfWidth(x: Double): Double {
        if (n < 3) return Double.NaN
        val t = Statistics.tCritical95(n - 2)
        return t * se * sqrt(1.0 + 1.0 / n + (x - xMean) * (x - xMean) / sxx)
    }

    /** Inverse prediction: x for a given y (used for calibration curves). */
    fun inverse(y: Double): Double {
        require(slope != 0.0) { "zero slope" }
        return (y - intercept) / slope
    }

    companion object {
        fun fit(x: DoubleArray, y: DoubleArray): LinearFit {
            require(x.size == y.size) { "size mismatch" }
            require(x.size >= 2) { "need at least 2 points" }
            val n = x.size
            val mx = Statistics.mean(x); val my = Statistics.mean(y)
            var sxx = 0.0; var sxy = 0.0; var syy = 0.0
            for (i in 0 until n) {
                sxx += (x[i] - mx) * (x[i] - mx)
                sxy += (x[i] - mx) * (y[i] - my)
                syy += (y[i] - my) * (y[i] - my)
            }
            require(sxx > 0.0) { "x values are all identical" }
            val b = sxy / sxx
            val a = my - b * mx
            var sse = 0.0
            for (i in 0 until n) {
                val r = y[i] - (a + b * x[i]); sse += r * r
            }
            val r2 = if (syy == 0.0) 1.0 else 1.0 - sse / syy
            val se = if (n > 2) sqrt(sse / (n - 2)) else Double.NaN
            val seB = if (n > 2) se / sqrt(sxx) else Double.NaN
            val seA = if (n > 2) se * sqrt(1.0 / n + mx * mx / sxx) else Double.NaN
            return LinearFit(a, b, r2, n, se, seB, seA, mx, sxx)
        }
    }
}

/** Least-squares polynomial fit (used for wavelength calibration and kinematics). */
class PolynomialFit private constructor(val coefficients: DoubleArray, val rmse: Double) {
    val degree get() = coefficients.size - 1

    fun eval(x: Double): Double {
        var r = 0.0
        for (i in coefficients.indices.reversed()) r = r * x + coefficients[i]
        return r
    }

    fun derivative(x: Double): Double {
        var d = 0.0
        var p = 1.0
        for (i in 1 until coefficients.size) { d += i * coefficients[i] * p; p *= x }
        return d
    }

    companion object {
        fun fit(x: DoubleArray, y: DoubleArray, degree: Int): PolynomialFit {
            require(x.size == y.size)
            require(degree >= 0)
            require(x.size >= degree + 1) { "need at least ${degree + 1} points" }
            val m = degree + 1
            val ata = Array(m) { DoubleArray(m) }
            val aty = DoubleArray(m)
            for (k in x.indices) {
                val pw = DoubleArray(2 * m)
                pw[0] = 1.0
                for (j in 1 until 2 * m) pw[j] = pw[j - 1] * x[k]
                for (i in 0 until m) {
                    aty[i] += pw[i] * y[k]
                    for (j in 0 until m) ata[i][j] += pw[i + j]
                }
            }
            val c = LinearAlgebra.solve(ata, aty)
            var sse = 0.0
            val f = PolynomialFit(c, 0.0)
            for (k in x.indices) { val r = y[k] - f.eval(x[k]); sse += r * r }
            return PolynomialFit(c, sqrt(sse / x.size))
        }
    }
}

object LinearAlgebra {
    /** Gaussian elimination with partial pivoting. Throws if singular. */
    fun solve(a0: Array<DoubleArray>, b0: DoubleArray): DoubleArray {
        val n = b0.size
        val a = Array(n) { a0[it].copyOf() }
        val b = b0.copyOf()
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
            require(abs(a[piv][col]) > 1e-12) { "singular matrix" }
            if (piv != col) {
                val t = a[piv]; a[piv] = a[col]; a[col] = t
                val tb = b[piv]; b[piv] = b[col]; b[col] = tb
            }
            for (r in col + 1 until n) {
                val f = a[r][col] / a[col][col]
                if (f == 0.0) continue
                for (c in col until n) a[r][c] -= f * a[col][c]
                b[r] -= f * b[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (c in r + 1 until n) s -= a[r][c] * x[c]
            x[r] = s / a[r][r]
        }
        return x
    }

    /**
     * Multiple linear regression y = X·β (X should include a column of ones for an intercept).
     * Returns β.
     */
    fun leastSquares(x: Array<DoubleArray>, y: DoubleArray): DoubleArray {
        require(x.size == y.size && x.isNotEmpty())
        val p = x[0].size
        require(x.size >= p) { "underdetermined" }
        val xtx = Array(p) { DoubleArray(p) }
        val xty = DoubleArray(p)
        for (k in x.indices) for (i in 0 until p) {
            xty[i] += x[k][i] * y[k]
            for (j in 0 until p) xtx[i][j] += x[k][i] * x[k][j]
        }
        // tiny ridge for numerical stability
        for (i in 0 until p) xtx[i][i] += 1e-12
        return solve(xtx, xty)
    }
}
