package ps.ame.honeylab.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.microscopy.ImageScale
import ps.ame.honeylab.core.microscopy.LabelSource
import ps.ame.honeylab.core.microscopy.MicroscopyAnalyzer
import ps.ame.honeylab.core.microscopy.ParticleAnalysis
import ps.ame.honeylab.core.microscopy.PollenLabel
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.MethodCatalogue
import ps.ame.honeylab.core.standards.StandardsSeed
import ps.ame.honeylab.data.CalKind
import ps.ame.honeylab.data.CalibrationStore
import ps.ame.honeylab.data.HoneyTypeEntity
import ps.ame.honeylab.data.PollenLabelEntity
import ps.ame.honeylab.ui.components.AnnotatedImage
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.Dropdown
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.Overlay
import ps.ame.honeylab.ui.components.SaveResultsPanel
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.paramLabel
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import ps.ame.honeylab.util.TfliteClassifier
import java.io.File
import kotlin.math.sqrt

// ------------------------------------------------------------------ Microscopy

@Composable
fun MicroscopyScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var imagePath by remember { mutableStateOf("") }
    var scale by remember { mutableStateOf<Pair<Double, Long>?>(null) }
    var calibrating by remember { mutableStateOf(false) }
    var p1 by remember { mutableStateOf<Offset?>(null) }
    var p2 by remember { mutableStateOf<Offset?>(null) }
    var knownUm by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<LabResult<ParticleAnalysis>?>(null) }
    var labelFor by remember { mutableStateOf<Int?>(null) }
    val labels = remember { mutableStateMapOf<Int, PollenLabel>() }
    val allLabels by repo.dao.pollenLabels().collectAsState(initial = emptyList())
    val models by repo.dao.models().collectAsState(initial = emptyList())
    val pollenModel = models.firstOrNull { it.task == "pollen_image" && it.status == "ACTIVE" && it.path != null }
    var minUm by remember { mutableStateOf("10") }
    var maxUm by remember { mutableStateOf("100") }
    LaunchedEffect(Unit) { scale = store.umPerPixel() }

    LabScaffold(stringResource(R.string.sec_microscopy), onBack) {
        Note(stringResource(R.string.microscopy_intro))
        SectionCard(stringResource(R.string.image_scale)) {
            KeyValue(stringResource(R.string.image_scale), scale?.let { Num.fmt(it.first, 4) + " µm/px" } ?: stringResource(R.string.none), if (scale == null) AlertRed else OkGreen)
            Note(stringResource(R.string.microscope_scale_note))
            ChipsRow { FilterChip(calibrating, { calibrating = !calibrating }, { Text(stringResource(R.string.calibrate_with_micrometer)) }) }
            if (calibrating) {
                NumberField(stringResource(R.string.known_length_um), knownUm, { knownUm = it }, unit = "µm")
                Button(enabled = p1 != null && p2 != null && Num.parse(knownUm) != null, onClick = {
                    val d = sqrt(((p1!!.x - p2!!.x) * (p1!!.x - p2!!.x) + (p1!!.y - p2!!.y) * (p1!!.y - p2!!.y)).toDouble())
                    when (val s = ImageScale.fromReference(Num.parse(knownUm)!!, d, System.currentTimeMillis())) {
                        is LabResult.Ok -> scope.launch {
                            store.save(CalKind.SCALE_UM, "stage micrometer", JSONObject().put("umPerPx", s.value.umPerPixel).put("imageWidth", bmp?.width ?: 0), prefs.calibrationValidityDays)
                            scale = store.umPerPixel(); calibrating = false; toast(ctx, ctx.getString(R.string.saved))
                        }
                        is LabResult.Refused -> toast(ctx, ctx.getString(R.string.issue_scale_reference_too_short))
                    }
                }) { Text(stringResource(R.string.save_calibration)) }
            }
        }
        SectionCard(stringResource(R.string.micro_image)) {
            ImageSourceButtons("micro") { uri ->
                scope.launch {
                    bmp = withContext(Dispatchers.IO) { Images.load(ctx, uri, 1600) }
                    imagePath = bmp?.let { Images.save(it, repo.mediaDir(), "micro").absolutePath } ?: ""
                    result = null; labels.clear(); p1 = null; p2 = null
                }
            }
            bmp?.let { b ->
                val res = (result as? LabResult.Ok)?.value
                val ov = res?.particles?.mapIndexed { i, p ->
                    val c = when { labels.containsKey(i) -> OkGreen; res.pollenCandidates.contains(p) -> HoneyGold; else -> Color.Red }
                    Overlay(Roi(p.blob.minX, p.blob.minY, p.blob.width, p.blob.height), c)
                }.orEmpty()
                val pts = listOfNotNull(p1?.let { it to Color.Cyan }, p2?.let { it to Color.Cyan })
                AnnotatedImage(b, ov, pts) { x, y ->
                    if (calibrating) { if (p1 == null || p2 != null) { p1 = Offset(x, y); p2 = null } else p2 = Offset(x, y) }
                    else res?.particles?.indexOfFirst { x >= it.blob.minX - 3 && x <= it.blob.maxX + 3 && y >= it.blob.minY - 3 && y <= it.blob.maxY + 3 }?.takeIf { it >= 0 }?.let { labelFor = it }
                }
                NumberField(stringResource(R.string.pollen_min_um), minUm, { minUm = it })
                NumberField(stringResource(R.string.pollen_max_um), maxUm, { maxUm = it })
                Button(onClick = {
                    scope.launch {
                        result = withContext(Dispatchers.Default) {
                            MicroscopyAnalyzer.analyze(Images.toArgb(b), scale?.let { ImageScale(it.first, "cal", 0) }, Num.parse(minUm) ?: 10.0, Num.parse(maxUm) ?: 100.0)
                        }
                    }
                }) { Text(stringResource(R.string.analyze)) }
            }
        }
        when (val r = result) {
            is LabResult.Ok -> {
                val v = r.value
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.particles), v.particles.size.toString())
                    v.sizeSummaryUm?.let {
                        KeyValue(stringResource(R.string.mean_size), "${Num.fmt(it.mean, 1)} ± ${Num.fmt(it.sd, 1)} µm (n=${it.n})")
                        KeyValue(stringResource(R.string.size_range), "${Num.fmt(it.min, 1)} – ${Num.fmt(it.max, 1)} µm")
                    }
                    KeyValue(stringResource(R.string.pollen_candidates), v.pollenCandidates.size.toString())
                    KeyValue(stringResource(R.string.mean_circularity), Num.fmt(v.particles.map { it.circularity }.average().takeIf { it.isFinite() }, 2))
                    Note(stringResource(R.string.tap_particle_to_label))
                    IssuesView(v.issues)
                }
                SectionCard(stringResource(R.string.pollen_spectrum)) {
                    val lbls = allLabels.map { PollenLabel(it.particleIndex, it.taxon, LabelSource.valueOf(it.source)) }
                    val spectrum = MicroscopyAnalyzer.pollenSpectrum(lbls)
                    for ((taxon, pct) in spectrum.entries.sortedByDescending { it.value }) KeyValue(taxon, Num.fmt(pct, 1) + " %")
                    KeyValue(stringResource(R.string.labelled_grains), lbls.count { it.source != LabelSource.MODEL_SUGGESTED }.toString())
                    if (!MicroscopyAnalyzer.isCountSufficient(lbls)) Note(stringResource(R.string.pollen_count_insufficient), AlertRed)
                }
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
    }

    labelFor?.let { idx ->
        val particle = (result as? LabResult.Ok)?.value?.particles?.getOrNull(idx)
        var taxon by remember(idx) { mutableStateOf("") }
        var suggestion by remember(idx) { mutableStateOf<String?>(null) }
        AlertDialog(onDismissRequest = { labelFor = null }, title = { Text(stringResource(R.string.label_pollen)) }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                particle?.diameterUm?.let { Text("Ø ${Num.fmt(it, 1)} µm · circ ${Num.fmt(particle.circularity, 2)}") }
                TextInput(stringResource(R.string.taxon), taxon, { taxon = it })
                val known = allLabels.map { it.taxon }.distinct().take(8)
                ChipsRow { known.forEach { k -> FilterChip(taxon == k, { taxon = k }, { Text(k) }) } }
                if (pollenModel != null && particle != null && bmp != null) OutlinedButton(onClick = {
                    scope.launch {
                        suggestion = withContext(Dispatchers.Default) {
                            runCatching {
                                TfliteClassifier(File(pollenModel.path!!), pollenModel.labelsCsv.split(','), pollenModel.id).use { m ->
                                    val b = particle.blob
                                    val crop = Images.toArgb(bmp!!).crop(Roi(b.minX - 4, b.minY - 4, b.width + 8, b.height + 8))
                                    m.classify(crop).first().let { "${it.first} (${Num.fmt(it.second.toDouble(), 2)})" }
                                }
                            }.getOrNull()
                        }
                        suggestion?.let { taxon = it.substringBefore(" (") }
                    }
                }) { Text(stringResource(R.string.suggest_with_model)) }
                suggestion?.let { Note(stringResource(R.string.model_suggestion, it)) }
            }
        }, confirmButton = {
            TextButton(enabled = taxon.isNotBlank() && particle != null, onClick = {
                val src = if (suggestion != null && suggestion!!.startsWith(taxon)) LabelSource.MODEL_CONFIRMED_BY_USER else LabelSource.MANUAL
                labels[idx] = PollenLabel(idx, taxon, src)
                scope.launch {
                    repo.dao.insertPollenLabel(PollenLabelEntity(sampleId = null, imagePath = imagePath, particleIndex = idx, cx = particle!!.blob.cx, cy = particle.blob.cy,
                        diameterUm = particle.diameterUm, taxon = taxon.trim(), source = src.name))
                }
                labelFor = null
            }) { Text(stringResource(R.string.ok)) }
        }, dismissButton = { TextButton(onClick = { labelFor = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

// ------------------------------------------------------------------ Chemistry (external analyses)

private val chemistryParams = listOf(
    Parameter.FRUCTOSE, Parameter.GLUCOSE, Parameter.SUCROSE, Parameter.MOISTURE, Parameter.FREE_ACIDITY, Parameter.PH,
    Parameter.ELECTRICAL_CONDUCTIVITY, Parameter.HMF, Parameter.DIASTASE, Parameter.WATER_INSOLUBLE,
)
private val flagParams = listOf(Parameter.PESTICIDE_RESIDUES_FLAG, Parameter.HEAVY_METALS_FLAG, Parameter.SUGAR_ADULTERATION_TEST)

/** Keyword patterns used to pre-fill fields from an OCR'd lab report (user must confirm every value). */
private val ocrKeys = mapOf(
    Parameter.FRUCTOSE to listOf("fructose"), Parameter.GLUCOSE to listOf("glucose"), Parameter.SUCROSE to listOf("sucrose", "saccharose"),
    Parameter.MOISTURE to listOf("moisture", "water content"), Parameter.FREE_ACIDITY to listOf("free acid", "acidity"), Parameter.PH to listOf("ph"),
    Parameter.ELECTRICAL_CONDUCTIVITY to listOf("conductivity", "ec"), Parameter.HMF to listOf("hmf", "hydroxymethylfurfural"),
    Parameter.DIASTASE to listOf("diastase", "dn"), Parameter.WATER_INSOLUBLE to listOf("insoluble"),
)

fun parseReport(text: String): Map<Parameter, String> {
    val out = HashMap<Parameter, String>()
    val num = Regex("""(-?\d+(?:[.,]\d+)?)""")
    for (line in text.lines()) {
        val l = line.lowercase()
        for ((p, keys) in ocrKeys) {
            if (p in out) continue
            if (keys.any { k -> Regex("""\b${Regex.escape(k)}\b""").containsMatchIn(l) }) {
                val after = l.substringAfter(keys.first { Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(l) })
                num.find(after)?.let { out[p] = it.value.replace(',', '.') }
            }
        }
    }
    return out
}

@Composable
fun ChemistryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    val values = remember { mutableStateMapOf<Parameter, String>() }
    val flags = remember { mutableStateMapOf<Parameter, Int>() } // 0 not tested, 1 negative / compliant, 2 positive / non-compliant
    var lab by remember { mutableStateOf("") }
    var reportRef by remember { mutableStateOf("") }
    var ocrNote by remember { mutableStateOf<String?>(null) }
    val types by repo.dao.honeyTypes().collectAsState(initial = emptyList())
    var type by remember { mutableStateOf<HoneyTypeEntity?>(null) }
    var limits by remember { mutableStateOf(StandardsSeed.limits) }
    LaunchedEffect(Unit) { limits = repo.limits() }
    val lang = AppLanguage.current()

    LabScaffold(stringResource(R.string.sec_chemistry), onBack) {
        Note(stringResource(R.string.chemistry_intro), AlertRed)
        SectionCard(stringResource(R.string.read_report_ocr)) {
            Note(stringResource(R.string.ocr_note))
            ImageSourceButtons("report") { uri ->
                val input = runCatching { InputImage.fromFilePath(ctx, uri) }.getOrNull()
                if (input == null) ocrNote = ctx.getString(R.string.operation_failed)
                else TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).process(input)
                    .addOnSuccessListener { t ->
                        val found = parseReport(t.text)
                        found.forEach { (p, v) -> values[p] = v }
                        ocrNote = ctx.getString(R.string.ocr_found, found.size)
                    }
                    .addOnFailureListener { ocrNote = ctx.getString(R.string.operation_failed) }
            }
            ocrNote?.let { Note(it, HoneyGold) }
        }
        SectionCard(stringResource(R.string.lab_source)) {
            TextInput(stringResource(R.string.laboratory_name), lab, { lab = it })
            TextInput(stringResource(R.string.report_reference), reportRef, { reportRef = it })
            Dropdown(stringResource(R.string.honey_type), types, type, { if (lang == AppLanguage.AR) it.nameAr else it.nameEn }, { type = it })
        }
        val scopes = type?.scopesCsv?.split(',')?.mapNotNull { runCatching { HoneyScope.valueOf(it) }.getOrNull() }?.toSet() ?: emptySet()
        for (p in chemistryParams) SectionCard(paramLabel(p)) {
            NumberField(paramLabel(p), values[p] ?: "", { values[p] = it }, unit = p.defaultUnit.takeIf { it.isNotBlank() })
            MethodCatalogue.of(p)?.let { m ->
                Note(stringResource(R.string.method) + ": " + (if (lang == AppLanguage.AR) m.methodAr else m.methodEn))
                Note(stringResource(R.string.instrument) + ": " + (if (lang == AppLanguage.AR) m.instrumentAr else m.instrumentEn) + " · " + m.reference)
            }
            val lim = StandardsSeed.applicable(limits, scopes, p)
            for (l in lim) Note("${stringResource(R.string.reference_limit)}: ${if (l.op.name == "MAX") "≤" else "≥"} ${Num.fmt(l.value, 2)} ${l.unit} — ${l.source} ${l.clause}" + if (!l.verified) " (${stringResource(R.string.unverified)})" else "")
            Num.parse(values[p] ?: "")?.let { v ->
                for (c in StandardsSeed.check(limits, scopes, p, v)) KeyValue(stringResource(R.string.limit_check), stringResource(if (c.pass) R.string.within_limit else R.string.exceeds_limit), if (c.pass) OkGreen else AlertRed)
            }
        }
        for (p in flagParams) SectionCard(paramLabel(p)) {
            ChipsRow {
                FilterChip((flags[p] ?: 0) == 0, { flags[p] = 0 }, { Text(stringResource(R.string.not_tested)) })
                FilterChip(flags[p] == 1, { flags[p] = 1 }, { Text(stringResource(R.string.lab_negative)) })
                FilterChip(flags[p] == 2, { flags[p] = 2 }, { Text(stringResource(R.string.lab_positive)) })
            }
            MethodCatalogue.of(p)?.let { m -> Note(stringResource(R.string.method) + ": " + (if (lang == AppLanguage.AR) m.methodAr else m.methodEn) + " · " + m.reference) }
        }
        val ms = buildList {
            for (p in chemistryParams) Num.parse(values[p] ?: "")?.let { add(Measurement(p, it, p.defaultUnit, Provenance.ENTERED, null, "lab_report:${reportRef.ifBlank { "-" }}", true)) }
            val f = values[Parameter.FRUCTOSE]?.let { Num.parse(it) }; val g = values[Parameter.GLUCOSE]?.let { Num.parse(it) }
            if (f != null && g != null) add(Measurement(Parameter.FRUCTOSE_PLUS_GLUCOSE, f + g, "g/100g", Provenance.ENTERED, null, "lab_report_sum", true))
            for (p in flagParams) flags[p]?.takeIf { it > 0 }?.let { add(Measurement(p, if (it == 2) 1.0 else 0.0, "flag", Provenance.ENTERED, null, "lab_report:${reportRef.ifBlank { "-" }}", true)) }
        }
        if (ms.isEmpty()) Note(stringResource(R.string.enter_values_to_save))
        else SaveResultsPanel(ms, onReset = { values.clear(); flags.clear() }, instrument = lab.ifBlank { "external_lab" })
    }
}
