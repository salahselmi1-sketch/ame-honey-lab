package ps.ame.honeylab.core.stats

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt
import kotlin.random.Random

/** Special functions and distributions used by the AI modules. */
object Distributions {
    private val LANCZOS = doubleArrayOf(76.18009172947146, -86.50532032941677, 24.01409824083091, -1.231739572450155, 0.1208650973866179e-2, -0.5395239384953e-5)

    fun lnGamma(x: Double): Double {
        var y = x
        val tmp = x + 5.5 - (x + 0.5) * ln(x + 5.5)
        var ser = 1.000000000190015
        for (c in LANCZOS) { y += 1.0; ser += c / y }
        return -tmp + ln(2.5066282746310005 * ser / x)
    }

    /** Regularized lower incomplete gamma P(a, x). */
    fun gammaP(a: Double, x: Double): Double {
        require(a > 0) { "a must be > 0" }
        if (x <= 0) return 0.0
        return if (x < a + 1) {
            var sum = 1.0 / a; var del = sum; var ap = a
            for (n in 1..500) { ap += 1; del *= x / ap; sum += del; if (abs(del) < abs(sum) * 1e-15) break }
            sum * exp(-x + a * ln(x) - lnGamma(a))
        } else 1.0 - gammaQcf(a, x)
    }

    private fun gammaQcf(a: Double, x: Double): Double {
        val fpmin = 1e-300
        var b = x + 1 - a; var c = 1 / fpmin; var d = 1 / b; var h = d
        for (i in 1..500) {
            val an = -i * (i - a); b += 2
            d = an * d + b; if (abs(d) < fpmin) d = fpmin
            c = b + an / c; if (abs(c) < fpmin) c = fpmin
            d = 1 / d; val del = d * c; h *= del
            if (abs(del - 1) < 1e-15) break
        }
        return exp(-x + a * ln(x) - lnGamma(a)) * h
    }

    /** Chi-square CDF with k degrees of freedom. */
    fun chiSquareCdf(x: Double, k: Int): Double = gammaP(k / 2.0, x / 2.0)

    /** Upper tail probability (p-value) of a chi-square statistic. */
    fun chiSquareSf(x: Double, k: Int): Double = 1.0 - chiSquareCdf(x, k)

    fun normalPdfLog(x: Double, mean: Double, variance: Double): Double =
        -0.5 * ln(2 * Math.PI * variance) - (x - mean) * (x - mean) / (2 * variance)

    /** Standard normal sample (Box–Muller). */
    fun gaussian(rnd: Random): Double {
        var u = 0.0
        while (u <= 1e-300) u = rnd.nextDouble()
        val v = rnd.nextDouble()
        return sqrt(-2 * ln(u)) * kotlin.math.cos(2 * Math.PI * v)
    }

    fun percentile(sorted: DoubleArray, p: Double): Double {
        require(sorted.isNotEmpty())
        val idx = p * (sorted.size - 1)
        val lo = idx.toInt(); val hi = minOf(lo + 1, sorted.size - 1)
        return sorted[lo] + (idx - lo) * (sorted[hi] - sorted[lo])
    }
}

object Matrix {
    fun inverse(a: Array<DoubleArray>): Array<DoubleArray> {
        val n = a.size
        val cols = Array(n) { j -> LinearAlgebra.solve(a, DoubleArray(n) { if (it == j) 1.0 else 0.0 }) }
        return Array(n) { i -> DoubleArray(n) { j -> cols[j][i] } }
    }

    fun quadForm(x: DoubleArray, m: Array<DoubleArray>): Double {
        var s = 0.0
        for (i in x.indices) for (j in x.indices) s += x[i] * m[i][j] * x[j]
        return s
    }
}
