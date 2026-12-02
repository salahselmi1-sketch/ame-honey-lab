package ps.ame.honeylab.core.standards

import ps.ame.honeylab.core.common.Parameter

enum class LimitOp { MAX, MIN }

/** Scope a limit applies to. More specific scopes override GENERAL. */
enum class HoneyScope(val specificity: Int) {
    GENERAL(0), BLOSSOM(1), HONEYDEW(1), HEATHER_CALLUNA(2), PRESSED(2), TROPICAL_ORIGIN(2),
    LOW_ENZYME(2), SUCROSE_EXCEPTION_10(2), SUCROSE_EXCEPTION_15(2), EC_EXCEPTION_HIGH(2)
}

data class ReferenceLimit(
    val id: String,
    val parameter: Parameter,
    val op: LimitOp,
    val value: Double,
    val unit: String,
    val scope: HoneyScope,
    val source: String,
    val edition: String,
    val clause: String,
    val noteEn: String = "",
    val noteAr: String = "",
    /** Must be set to true by the administrator after checking the official text. */
    val verified: Boolean = false,
    val enabled: Boolean = true,
)

data class LimitCheck(val limit: ReferenceLimit, val value: Double, val pass: Boolean)

/**
 * Seed values transcribed from the standards named in [ReferenceLimit.source].
 * They are shipped as UNVERIFIED: the administrator must confirm each one against the official text in force
 * (and add Palestinian national standard values) from the "Scientific standards" screen.
 */
object StandardsSeed {
    private const val CODEX = "Codex Alimentarius CXS 12-1981"
    private const val CODEX_ED = "Rev. 2001 (verify current amendment)"
    private const val EU = "Council Directive 2001/110/EC, Annex II"
    private const val EU_ED = "2001 (consolidated text — verify)"

    val limits: List<ReferenceLimit> = listOf(
        ReferenceLimit("codex_moisture_general", Parameter.MOISTURE, LimitOp.MAX, 20.0, "g/100g", HoneyScope.GENERAL, CODEX, CODEX_ED, "3.2.1"),
        ReferenceLimit("codex_moisture_heather", Parameter.MOISTURE, LimitOp.MAX, 23.0, "g/100g", HoneyScope.HEATHER_CALLUNA, CODEX, CODEX_ED, "3.2.1", "Heather honey (Calluna)", "عسل الخلنج (Calluna)"),
        ReferenceLimit("codex_fg_blossom", Parameter.FRUCTOSE_PLUS_GLUCOSE, LimitOp.MIN, 60.0, "g/100g", HoneyScope.BLOSSOM, CODEX, CODEX_ED, "3.2.2"),
        ReferenceLimit("codex_fg_honeydew", Parameter.FRUCTOSE_PLUS_GLUCOSE, LimitOp.MIN, 45.0, "g/100g", HoneyScope.HONEYDEW, CODEX, CODEX_ED, "3.2.2", "Honeydew honey and blends with blossom honey", "عسل الندوة العسلية وخلطاته مع عسل الأزهار"),
        ReferenceLimit("codex_sucrose_general", Parameter.SUCROSE, LimitOp.MAX, 5.0, "g/100g", HoneyScope.GENERAL, CODEX, CODEX_ED, "3.2.3"),
        ReferenceLimit("codex_sucrose_10", Parameter.SUCROSE, LimitOp.MAX, 10.0, "g/100g", HoneyScope.SUCROSE_EXCEPTION_10, CODEX, CODEX_ED, "3.2.3",
            "Alfalfa, Citrus, False acacia (Robinia), French honeysuckle, Menzies banksia, Red gum, Leatherwood, Eucryphia", "البرسيم الحجازي، الحمضيات، الأكاسيا الكاذبة (روبينيا)، وأنواع أخرى محددة في المعيار"),
        ReferenceLimit("codex_sucrose_15", Parameter.SUCROSE, LimitOp.MAX, 15.0, "g/100g", HoneyScope.SUCROSE_EXCEPTION_15, CODEX, CODEX_ED, "3.2.3", "Lavender, Borage", "الخزامى، لسان الثور"),
        ReferenceLimit("codex_insoluble_general", Parameter.WATER_INSOLUBLE, LimitOp.MAX, 0.1, "g/100g", HoneyScope.GENERAL, CODEX, CODEX_ED, "3.3.1"),
        ReferenceLimit("codex_insoluble_pressed", Parameter.WATER_INSOLUBLE, LimitOp.MAX, 0.5, "g/100g", HoneyScope.PRESSED, CODEX, CODEX_ED, "3.3.1", "Pressed honey", "العسل المعصور"),
        ReferenceLimit("eu_free_acidity", Parameter.FREE_ACIDITY, LimitOp.MAX, 50.0, "meq/kg", HoneyScope.GENERAL, EU, EU_ED, "Annex II.5"),
        ReferenceLimit("eu_diastase_general", Parameter.DIASTASE, LimitOp.MIN, 8.0, "Schade", HoneyScope.GENERAL, EU, EU_ED, "Annex II.6"),
        ReferenceLimit("eu_diastase_low_enzyme", Parameter.DIASTASE, LimitOp.MIN, 3.0, "Schade", HoneyScope.LOW_ENZYME, EU, EU_ED, "Annex II.6", "Honeys with low natural enzyme content and HMF ≤ 15 mg/kg", "أنواع العسل منخفضة الإنزيمات طبيعياً بشرط HMF ≤ 15 ملغم/كغم"),
        ReferenceLimit("eu_hmf_general", Parameter.HMF, LimitOp.MAX, 40.0, "mg/kg", HoneyScope.GENERAL, EU, EU_ED, "Annex II.7"),
        ReferenceLimit("eu_hmf_tropical", Parameter.HMF, LimitOp.MAX, 80.0, "mg/kg", HoneyScope.TROPICAL_ORIGIN, EU, EU_ED, "Annex II.7", "Declared tropical origin and blends", "عسل من منشأ استوائي معلن وخلطاته"),
        ReferenceLimit("eu_ec_blossom", Parameter.ELECTRICAL_CONDUCTIVITY, LimitOp.MAX, 0.8, "mS/cm", HoneyScope.BLOSSOM, EU, EU_ED, "Annex II.4", "Except listed honeys (e.g. chestnut, strawberry tree, heather, eucalyptus, lime, ling heather, manuka, tea tree)", "باستثناء أنواع محددة في المعيار مثل الكستناء والكينا"),
        ReferenceLimit("eu_ec_honeydew", Parameter.ELECTRICAL_CONDUCTIVITY, LimitOp.MIN, 0.8, "mS/cm", HoneyScope.HONEYDEW, EU, EU_ED, "Annex II.4"),
    )

    /** Pick the most specific applicable limit per (parameter, op) for the given scopes, then evaluate. */
    fun applicable(all: List<ReferenceLimit>, scopes: Set<HoneyScope>, parameter: Parameter): List<ReferenceLimit> {
        val cand = all.filter { it.enabled && it.parameter == parameter && (it.scope == HoneyScope.GENERAL || it.scope in scopes) }
        return cand.groupBy { it.op }.mapNotNull { (_, l) -> l.maxByOrNull { it.scope.specificity } }
    }

    fun check(all: List<ReferenceLimit>, scopes: Set<HoneyScope>, parameter: Parameter, value: Double): List<LimitCheck> =
        applicable(all, scopes, parameter).map {
            LimitCheck(it, value, if (it.op == LimitOp.MAX) value <= it.value else value >= it.value)
        }
}

/** Analytical method catalogue for the chemistry section: how each parameter is obtained. */
data class MethodInfo(val parameter: Parameter, val methodEn: String, val methodAr: String, val instrumentEn: String, val instrumentAr: String, val reference: String)

object MethodCatalogue {
    val methods = listOf(
        MethodInfo(Parameter.FRUCTOSE, "HPLC with refractive-index detection", "كروماتوغرافيا سائلة عالية الأداء مع كاشف معامل الانكسار", "HPLC-RI", "جهاز HPLC-RI", "IHC harmonised methods"),
        MethodInfo(Parameter.GLUCOSE, "HPLC with refractive-index detection", "كروماتوغرافيا سائلة عالية الأداء مع كاشف معامل الانكسار", "HPLC-RI", "جهاز HPLC-RI", "IHC harmonised methods"),
        MethodInfo(Parameter.SUCROSE, "HPLC-RI (or GC)", "HPLC-RI أو كروماتوغرافيا غازية", "HPLC-RI", "جهاز HPLC-RI", "IHC harmonised methods"),
        MethodInfo(Parameter.MOISTURE, "Refractometry at 20 °C (Chataway/Wedmore table)", "قياس معامل الانكسار عند 20 °م (جدول Chataway/Wedmore)", "Abbe or digital honey refractometer", "رفراكتومتر آبي أو رقمي للعسل", "IHC; AOAC 969.38"),
        MethodInfo(Parameter.FREE_ACIDITY, "Titration with 0.1 M NaOH to pH 8.3", "معايرة بهيدروكسيد الصوديوم 0.1 مولار حتى pH 8.3", "pH meter + burette", "جهاز pH وسحاحة", "IHC harmonised methods"),
        MethodInfo(Parameter.PH, "pH of a 10 g/75 mL aqueous solution", "pH لمحلول 10 غ عسل في 75 مل ماء", "Calibrated pH meter", "جهاز pH معاير", "IHC harmonised methods"),
        MethodInfo(Parameter.ELECTRICAL_CONDUCTIVITY, "Conductivity of a 20 % (dry matter) solution at 20 °C", "توصيل محلول 20% مادة جافة عند 20 °م", "Conductivity meter", "جهاز قياس التوصيل الكهربائي", "IHC harmonised methods"),
        MethodInfo(Parameter.HMF, "White spectrophotometric method or HPLC-UV", "طريقة White الطيفية أو HPLC-UV", "UV spectrophotometer / HPLC", "مطياف أشعة فوق بنفسجية أو HPLC", "IHC; AOAC 980.23"),
        MethodInfo(Parameter.DIASTASE, "Schade or Phadebas method", "طريقة Schade أو Phadebas", "Spectrophotometer, water bath", "مطياف وحمام مائي", "IHC harmonised methods"),
        MethodInfo(Parameter.WATER_INSOLUBLE, "Gravimetric filtration (G3 crucible)", "ترشيح ووزن (بوتقة G3)", "Analytical balance, oven", "ميزان تحليلي وفرن", "IHC harmonised methods"),
        MethodInfo(Parameter.PESTICIDE_RESIDUES_FLAG, "Multi-residue LC-MS/MS and GC-MS/MS vs applicable MRLs", "تحليل متعدد البقايا LC-MS/MS وGC-MS/MS ومقارنة بالحدود القصوى", "Accredited laboratory", "مختبر معتمد", "Applicable MRL regulation"),
        MethodInfo(Parameter.HEAVY_METALS_FLAG, "ICP-MS or AAS vs applicable maximum levels", "ICP-MS أو امتصاص ذري ومقارنة بالحدود القصوى", "Accredited laboratory", "مختبر معتمد", "Applicable contaminant regulation"),
        MethodInfo(Parameter.SUGAR_ADULTERATION_TEST, "δ13C stable carbon isotope ratio (SCIRA), LC-IRMS, NMR profiling", "نسبة نظائر الكربون δ13C، LC-IRMS، أو التحليل بالرنين المغناطيسي", "Specialised laboratory", "مختبر متخصص", "AOAC 998.12 (C4 sugars)"),
    )

    fun of(p: Parameter) = methods.firstOrNull { it.parameter == p }
}
