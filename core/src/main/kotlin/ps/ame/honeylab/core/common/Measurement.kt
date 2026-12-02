package ps.ame.honeylab.core.common

/**
 * How a value was obtained. The app must never present an ESTIMATED value as MEASURED.
 */
enum class Provenance {
    /** Directly measured by an instrument or a calibrated camera method. */
    MEASURED,
    /** Typed in by the user from an external instrument or lab report. */
    ENTERED,
    /** Derived from a model/regression (e.g. moisture from physical properties). */
    ESTIMATED,
    /** Relative index only — not traceable to SI units. */
    RELATIVE_INDEX
}

/**
 * A single quantitative result with its uncertainty and provenance.
 * [uncertainty] is the expanded uncertainty (≈95 %) in the same unit, or null if unknown.
 */
data class Measurement(
    val parameter: Parameter,
    val value: Double,
    val unit: String,
    val provenance: Provenance,
    val uncertainty: Double? = null,
    val method: String = "",
    val calibrated: Boolean = false,
    val temperatureC: Double? = null,
    val timestampMs: Long = 0L,
) {
    init {
        require(value.isFinite()) { "Measurement value must be finite" }
        require(uncertainty == null || (uncertainty.isFinite() && uncertainty >= 0.0)) { "Bad uncertainty" }
    }
}

/** Parameters understood by the inference engine. Keys are stable and used in DB / rules. */
enum class Parameter(val key: String, val defaultUnit: String) {
    MOISTURE("moisture", "%"),
    MOISTURE_ESTIMATED("moisture_est", "%"),
    REFRACTIVE_INDEX("ri", ""),
    DENSITY("density", "g/mL"),
    SPECIFIC_GRAVITY("sg", ""),
    VISCOSITY_DYNAMIC("viscosity", "mPa·s"),
    VISCOSITY_RELATIVE("viscosity_rel", ""),
    COLOR_L("color_L", ""),
    COLOR_A("color_a", ""),
    COLOR_B("color_b", ""),
    PFUND_MM("pfund", "mm"),
    TRANSMITTANCE_REL("transmittance", ""),
    TURBIDITY_INDEX("turbidity", ""),
    IMPURITY_COUNT("impurities", "count"),
    IMPURITY_AREA_FRACTION("impurity_area", "%"),
    CRYSTAL_AREA_FRACTION("crystal_area", "%"),
    BUBBLE_COUNT("bubbles", "count"),
    FOAM_AREA_FRACTION("foam_area", "%"),
    LAYER_COUNT("layers", "count"),
    SPECTRAL_SIMILARITY("spectral_sim", ""),
    FRUCTOSE("fructose", "g/100g"),
    GLUCOSE("glucose", "g/100g"),
    FRUCTOSE_PLUS_GLUCOSE("f_plus_g", "g/100g"),
    SUCROSE("sucrose", "g/100g"),
    FREE_ACIDITY("free_acidity", "meq/kg"),
    PH("ph", ""),
    ELECTRICAL_CONDUCTIVITY("ec", "mS/cm"),
    HMF("hmf", "mg/kg"),
    DIASTASE("diastase", "Schade"),
    WATER_INSOLUBLE("insoluble", "g/100g"),
    PESTICIDE_RESIDUES_FLAG("pesticides", "flag"),
    HEAVY_METALS_FLAG("heavy_metals", "flag"),
    SUGAR_ADULTERATION_TEST("sugar_adulteration", "flag"),
    SAMPLE_TEMPERATURE("temperature", "°C");

    companion object {
        fun fromKey(key: String): Parameter? = entries.firstOrNull { it.key == key }
    }
}

/** Result wrapper that forces callers to handle refusals (insufficient data, no calibration…). */
sealed class LabResult<out T> {
    data class Ok<T>(val value: T, val warnings: List<Issue> = emptyList()) : LabResult<T>()
    data class Refused(val reasons: List<Issue>) : LabResult<Nothing>() {
        constructor(vararg r: Issue) : this(r.toList())
    }

    fun getOrNull(): T? = (this as? Ok<T>)?.value
    val isOk: Boolean get() = this is Ok
}

/**
 * A machine-readable issue. [code] is mapped to a localized string in the app (strings.xml: issue_<code>).
 * [args] are inserted into the localized template.
 */
data class Issue(val code: String, val severity: Severity = Severity.WARNING, val args: List<String> = emptyList()) {
    enum class Severity { INFO, WARNING, BLOCKING }
}

fun blocking(code: String, vararg args: Any) = Issue(code, Issue.Severity.BLOCKING, args.map { it.toString() })
fun warning(code: String, vararg args: Any) = Issue(code, Issue.Severity.WARNING, args.map { it.toString() })
fun info(code: String, vararg args: Any) = Issue(code, Issue.Severity.INFO, args.map { it.toString() })
