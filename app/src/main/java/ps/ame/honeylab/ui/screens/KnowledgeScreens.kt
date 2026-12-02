package ps.ame.honeylab.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.honeydb.HoneyCategory
import ps.ame.honeylab.core.inference.ActionType
import ps.ame.honeylab.core.inference.CondOp
import ps.ame.honeylab.core.inference.Condition
import ps.ame.honeylab.core.inference.FindingSeverity
import ps.ame.honeylab.core.inference.InferenceReport
import ps.ame.honeylab.core.inference.QualityAxis
import ps.ame.honeylab.core.inference.Rule
import ps.ame.honeylab.core.inference.SuspicionWeight
import ps.ame.honeylab.core.inference.TestKind
import ps.ame.honeylab.core.quality.SuspicionClass
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.LimitOp
import ps.ame.honeylab.core.standards.MethodCatalogue
import ps.ame.honeylab.core.standards.ReferenceLimit
import ps.ame.honeylab.data.Codecs
import ps.ame.honeylab.data.HoneyTypeEntity
import ps.ame.honeylab.data.ReferenceMediaEntity
import ps.ame.honeylab.data.ReferenceValueEntity
import ps.ame.honeylab.data.Repository
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.ConfirmDialog
import ps.ame.honeylab.ui.components.Dropdown
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.paramLabel
import ps.ame.honeylab.ui.components.provLabel
import ps.ame.honeylab.ui.components.res
import ps.ame.honeylab.ui.components.resOf
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.ui.theme.WarnOrange
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Bi
import ps.ame.honeylab.util.Files
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import java.io.File

/** Requires the administrator PIN (if one is set) before showing editing controls. */
@Composable
fun rememberAdmin(): MutableState<Boolean> {
    val prefs = LocalPrefs.current
    return rememberSaveable { mutableStateOf(!prefs.adminPinSet) }
}

@Composable
fun AdminGate(state: MutableState<Boolean> = rememberAdmin(), content: @Composable () -> Unit) {
    val prefs = LocalPrefs.current
    var pin by remember { mutableStateOf("") }
    if (state.value) content()
    else SectionCard(stringResource(R.string.admin)) {
        TextInput(stringResource(R.string.admin_pin), pin, { pin = it })
        Button(onClick = { state.value = prefs.checkAdminPin(pin) }) { Text(stringResource(R.string.unlock)) }
    }
}

// ------------------------------------------------------------------ Honey database

@Composable
fun HoneyDbScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val types by repo.dao.honeyTypes().collectAsState(initial = emptyList())
    val lang = AppLanguage.current()
    var nameEn by remember { mutableStateOf("") }
    var nameAr by remember { mutableStateOf("") }
    var botanical by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf(HoneyCategory.BLOSSOM) }
    LabScaffold(stringResource(R.string.sec_honeydb), onBack) {
        Note(stringResource(R.string.honeydb_intro))
        for (t in types) SectionCard {
            Column(Modifier.fillMaxWidth().clickable { onOpen(t.id) }) {
                Text(if (lang == AppLanguage.AR) t.nameAr else t.nameEn, fontWeight = FontWeight.Bold)
                Text(t.botanicalSource, style = MaterialTheme.typography.bodySmall)
                Text(res("cat_" + t.category.lowercase(), t.category), style = MaterialTheme.typography.bodySmall)
            }
        }
        AdminGate {
            SectionCard(stringResource(R.string.add_honey_type)) {
                TextInput(stringResource(R.string.name_en), nameEn, { nameEn = it })
                TextInput(stringResource(R.string.name_ar), nameAr, { nameAr = it })
                TextInput(stringResource(R.string.botanical_source), botanical, { botanical = it })
                Dropdown(stringResource(R.string.category), HoneyCategory.entries, cat, { res("cat_" + it.name.lowercase(), it.name) }, { cat = it })
                Button(enabled = nameEn.isNotBlank() && nameAr.isNotBlank(), onClick = {
                    val id = nameEn.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "type_${System.currentTimeMillis()}" }
                    val scope0 = if (cat == HoneyCategory.HONEYDEW) HoneyScope.HONEYDEW else HoneyScope.BLOSSOM
                    scope.launch { repo.dao.upsertHoneyType(HoneyTypeEntity(id, nameEn, nameAr, botanical, cat.name, scope0.name)); nameEn = ""; nameAr = ""; botanical = "" }
                }) { Text(stringResource(R.string.add)) }
            }
        }
    }
}

@Composable
fun HoneyTypeScreen(id: String, onBack: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var t by remember { mutableStateOf<HoneyTypeEntity?>(null) }
    val refs by repo.dao.referenceValues(id).collectAsState(initial = emptyList())
    val media by repo.dao.referenceMedia(id).collectAsState(initial = emptyList())
    val spectra by repo.dao.spectra().collectAsState(initial = emptyList())
    var param by remember { mutableStateOf(Parameter.MOISTURE) }
    var value by remember { mutableStateOf("") }
    var citation by remember { mutableStateOf("") }
    var mediaKind by remember { mutableStateOf("photo") }
    var caption by remember { mutableStateOf("") }
    var mediaCitation by remember { mutableStateOf("") }
    LaunchedEffect(id) { t = repo.dao.honeyType(id) }
    val lang = AppLanguage.current()
    val type = t ?: return
    LabScaffold(if (lang == AppLanguage.AR) type.nameAr else type.nameEn, onBack) {
        SectionCard(stringResource(R.string.identity)) {
            KeyValue(stringResource(R.string.botanical_source), type.botanicalSource)
            KeyValue(stringResource(R.string.category), res("cat_" + type.category.lowercase(), type.category))
            KeyValue(stringResource(R.string.regulatory_scopes), type.scopesCsv)
            AdminGate {
                TextInput(stringResource(R.string.region), type.region, { t = type.copy(region = it) })
                TextInput(stringResource(R.string.production_season), type.season, { t = type.copy(season = it) })
                TextInput(stringResource(R.string.notes), type.notes, { t = type.copy(notes = it) }, singleLine = false)
                ChipsRow {
                    for (sc in listOf(HoneyScope.SUCROSE_EXCEPTION_10, HoneyScope.SUCROSE_EXCEPTION_15, HoneyScope.EC_EXCEPTION_HIGH, HoneyScope.LOW_ENZYME, HoneyScope.TROPICAL_ORIGIN, HoneyScope.HEATHER_CALLUNA, HoneyScope.PRESSED)) {
                        val on = type.scopesCsv.split(',').contains(sc.name)
                        FilterChip(on, {
                            val l = type.scopesCsv.split(',').filter { it.isNotBlank() }.toMutableSet(); if (on) l.remove(sc.name) else l.add(sc.name)
                            t = type.copy(scopesCsv = l.joinToString(","))
                        }, { Text(res("scope_" + sc.name.lowercase(), sc.name)) })
                    }
                }
                Button(onClick = { scope.launch { repo.dao.upsertHoneyType(t!!); toast(ctx, ctx.getString(R.string.saved)) } }) { Text(stringResource(R.string.save)) }
            }
        }
        SectionCard(stringResource(R.string.documented_reference_values)) {
            if (refs.isEmpty()) Note(stringResource(R.string.no_documented_data), WarnOrange)
            val grouped = refs.groupBy { it.parameterKey }
            for ((k, l) in grouped) {
                val p = Parameter.fromKey(k)
                KeyValue(p?.let { paramLabel(it) } ?: k, "n=${l.size} · ${Num.fmt(l.minOf { it.value }, 3)} – ${Num.fmt(l.maxOf { it.value }, 3)} ${l.first().unit}")
                for (r in l) Note("• ${Num.fmt(r.value, 3)} ${r.unit} — ${r.citation}")
            }
            AdminGate {
                Dropdown(stringResource(R.string.parameter), Parameter.entries.filter { !it.key.endsWith("_flag") }, param, { paramLabel(it) }, { param = it })
                NumberField(stringResource(R.string.value), value, { value = it }, unit = param.defaultUnit.ifBlank { null })
                TextInput(stringResource(R.string.citation_required), citation, { citation = it }, singleLine = false)
                Button(enabled = Num.parse(value) != null && citation.trim().length >= 5, onClick = {
                    scope.launch { repo.dao.insertReferenceValue(ReferenceValueEntity(honeyTypeId = id, parameterKey = param.key, value = Num.parse(value)!!, unit = param.defaultUnit, citation = citation.trim())); value = "" }
                }) { Text(stringResource(R.string.add)) }
                Note(stringResource(R.string.citation_note))
            }
        }
        SectionCard(stringResource(R.string.reference_media)) {
            for (m in media) {
                val b = remember(m.path) { Images.loadFile(m.path, 500) }
                b?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth()) }
                Note("${res("media_" + m.kind, m.kind)} · ${m.caption} — ${m.citation}")
            }
            AdminGate {
                ChipsRow {
                    FilterChip(mediaKind == "photo", { mediaKind = "photo" }, { Text(stringResource(R.string.media_photo)) })
                    FilterChip(mediaKind == "pollen", { mediaKind = "pollen" }, { Text(stringResource(R.string.media_pollen)) })
                }
                TextInput(stringResource(R.string.caption), caption, { caption = it })
                TextInput(stringResource(R.string.citation_required), mediaCitation, { mediaCitation = it })
                if (mediaCitation.trim().length >= 3) ImageSourceButtons("ref_$id") { uri ->
                    scope.launch {
                        val f = withContext(Dispatchers.IO) { Files.copyUriTo(ctx, uri, File(repo.mediaDir(), "ref_${id}_${System.currentTimeMillis()}.jpg")) }
                        repo.dao.insertReferenceMedia(ReferenceMediaEntity(honeyTypeId = id, kind = mediaKind, path = f.absolutePath, caption = caption, citation = mediaCitation))
                        caption = ""
                    }
                }
            }
        }
        SectionCard(stringResource(R.string.reference_spectra)) {
            KeyValue(stringResource(R.string.library_spectra), spectra.count { it.isReference && it.honeyTypeId == id }.toString())
        }
    }
}

// ------------------------------------------------------------------ Standards and scientific references

val formulas = listOf(
    Bi("Moisture from refractive index: W = (−0.2681 − log₁₀(n−1)) / 0.002243; n₂₀ = n_t + 0.00023·(t − 20)", "الرطوبة من معامل الانكسار: W = (−0.2681 − log₁₀(n−1)) / 0.002243؛ n₂₀ = n_t + 0.00023·(t − 20)") to "IHC harmonised methods (Bogdanov et al.), after Wedmore 1955 / Chataway 1932",
    Bi("Falling ball: η = Δρ·g·d² / (18·v∞), Faxén: v = v∞(1 − 2.104λ + 2.09λ³ − 0.95λ⁵), Re = ρvd/η", "سقوط الكرة: η = Δρ·g·d² / (18·v∞)، تصحيح Faxén للجدران، Re = ρvd/η") to "Stokes (1851); Faxén (1922); Happel & Brenner, Low Reynolds Number Hydrodynamics",
    Bi("Bubble rise: U = K·Δρ·g·d²/η, K calibrated with a reference liquid (theory 1/18–1/12)", "صعود الفقاعة: U = K·Δρ·g·d²/η، ويعاير K بسائل مرجعي (نظرياً 1/18–1/12)") to "Hadamard–Rybczynski; Clift, Grace & Weber, Bubbles, Drops and Particles",
    Bi("Inclined flow: η_s/η_ref = (v_ref/v_s)·(ρ_s sinθ_s)/(ρ_ref sinθ_ref) at equal volume and geometry", "التدفق على سطح مائل: η_s/η_ref = (v_ref/v_s)·(ρ_s sinθ_s)/(ρ_ref sinθ_ref) عند تساوي الحجم والهندسة") to "Gravity-driven film flow (Nusselt); relative method",
    Bi("Density ρ = (m_full − m_empty)/V; specific gravity = ρ/ρ_water(t)", "الكثافة ρ = (m_ممتلئ − m_فارغ)/V؛ الثقل النوعي = ρ/ρ_ماء(t)") to "Water density: Tanaka et al., Metrologia 38 (2001) 301",
    Bi("Colour: sRGB → XYZ (D65) → CIELAB; ΔE₀₀ = CIEDE2000", "اللون: sRGB → XYZ (D65) → CIELAB؛ فرق اللون CIEDE2000") to "IEC 61966-2-1; CIE 15:2004; Sharma, Wu & Dalal (2005)",
    Bi("Pfund estimate = linear calibration curve L* → Pfund mm from honeys graded on a real Pfund instrument; USDA classes", "تقدير Pfund = منحنى معايرة خطي من L* إلى ملم Pfund بعينات مقاسة بجهاز Pfund حقيقي؛ فئات USDA") to "USDA United States Standards for Grades of Extracted Honey",
    Bi("Relative transmittance T = (S − D)/(B − D), relative absorbance A = −log₁₀T", "النفاذية النسبية T = (S − D)/(B − D)، والامتصاص النسبي A = −log₁₀T") to "Beer–Lambert (relative, not spectrophotometric)",
    Bi("Uncertainty: 95 % CI with Student t; propagation of relative uncertainties", "عدم اليقين: فترة ثقة 95% بتوزيع t؛ انتشار عدم اليقين النسبي") to "JCGM 100:2008 (GUM)",
    Bi("Segmentation: Otsu threshold, 8-connected components, MAD-robust thresholds", "التجزئة: عتبة Otsu، والمكونات المتصلة، وعتبات متينة MAD") to "Otsu (1979); Rosenfeld & Pfaltz (1966)",
)

@Composable
fun StandardsScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val limitsE by repo.dao.limits().collectAsState(initial = emptyList())
    val lang = AppLanguage.current()
    var editing by remember { mutableStateOf<ReferenceLimit?>(null) }
    LabScaffold(stringResource(R.string.sec_standards), onBack) {
        Note(stringResource(R.string.standards_intro), WarnOrange)
        SectionCard(stringResource(R.string.reference_limits)) {
            for (e in limitsE) {
                val l = runCatching { Codecs.limitFromJson(JSONObject(e.json)).copy(verified = e.verified, enabled = e.enabled) }.getOrNull() ?: continue
                Column(Modifier.fillMaxWidth().clickable { editing = l }) {
                    Text("${paramLabel(l.parameter)} ${if (l.op == LimitOp.MAX) "≤" else "≥"} ${Num.fmt(l.value, 2)} ${l.unit}", fontWeight = FontWeight.SemiBold)
                    Note("${res("scope_" + l.scope.name.lowercase(), l.scope.name)} · ${l.source} · ${l.edition} · ${l.clause}")
                    if ((if (lang == AppLanguage.AR) l.noteAr else l.noteEn).isNotBlank()) Note(if (lang == AppLanguage.AR) l.noteAr else l.noteEn)
                    Text(stringResource(if (l.verified) R.string.verified else R.string.unverified) + if (!l.enabled) " · " + stringResource(R.string.disabled) else "",
                        color = if (l.verified) OkGreen else AlertRed, style = MaterialTheme.typography.labelSmall)
                }
            }
            AdminGate {
                OutlinedButton(onClick = { editing = ReferenceLimit("custom_${System.currentTimeMillis()}", Parameter.MOISTURE, LimitOp.MAX, 0.0, "%", HoneyScope.GENERAL, "", "", "") }) { Text(stringResource(R.string.add_limit)) }
            }
        }
        SectionCard(stringResource(R.string.analytical_methods)) {
            for (m in MethodCatalogue.methods) KeyValue(paramLabel(m.parameter), (if (lang == AppLanguage.AR) m.methodAr else m.methodEn) + " — " + m.reference)
        }
        SectionCard(stringResource(R.string.formulas_sources)) {
            for ((f, src) in formulas) { Text(f.get(lang), style = MaterialTheme.typography.bodySmall); Note("↳ $src") }
        }
    }
    editing?.let { l0 ->
        var l by remember(l0.id) { mutableStateOf(l0) }
        var v by remember(l0.id) { mutableStateOf(l0.value.toString()) }
        var reason by remember(l0.id) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { editing = null }, title = { Text(stringResource(R.string.edit_limit)) }, text = {
            AdminGate {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Dropdown(stringResource(R.string.parameter), Parameter.entries, l.parameter, { paramLabel(it) }, { l = l.copy(parameter = it, unit = it.defaultUnit) })
                    Dropdown(stringResource(R.string.operator), LimitOp.entries, l.op, { if (it == LimitOp.MAX) "≤ max" else "≥ min" }, { l = l.copy(op = it) })
                    NumberField(stringResource(R.string.value), v, { v = it })
                    Dropdown(stringResource(R.string.scope), HoneyScope.entries, l.scope, { res("scope_" + it.name.lowercase(), it.name) }, { l = l.copy(scope = it) })
                    TextInput(stringResource(R.string.source), l.source, { l = l.copy(source = it) })
                    TextInput(stringResource(R.string.edition_date), l.edition, { l = l.copy(edition = it) })
                    TextInput(stringResource(R.string.clause), l.clause, { l = l.copy(clause = it) })
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.verified_against_official), Modifier.weight(1f)); Switch(l.verified, { l = l.copy(verified = it) }) }
                    Row(verticalAlignment = Alignment.CenterVertically) { Text(stringResource(R.string.enabled), Modifier.weight(1f)); Switch(l.enabled, { l = l.copy(enabled = it) }) }
                    TextInput(stringResource(R.string.change_reason), reason, { reason = it })
                }
            }
        }, confirmButton = {
            TextButton(enabled = Num.parse(v) != null && l.source.isNotBlank() && reason.isNotBlank(), onClick = {
                scope.launch { repo.saveLimit(l.copy(value = Num.parse(v)!!), reason) }; editing = null
            }) { Text(stringResource(R.string.save)) }
        }, dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

// ------------------------------------------------------------------ Inference engine

@Composable
fun FindingsView(report: InferenceReport) {
    val lang = AppLanguage.current()
    if (report.findings.isEmpty()) Note(stringResource(R.string.no_findings))
    for (f in report.findings) {
        val c = when (f.severity) { FindingSeverity.ALERT -> AlertRed; FindingSeverity.WARNING -> WarnOrange; else -> MaterialTheme.colorScheme.primary }
        Column {
            Text((if (lang == AppLanguage.AR) f.titleAr else f.titleEn), color = c, fontWeight = FontWeight.Bold)
            Text(if (lang == AppLanguage.AR) f.explanationAr else f.explanationEn, style = MaterialTheme.typography.bodySmall)
            if (f.evidence.isNotEmpty()) Note(stringResource(R.string.evidence) + ": " + f.evidence.joinToString { "${it.parameter.key}=${Num.fmt(it.value, 3)} ${it.unit} (${it.provenance.name.lowercase()})" })
            if (f.source.isNotBlank()) Note(stringResource(R.string.source) + ": " + f.source)
            Note(stringResource(R.string.confidence) + ": " + (f.confidence?.let { Num.fmt(it, 2) + " (" + f.confidenceSource + ")" } ?: stringResource(R.string.rule_based_no_probability)))
            f.suggestTest?.let { Note(stringResource(R.string.suggested_test) + ": " + res("test_" + it.name.lowercase(), it.name)) }
        }
    }
}

@Composable
fun EngineScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rulesE by repo.dao.rules().collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<Rule?>(null) }
    var sampleId by remember { mutableStateOf<Long?>(null) }
    var eval by remember { mutableStateOf<Repository.Evaluation?>(null) }
    var mv by remember { mutableStateOf<Repository.MultivariateCheck?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    val lang = AppLanguage.current()
    val admin = rememberAdmin()
    val exportL = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val a = JSONArray(); rulesE.forEach { a.put(JSONObject(it.json).put("enabled", it.enabled)) }
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(a.toString(2).toByteArray()) }
        }
    }
    val importL = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    val a = JSONArray(ctx.contentResolver.openInputStream(uri)!!.bufferedReader().readText())
                    var k = 0
                    for (i in 0 until a.length()) { val r = Codecs.ruleFromJson(a.getJSONObject(i)); repo.saveRule(r.copy(builtIn = false), "import"); k++ }
                    k
                }.getOrDefault(-1)
            }
            toast(ctx, if (n >= 0) ctx.getString(R.string.imported_n, n) else ctx.getString(R.string.operation_failed))
        }
    }
    LabScaffold(stringResource(R.string.sec_engine), onBack) {
        Note(stringResource(R.string.engine_intro))
        SectionCard(stringResource(R.string.run_engine)) {
            SamplePicker(sampleId) { sampleId = it.id }
            Button(enabled = sampleId != null, onClick = { scope.launch { eval = repo.evaluate(sampleId!!); mv = repo.multivariateCheck(sampleId!!) } }) { Text(stringResource(R.string.run)) }
            eval?.let { e ->
                KeyValue(stringResource(R.string.data_sufficient), stringResource(if (e.inference.sufficient) R.string.yes else R.string.no_abstain), if (e.inference.sufficient) OkGreen else AlertRed)
                if (!e.inference.sufficient) Note(stringResource(R.string.engine_abstains))
                FindingsView(e.inference)
                KeyValue(stringResource(R.string.missing_tests), e.inference.missing.size.toString())
                Note(e.inference.missing.joinToString { resOf(ctx, "test_" + it.name.lowercase(), it.name) })
                if (e.inference.recommendations.isNotEmpty()) {
                    Text(stringResource(R.string.ranked_tests), fontWeight = FontWeight.SemiBold)
                    for (r in e.inference.recommendations.take(5)) KeyValue(res("test_" + r.test.name.lowercase(), r.test.name),
                        stringResource(R.string.info_score, Num.fmt(r.score, 1), r.rulesUnlocked))
                }
                mv?.let { c ->
                    Text(stringResource(R.string.multivariate_check), fontWeight = FontWeight.SemiBold)
                    Note(c.features.joinToString { resOf(ctx, "param_" + it.key, it.key) })
                    when (val r = c.result) {
                        is ps.ame.honeylab.core.common.LabResult.Ok -> {
                            KeyValue("p", Num.fmt(r.value.pValue, 4), if (r.value.anomalous) AlertRed else OkGreen)
                            KeyValue(stringResource(R.string.reference_population), r.value.n.toString())
                            Note(stringResource(if (r.value.anomalous) R.string.multivariate_anomalous else R.string.multivariate_typical) +
                                " · " + stringResource(R.string.main_contributor) + ": " + resOf(ctx, "param_" + c.features[r.value.contributions.first().first].key, ""))
                        }
                        is ps.ame.honeylab.core.common.LabResult.Refused -> IssuesView(r.reasons)
                    }
                }
                for (c in e.inference.limitChecks) KeyValue("${paramLabel(c.limit.parameter)} vs ${c.limit.source} ${c.limit.clause}", stringResource(if (c.pass) R.string.within_limit else R.string.exceeds_limit), if (c.pass) OkGreen else AlertRed)
            }
        }
        SectionCard(stringResource(R.string.rules)) {
            AdminGate(admin) {
                ChipsRow {
                    Button(onClick = { editing = Rule("user_${System.currentTimeMillis()}", "", "", listOf(Condition(Parameter.MOISTURE, CondOp.GT, 20.0)), ActionType.FINDING, FindingSeverity.WARNING, "", "") }) { Text(stringResource(R.string.add_rule)) }
                    OutlinedButton(onClick = { exportL.launch("ame-honey-rules.json") }) { Text(stringResource(R.string.export)) }
                    OutlinedButton(onClick = { importL.launch(arrayOf("application/json")) }) { Text(stringResource(R.string.import_)) }
                }
            }
            for (e in rulesE) {
                val r = runCatching { Codecs.ruleFromJson(JSONObject(e.json)) }.getOrNull() ?: continue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { editing = r.copy(enabled = e.enabled) }) {
                        Text(if (lang == AppLanguage.AR) r.nameAr else r.nameEn, fontWeight = FontWeight.SemiBold)
                        Note(r.conditions.joinToString(" ∧ ") { "${it.parameter.key} ${it.op.name}" + (if (it.op in listOf(CondOp.GT, CondOp.GTE, CondOp.LT, CondOp.LTE, CondOp.ABS_DIFF_GT)) " ${Num.fmt(it.value, 2)}" else "") + (it.parameter2?.let { p -> " ${p.key}" } ?: "") } +
                            " → ${r.severity.name}" + (if (e.builtIn) " · built-in" else ""))
                    }
                    Switch(e.enabled, { scope.launch { repo.saveRule(r.copy(enabled = it), if (it) "enabled" else "disabled") } }, enabled = admin.value)
                }
            }
        }
    }
    editing?.let { RuleEditor(it, onDismiss = { editing = null }, onDelete = { deleting = it.id; editing = null }) { r, reason -> scope.launch { repo.saveRule(r, reason) }; editing = null } }
    deleting?.let { id -> ConfirmDialog(stringResource(R.string.delete), id, { deleting = null }) { scope.launch { repo.dao.deleteRule(id) }; deleting = null } }
}

@Composable
private fun RuleEditor(initial: Rule, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (Rule, String) -> Unit) {
    var r by remember(initial.id) { mutableStateOf(initial) }
    var values by remember(initial.id) { mutableStateOf(initial.conditions.map { it.value.toString() }) }
    var reason by remember(initial.id) { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.edit_rule)) }, text = {
        AdminGate {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                TextInput(stringResource(R.string.name_en), r.nameEn, { r = r.copy(nameEn = it) })
                TextInput(stringResource(R.string.name_ar), r.nameAr, { r = r.copy(nameAr = it) })
                r.conditions.forEachIndexed { i, c ->
                    Text(stringResource(R.string.condition_n, i + 1), fontWeight = FontWeight.SemiBold)
                    Dropdown(stringResource(R.string.parameter), Parameter.entries, c.parameter, { paramLabel(it) }, { p -> r = r.copy(conditions = r.conditions.toMutableList().also { it[i] = c.copy(parameter = p) }) })
                    Dropdown(stringResource(R.string.operator), CondOp.entries, c.op, { it.name }, { o -> r = r.copy(conditions = r.conditions.toMutableList().also { it[i] = c.copy(op = o) }) })
                    if (c.op in listOf(CondOp.GT, CondOp.GTE, CondOp.LT, CondOp.LTE, CondOp.ABS_DIFF_GT)) NumberField(stringResource(R.string.value), values.getOrElse(i) { "" }, { v -> values = values.toMutableList().also { l -> while (l.size <= i) l.add(""); l[i] = v } })
                    if (c.op == CondOp.ABS_DIFF_GT) Dropdown(stringResource(R.string.second_parameter), Parameter.entries, c.parameter2, { paramLabel(it) }, { p -> r = r.copy(conditions = r.conditions.toMutableList().also { it[i] = c.copy(parameter2 = p) }) })
                }
                ChipsRow {
                    OutlinedButton(onClick = { r = r.copy(conditions = r.conditions + Condition(Parameter.MOISTURE, CondOp.PRESENT)); values = values + "0" }) { Text(stringResource(R.string.add_condition)) }
                    if (r.conditions.size > 1) OutlinedButton(onClick = { r = r.copy(conditions = r.conditions.dropLast(1)); values = values.dropLast(1) }) { Text(stringResource(R.string.remove_condition)) }
                }
                Dropdown(stringResource(R.string.action), ActionType.entries, r.action, { it.name }, { r = r.copy(action = it) })
                Dropdown(stringResource(R.string.severity), FindingSeverity.entries, r.severity, { it.name }, { r = r.copy(severity = it) })
                Dropdown(stringResource(R.string.quality_axis), listOf<QualityAxis?>(null) + QualityAxis.entries, r.axis, { it?.let { a -> res("axis_" + a.name.lowercase(), a.name) } ?: "—" }, { r = r.copy(axis = it) })
                NumberField(stringResource(R.string.penalty), r.penalty.toString(), { v -> Num.parse(v)?.toInt()?.let { r = r.copy(penalty = it.coerceIn(0, 100)) } })
                Dropdown(stringResource(R.string.suspicion_weight), SuspicionWeight.entries, r.suspicion, { it.name }, { r = r.copy(suspicion = it) })
                Dropdown(stringResource(R.string.suggested_test), listOf<TestKind?>(null) + TestKind.entries, r.suggestTest, { it?.let { t -> res("test_" + t.name.lowercase(), t.name) } ?: "—" }, { r = r.copy(suggestTest = it) })
                TextInput(stringResource(R.string.explanation_en), r.explanationEn, { r = r.copy(explanationEn = it) }, singleLine = false)
                TextInput(stringResource(R.string.explanation_ar), r.explanationAr, { r = r.copy(explanationAr = it) }, singleLine = false)
                TextInput(stringResource(R.string.source), r.source, { r = r.copy(source = it) })
                TextInput(stringResource(R.string.change_reason), reason, { reason = it })
                OutlinedButton(onClick = onDelete) { Text(stringResource(R.string.delete)) }
            }
        }
    }, confirmButton = {
        TextButton(enabled = r.nameEn.isNotBlank() && r.nameAr.isNotBlank() && reason.isNotBlank(), onClick = {
            val conds = r.conditions.mapIndexed { i, c -> c.copy(value = Num.parse(values.getOrElse(i) { "" }) ?: c.value) }
            onSave(r.copy(conditions = conds, version = r.version + 1), reason)
        }) { Text(stringResource(R.string.save)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

// ------------------------------------------------------------------ Adulteration suspicion

@Composable
fun AdulterationScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    var sampleId by remember { mutableStateOf<Long?>(null) }
    var eval by remember { mutableStateOf<Repository.Evaluation?>(null) }
    LabScaffold(stringResource(R.string.sec_adulteration), onBack) {
        Note(stringResource(R.string.adulteration_intro), AlertRed)
        SamplePicker(sampleId) { sampleId = it.id; scope.launch { eval = repo.evaluate(it.id) } }
        eval?.let { e ->
            val cls = e.quality.suspicion
            val color = when (cls) { SuspicionClass.NO_UNUSUAL_INDICATORS -> OkGreen; SuspicionClass.REMEASURE -> WarnOrange; SuspicionClass.LAB_TEST_RECOMMENDED -> AlertRed; SuspicionClass.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant; SuspicionClass.LAB_DOCUMENTED -> MaterialTheme.colorScheme.primary }
            SectionCard(stringResource(R.string.classification)) {
                Text(res("susp_" + cls.name.lowercase(), cls.name), color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                if (cls == SuspicionClass.LAB_DOCUMENTED) {
                    val lab = e.measurements.firstOrNull { it.parameter == Parameter.SUGAR_ADULTERATION_TEST }
                    lab?.let { KeyValue(stringResource(R.string.lab_result), stringResource(if (it.value > 0.5) R.string.lab_positive else R.string.lab_negative)) }
                }
                Note(stringResource(R.string.no_verdict_note))
            }
            SectionCard(stringResource(R.string.contributing_indicators)) {
                val rel = e.inference.findings.filter { it.suspicion != SuspicionWeight.NONE }
                if (rel.isEmpty()) Note(stringResource(R.string.no_findings))
                FindingsView(e.inference.copy(findings = rel))
            }
            SectionCard(stringResource(R.string.tests_performed)) {
                val checks = listOf(Parameter.MOISTURE, Parameter.DENSITY, Parameter.VISCOSITY_DYNAMIC, Parameter.VISCOSITY_RELATIVE, Parameter.SPECTRAL_SIMILARITY, Parameter.CRYSTAL_AREA_FRACTION, Parameter.SUCROSE, Parameter.FRUCTOSE_PLUS_GLUCOSE, Parameter.ELECTRICAL_CONDUCTIVITY, Parameter.SUGAR_ADULTERATION_TEST)
                for (p in checks) {
                    val m = e.measurements.filter { it.parameter == p }.maxByOrNull { it.timestampMs }
                    KeyValue(paramLabel(p), m?.let { "${Num.fmt(it.value, 3)} ${it.unit} · ${provLabel(it.provenance)}" } ?: stringResource(R.string.not_performed), if (m == null) AlertRed else MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}
