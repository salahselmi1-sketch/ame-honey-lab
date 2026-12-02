package ps.ame.honeylab.core.common

/** Unit conversions. All functions are pure and covered by unit tests. */
object Units {
    const val G = 9.80665 // standard gravity, m/s²

    // Viscosity
    fun paSToMPaS(v: Double) = v * 1000.0
    fun mPaSToPaS(v: Double) = v / 1000.0
    /** 1 cP = 1 mPa·s */
    fun cPToMPaS(v: Double) = v
    fun poiseToPaS(v: Double) = v / 10.0

    // Temperature
    fun cToK(c: Double) = c + 273.15
    fun kToC(k: Double) = k - 273.15
    fun cToF(c: Double) = c * 9.0 / 5.0 + 32.0
    fun fToC(f: Double) = (f - 32.0) * 5.0 / 9.0

    // Density
    fun gPerMlToKgPerM3(v: Double) = v * 1000.0
    fun kgPerM3ToGPerMl(v: Double) = v / 1000.0

    // Length / volume / mass
    fun mmToM(v: Double) = v / 1000.0
    fun mToMm(v: Double) = v * 1000.0
    fun umToM(v: Double) = v * 1e-6
    fun mlToM3(v: Double) = v * 1e-6
    fun gToKg(v: Double) = v / 1000.0
}
