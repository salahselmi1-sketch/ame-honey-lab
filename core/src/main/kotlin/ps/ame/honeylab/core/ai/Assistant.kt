package ps.ame.honeylab.core.ai

import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.inference.InferenceReport
import ps.ame.honeylab.core.quality.QualityReport
import ps.ame.honeylab.core.quality.SuspicionClass
import java.util.Locale
import kotlin.math.ln
import kotlin.math.sqrt

data class KbEntry(val id: String, val keywordsEn: String, val keywordsAr: String, val answerEn: String, val answerAr: String, val source: String)

/** Everything the assistant may say about a sample comes from these facts (approved measurements + engine output). */
data class SampleFacts(
    val code: String,
    val measurements: List<Measurement>,
    val report: InferenceReport?,
    val quality: QualityReport?,
    val paramName: (Parameter) -> String,
    val testName: (ps.ame.honeylab.core.inference.TestKind) -> String,
)

enum class ReplyKind { SAMPLE_DATA, KNOWLEDGE, FALLBACK }

data class AssistantReply(val text: String, val kind: ReplyKind, val confidence: Double, val sources: List<String>)

/** Arabic / English text normalisation for retrieval. */
object TextNorm {
    private val diacritics = Regex("[\\u064B-\\u0652\\u0670\\u0640]")
    private val arStop = setOf("في", "من", "على", "عن", "الى", "هل", "ما", "ماذا", "هو", "هي", "هذا", "هذه", "ان", "او", "و", "لا", "مع", "كيف", "كم", "لماذا", "اذا", "التي", "الذي", "يا", "انا", "لي", "عند", "كان", "يكون", "اي", "ثم", "قد")
    private val enStop = setOf("the", "a", "an", "is", "are", "of", "to", "in", "on", "for", "and", "or", "what", "how", "why", "does", "do", "my", "this", "that", "it", "be", "can", "with", "about", "i", "me", "should", "which", "when", "much", "many")

    fun normalizeAr(t: String): String = t.replace(diacritics, "")
        .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ٱ', 'ا')
        .replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي')

    fun stemAr(w: String): String {
        var s = w
        for (p in listOf("وال", "بال", "فال", "كال", "لل", "ال")) if (s.startsWith(p) && s.length - p.length >= 3) { s = s.removePrefix(p); break }
        for (suf in listOf("ات", "ون", "ين", "ها", "ه")) if (s.endsWith(suf) && s.length - suf.length >= 3) { s = s.removeSuffix(suf); break }
        return s
    }

    fun stemEn(w: String): String = when {
        w.length > 5 && w.endsWith("ation") -> w.dropLast(5)
        w.length > 4 && w.endsWith("ing") -> w.dropLast(3)
        w.length > 4 && w.endsWith("ies") -> w.dropLast(3) + "y"
        w.length > 3 && w.endsWith("es") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") -> w.dropLast(1)
        else -> w
    }

    fun tokens(text: String): List<String> = normalizeAr(text.lowercase(Locale.ROOT))
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        .filter { it !in arStop && it !in enStop }
        .map { if (it.any { c -> c in '؀'..'ۿ' }) stemAr(it) else stemEn(it) }
        .filter { it.length >= 2 }
}

/**
 * Offline bilingual honey assistant. It never invents numbers: sample answers quote approved measurements and engine
 * findings; general answers come from a curated knowledge base (TF-IDF retrieval) with their source.
 */
class HoneyAssistant(private val kb: List<KbEntry>) {
    private val docs: List<Map<String, Double>>
    private val idf: Map<String, Double>

    init {
        val raw = kb.map { e -> TextNorm.tokens("${e.keywordsEn} ${e.keywordsEn} ${e.keywordsEn} ${e.keywordsAr} ${e.keywordsAr} ${e.keywordsAr} ${e.answerEn} ${e.answerAr}") }
        val df = HashMap<String, Int>()
        raw.forEach { toks -> toks.toSet().forEach { df.merge(it, 1, Int::plus) } }
        idf = df.mapValues { ln((1.0 + kb.size) / (1.0 + it.value)) + 1.0 }
        docs = raw.map { vec(it) }
    }

    private fun vec(toks: List<String>): Map<String, Double> {
        val tf = toks.groupingBy { it }.eachCount()
        val v = tf.mapValues { (t, c) -> (1 + ln(c.toDouble())) * (idf[t] ?: 1.0) }
        val norm = sqrt(v.values.sumOf { it * it })
        return if (norm == 0.0) v else v.mapValues { it.value / norm }
    }

    private fun cosine(a: Map<String, Double>, b: Map<String, Double>) = a.entries.sumOf { (k, x) -> x * (b[k] ?: 0.0) }

    /** Retrieval with partial-token matching (prefix) to tolerate Arabic/English morphology. */
    fun retrieve(question: String): List<Pair<KbEntry, Double>> {
        val q = TextNorm.tokens(question)
        if (q.isEmpty()) return emptyList()
        return kb.indices.map { i ->
            val d = docs[i]
            val expanded = q.map { t -> d.keys.firstOrNull { it == t } ?: d.keys.firstOrNull { k -> (k.length >= 4 && t.length >= 4) && (k.contains(t) || t.contains(k)) } ?: t }
            kb[i] to cosine(vec(expanded), d)
        }.sortedByDescending { it.second }
    }

    private val paramWords: Map<Parameter, List<String>> = mapOf(
        Parameter.MOISTURE to listOf("moisture", "water", "رطوب", "ماء", "مياه"),
        Parameter.DENSITY to listOf("density", "كثاف"),
        Parameter.VISCOSITY_DYNAMIC to listOf("viscosity", "لزوج"),
        Parameter.COLOR_L to listOf("color", "colour", "لون", "الوان"),
        Parameter.PFUND_MM to listOf("pfund"),
        Parameter.HMF to listOf("hmf"),
        Parameter.DIASTASE to listOf("diastase", "دياستاز", "انزيم"),
        Parameter.SUCROSE to listOf("sucrose", "سكروز"),
        Parameter.CRYSTAL_AREA_FRACTION to listOf("crystal", "تبلور", "بلور", "تسكر"),
        Parameter.IMPURITY_AREA_FRACTION to listOf("impurit", "particle", "شوائب", "جسيم"),
        Parameter.ELECTRICAL_CONDUCTIVITY to listOf("conductivity", "توصيل"),
        Parameter.FREE_ACIDITY to listOf("acidity", "حموض"),
        Parameter.PH to listOf("ph"),
        Parameter.BUBBLE_COUNT to listOf("bubble", "فقاع"),
        Parameter.FOAM_AREA_FRACTION to listOf("foam", "رغو"),
        Parameter.TRANSMITTANCE_REL to listOf("transparen", "شفاف", "turbid", "عكار"),
    )
    private val related = mapOf(
        Parameter.MOISTURE to listOf(Parameter.MOISTURE, Parameter.MOISTURE_ESTIMATED, Parameter.REFRACTIVE_INDEX),
        Parameter.VISCOSITY_DYNAMIC to listOf(Parameter.VISCOSITY_DYNAMIC, Parameter.VISCOSITY_RELATIVE),
        Parameter.COLOR_L to listOf(Parameter.COLOR_L, Parameter.COLOR_A, Parameter.COLOR_B, Parameter.PFUND_MM),
        Parameter.TRANSMITTANCE_REL to listOf(Parameter.TRANSMITTANCE_REL, Parameter.TURBIDITY_INDEX),
        Parameter.IMPURITY_AREA_FRACTION to listOf(Parameter.IMPURITY_AREA_FRACTION, Parameter.IMPURITY_COUNT),
    )

    private fun has(q: String, vararg words: String) = words.any { q.contains(it) }

    fun answer(question: String, lang: String, facts: SampleFacts?): AssistantReply {
        val ar = lang == "ar"
        val qn = TextNorm.normalizeAr(question.lowercase(Locale.ROOT))
        val why = has(qn, "لماذا", "سبب", "why", "explain", "فسر", "اشرح")
        val aboutSample = facts != null && has(qn, "عين", "sample", "نتيج", "result", "هذا", "this", "my", "قيم", "value", "كم", "how much", "ما هي", "what is", "حال", "status")
        val rawTokens = qn.split(Regex("[^\\p{L}\\p{N}]+")).toSet()
        val mentioned = paramWords.filter { (_, ws) -> ws.any { w -> if (w.length <= 3) w in rawTokens else qn.contains(w) } }.keys

        if (facts != null) {
            // Adulteration / purity questions
            if (has(qn, "غش", "مغشوش", "adulter", "fake", "pure", "نقي", "طبيعي", "اصلي", "authentic")) return suspicion(facts, ar)
            if (has(qn, "التالي", "اقترح", "next", "should i", "ماذا افعل", "what to do", "recommend", "توصي")) return nextTest(facts, ar)
            if (has(qn, "ناقص", "missing", "لم ينفذ", "not done", "not performed")) return missing(facts, ar)
            if (has(qn, "جود", "quality", "تقييم", "score", "مؤشر")) return quality(facts, ar)
            if (has(qn, "ملخص", "summary", "summar", "overview", "تقرير")) return summary(facts, ar)
            if (mentioned.isNotEmpty() && (aboutSample || !why)) return values(facts, mentioned, ar)
            if (why && facts.report?.findings?.isNotEmpty() == true && aboutSample) return explain(facts, ar)
        }
        val hits = retrieve(question)
        val top = hits.firstOrNull()
        if (top != null && top.second >= 0.10) {
            val e = top.first
            return AssistantReply(if (ar) e.answerAr else e.answerEn, ReplyKind.KNOWLEDGE, top.second.coerceAtMost(1.0), listOf(e.source))
        }
        val sugg = hits.take(3).filter { it.second > 0.03 }.joinToString(" · ") { if (ar) it.first.keywordsAr.substringBefore(',') else it.first.keywordsEn.substringBefore(',') }
        return AssistantReply(
            if (ar) "لا أملك معلومة موثوقة للإجابة عن هذا السؤال، ولن أخمّن." + (if (sugg.isNotBlank()) "\nمواضيع قريبة: $sugg" else "") + "\nجرّب: «ما رطوبة العينة؟»، «ما الفحص التالي؟»، «لماذا يتبلور العسل؟»"
            else "I don't have reliable information to answer that, and I won't guess." + (if (sugg.isNotBlank()) "\nRelated topics: $sugg" else "") + "\nTry: \"What is the sample moisture?\", \"What should I test next?\", \"Why does honey crystallize?\"",
            ReplyKind.FALLBACK, 0.0, emptyList())
    }

    private fun f(v: Double, d: Int = 2) = String.format(Locale.US, "%.${d}f", v)

    private fun provText(p: Provenance, ar: Boolean) = when (p) {
        Provenance.MEASURED -> if (ar) "مقاس" else "measured"
        Provenance.ENTERED -> if (ar) "مُدخل من جهاز/مختبر" else "entered from instrument/lab"
        Provenance.ESTIMATED -> if (ar) "مقدّر وليس مقاساً" else "estimated, not measured"
        Provenance.RELATIVE_INDEX -> if (ar) "مؤشر نسبي" else "relative index"
    }

    private fun values(facts: SampleFacts, params: Set<Parameter>, ar: Boolean): AssistantReply {
        val lines = ArrayList<String>(); val src = ArrayList<String>()
        for (p in params) {
            val group = related[p] ?: listOf(p)
            val ms = facts.measurements.filter { it.parameter in group }.sortedByDescending { it.timestampMs }.distinctBy { it.parameter }
            if (ms.isEmpty()) {
                lines += if (ar) "• ${facts.paramName(p)}: لم يُقس بعد لهذه العينة." else "• ${facts.paramName(p)}: not measured yet for this sample."
                continue
            }
            for (m in ms) {
                lines += "• ${facts.paramName(m.parameter)}: ${f(m.value, 3)} ${m.unit}" + (m.uncertainty?.let { " ± ${f(it, 3)}" } ?: "") + " (${provText(m.provenance, ar)}, ${m.method})"
                src += m.method
                facts.report?.limitChecks?.filter { it.limit.parameter == m.parameter }?.forEach { c ->
                    lines += if (ar) "   ← ${if (c.pass) "ضمن" else "يتجاوز"} الحد ${if (c.limit.op.name == "MAX") "≤" else "≥"} ${f(c.limit.value, 1)} (${c.limit.source}${if (!c.limit.verified) "، غير متحقق منه" else ""})"
                    else "   → ${if (c.pass) "within" else "exceeds"} limit ${if (c.limit.op.name == "MAX") "≤" else "≥"} ${f(c.limit.value, 1)} (${c.limit.source}${if (!c.limit.verified) ", unverified" else ""})"
                }
            }
        }
        val head = if (ar) "العينة ${facts.code}:" else "Sample ${facts.code}:"
        return AssistantReply(head + "\n" + lines.joinToString("\n"), ReplyKind.SAMPLE_DATA, 1.0, src.distinct())
    }

    private fun suspicion(facts: SampleFacts, ar: Boolean): AssistantReply {
        val q = facts.quality
        val cls = q?.suspicion ?: SuspicionClass.INSUFFICIENT_DATA
        val txt = when (cls) {
            SuspicionClass.NO_UNUSUAL_INDICATORS -> if (ar) "لا توجد مؤشرات غير معتادة في الفحوصات المنفذة." else "No unusual indicators in the tests performed."
            SuspicionClass.REMEASURE -> if (ar) "توجد مؤشرات تستدعي إعادة القياس." else "Some indicators call for re-measurement."
            SuspicionClass.LAB_TEST_RECOMMENDED -> if (ar) "توجد مؤشرات تستدعي فحصاً مخبرياً." else "Indicators call for a laboratory test."
            SuspicionClass.INSUFFICIENT_DATA -> if (ar) "البيانات غير كافية للحكم." else "Insufficient data."
            SuspicionClass.LAB_DOCUMENTED -> if (ar) "توجد نتيجة مخبرية موثقة لاختبار الغش." else "A documented laboratory adulteration result exists."
        }
        val reasons = facts.report?.findings?.filter { it.suspicion != ps.ame.honeylab.core.inference.SuspicionWeight.NONE }
            ?.joinToString("\n") { "• " + if (ar) it.titleAr else it.titleEn }.orEmpty()
        val caution = if (ar) "\nتنبيه: لا يمكن إثبات أن العسل مغشوش أو طبيعي 100% بالصور أو اللون أو اللزوجة. الإثبات يتطلب تحليلاً مخبرياً (مثل نظائر الكربون δ13C أو الرنين المغناطيسي)."
            else "\nNote: images, colour or viscosity cannot prove that honey is adulterated or 100 % natural. Proof requires laboratory analysis (e.g. δ13C isotope ratio or NMR)."
        return AssistantReply((if (ar) "تصنيف الاشتباه للعينة ${facts.code}: " else "Suspicion classification for ${facts.code}: ") + txt + (if (reasons.isNotBlank()) "\n$reasons" else "") + caution,
            ReplyKind.SAMPLE_DATA, 1.0, listOf("AME Honey Intelligence Engine"))
    }

    private fun nextTest(facts: SampleFacts, ar: Boolean): AssistantReply {
        val recs = facts.report?.recommendations.orEmpty()
        if (recs.isEmpty()) return AssistantReply(if (ar) "كل الفحوصات المعرّفة منفذة لهذه العينة." else "All defined tests have been performed for this sample.", ReplyKind.SAMPLE_DATA, 1.0, emptyList())
        val lines = recs.take(3).mapIndexed { i, r ->
            val why = buildList {
                if (r.unlocksSufficiency) add(if (ar) "مطلوب لإصدار استنتاج" else "needed for a conclusion")
                if (r.requestedByFindings > 0) add(if (ar) "طلبته ${r.requestedByFindings} ملاحظة" else "requested by ${r.requestedByFindings} finding(s)")
                if (r.rulesUnlocked > 0) add(if (ar) "يفعّل ${r.rulesUnlocked} قاعدة" else "enables ${r.rulesUnlocked} rule(s)")
            }.joinToString(if (ar) "، " else ", ")
            "${i + 1}. ${facts.testName(r.test)} — $why"
        }
        return AssistantReply((if (ar) "الفحوصات المقترحة حسب قيمة المعلومة مقابل التكلفة:\n" else "Suggested tests ranked by information value per cost:\n") + lines.joinToString("\n"),
            ReplyKind.SAMPLE_DATA, 1.0, listOf("NextBestTest"))
    }

    private fun missing(facts: SampleFacts, ar: Boolean): AssistantReply {
        val m = facts.report?.missing.orEmpty()
        return AssistantReply(if (m.isEmpty()) (if (ar) "لا توجد فحوصات ناقصة." else "No missing tests.")
        else (if (ar) "الفحوصات غير المنفذة (${m.size}): " else "Tests not performed (${m.size}): ") + m.joinToString(if (ar) "، " else ", ") { facts.testName(it) },
            ReplyKind.SAMPLE_DATA, 1.0, emptyList())
    }

    private fun quality(facts: SampleFacts, ar: Boolean): AssistantReply {
        val q = facts.quality ?: return AssistantReply(if (ar) "لا توجد بيانات تقييم." else "No assessment data.", ReplyKind.SAMPLE_DATA, 1.0, emptyList())
        val idx = q.internalIndex?.let { "$it/100" } ?: if (ar) "لم يُحسب (الاكتمال أقل من 50%)" else "not computed (completeness below 50 %)"
        val axes = q.axes.filter { it.score != null }.joinToString(if (ar) "، " else ", ") { "${it.axis.name.lowercase()}=${it.score}" }
        val txt = if (ar) "مؤشر الجودة الداخلي: $idx\nاكتمال الفحوصات: ${q.completenessPercent}% · موثوقية القياسات: ${q.reliabilityPercent}%\nالمحاور المقيّمة: ${axes.ifBlank { "لا شيء" }}\nهذا مؤشر خاص بالتطبيق وليس شهادة نقاء."
        else "Internal quality index: $idx\nCompleteness: ${q.completenessPercent} % · Reliability: ${q.reliabilityPercent} %\nAssessed axes: ${axes.ifBlank { "none" }}\nThis is an app-internal index, not a purity certificate."
        return AssistantReply(txt, ReplyKind.SAMPLE_DATA, 1.0, listOf("QualityScorer"))
    }

    private fun explain(facts: SampleFacts, ar: Boolean): AssistantReply {
        val fs = facts.report?.findings.orEmpty().take(5)
        val txt = fs.joinToString("\n\n") { fd ->
            val ev = fd.evidence.joinToString { "${facts.paramName(it.parameter)}=${f(it.value, 2)}" }
            "• " + (if (ar) fd.titleAr + ": " + fd.explanationAr else fd.titleEn + ": " + fd.explanationEn) + (if (ev.isNotBlank()) (if (ar) "\n  الدليل: " else "\n  Evidence: ") + ev else "") +
                (if (fd.source.isNotBlank()) (if (ar) "\n  المصدر: " else "\n  Source: ") + fd.source else "")
        }
        return AssistantReply(txt, ReplyKind.SAMPLE_DATA, 1.0, fs.map { it.ruleId })
    }

    private fun summary(facts: SampleFacts, ar: Boolean): AssistantReply {
        val parts = listOf(quality(facts, ar).text, suspicion(facts, ar).text.substringBefore("\n"), nextTest(facts, ar).text.lines().take(2).joinToString("\n"))
        return AssistantReply(parts.joinToString("\n\n"), ReplyKind.SAMPLE_DATA, 1.0, listOf("AME Honey Intelligence Engine"))
    }
}
