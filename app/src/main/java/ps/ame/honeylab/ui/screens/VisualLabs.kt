package ps.ame.honeylab.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.Alignment
import ps.ame.honeylab.core.ai.SceneDetection
import ps.ame.honeylab.core.ai.SmartVision
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.color.ColorCalibration
import ps.ame.honeylab.core.color.ColorScience
import ps.ame.honeylab.core.color.ColorStats
import ps.ame.honeylab.core.color.PfundEstimator
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.image.CrystallizationAnalyzer
import ps.ame.honeylab.core.image.CrystallizationResult
import ps.ame.honeylab.core.image.FermentationIndicators
import ps.ame.honeylab.core.image.ImpurityKind
import ps.ame.honeylab.core.image.ImpurityResult
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.image.StorageTrend
import ps.ame.honeylab.core.image.TransparencyResult
import ps.ame.honeylab.core.stats.LinearFit
import ps.ame.honeylab.data.CalibrationStore
import ps.ame.honeylab.data.VisualPipeline
import ps.ame.honeylab.ui.components.AnnotatedImage
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.LineChart
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.Overlay
import ps.ame.honeylab.ui.components.RoiPicker
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.SaveResultsPanel
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.res
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num

/** Holds a loaded analysis image and a two-tap ROI. */
class ImageSlot {
    var bitmap by mutableStateOf<Bitmap?>(null)
    val roi = RoiPicker()
    fun clear() { bitmap = null; roi.roi = null; roi.first = null }
}

@Composable
fun ImageSlotView(slot: ImageSlot, prefix: String, hint: String, extra: List<Overlay> = emptyList(), points: List<Pair<Offset, Color>> = emptyList()) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    Note(hint)
    ImageSourceButtons(prefix) { uri -> scope.launch { slot.bitmap = withContext(Dispatchers.IO) { Images.load(ctx, uri) }; slot.roi.roi = null } }
    slot.bitmap?.let { b ->
        val ov = buildList { slot.roi.roi?.let { add(Overlay(it, HoneyGold)) }; addAll(extra) }
        val pts = buildList { slot.roi.first?.let { add(it to HoneyGold) }; addAll(points) }
        AnnotatedImage(b, ov, pts) { x, y -> slot.roi.tap(x, y) }
        Note(stringResource(R.string.roi_hint))
    }
}

// ------------------------------------------------------------------ Colour lab

@Composable
fun ColorLabScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    val a = remember { ImageSlot() }
    val b = remember { ImageSlot() }
    var cal by remember { mutableStateOf<Pair<ColorCalibration, Long>?>(null) }
    var pfundCurve by remember { mutableStateOf<LinearFit?>(null) }
    var stats by remember { mutableStateOf<LabResult<ColorStats>?>(null) }
    var statsB by remember { mutableStateOf<LabResult<ColorStats>?>(null) }
    var scene by remember { mutableStateOf<SceneDetection?>(null) }
    var useWb by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { cal = store.color(); pfundCurve = store.pfund() }

    LabScaffold(stringResource(R.string.sec_color), onBack) {
        SectionCard(stringResource(R.string.calibration_status)) {
            KeyValue(stringResource(R.string.color_calibration), if (cal != null) stringResource(R.string.valid) + " (ΔE₀₀ ${Num.fmt(cal!!.first.residualDeltaE, 2)})" else stringResource(R.string.none),
                if (cal != null) OkGreen else AlertRed)
            KeyValue(stringResource(R.string.pfund_curve), if (pfundCurve != null) "n=${pfundCurve!!.n}, R²=${Num.fmt(pfundCurve!!.r2, 3)}" else stringResource(R.string.none))
        }
        SectionCard(stringResource(R.string.sample_image)) {
            ImageSlotView(a, "color", stringResource(R.string.color_photo_hint), listOfNotNull(scene?.whiteCard?.let { Overlay(it.roi, Color.White) }))
            ChipsRow {
                OutlinedButton(enabled = a.bitmap != null, onClick = {
                    scope.launch {
                        val d = withContext(Dispatchers.Default) { SmartVision.detect(Images.toArgb(a.bitmap!!)) }
                        scene = d
                        d.honey?.let { a.roi.roi = it.roi }
                    }
                }) { Text(stringResource(R.string.auto_detect)) }
                Button(enabled = a.bitmap != null, onClick = {
                    scope.launch {
                        stats = withContext(Dispatchers.Default) {
                            var img = Images.toArgb(a.bitmap!!)
                            val gains = scene?.whiteBalanceGains
                            if (cal == null && useWb && gains != null) img = SmartVision.whiteBalance(img, gains)
                            VisualPipeline.color(img, a.roi.roi, cal?.first)
                        }
                    }
                }) { Text(stringResource(R.string.analyze)) }
            }
            scene?.let { d ->
                KeyValue(stringResource(R.string.detected_honey), d.honey?.let { stringResource(R.string.confidence_pct, Num.fmt(it.confidence * 100, 0)) } ?: stringResource(R.string.not_found), if (d.honey == null) AlertRed else OkGreen)
                KeyValue(stringResource(R.string.detected_card), if (d.whiteCard != null) "✓" else stringResource(R.string.not_found))
                if (cal == null && d.whiteBalanceGains != null) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(useWb, { useWb = it }); Text(stringResource(R.string.use_white_balance))
                }
            }
        }
        when (val s = stats) {
            is LabResult.Ok -> {
                val v = s.value
                SectionCard(stringResource(R.string.results)) {
                    KeyValue("RGB", "${Num.fmt(v.meanRgb.r, 0)}, ${Num.fmt(v.meanRgb.g, 0)}, ${Num.fmt(v.meanRgb.b, 0)}")
                    KeyValue("HSV", "${Num.fmt(v.meanHsv.h, 1)}°, ${Num.fmt(v.meanHsv.s * 100, 1)}%, ${Num.fmt(v.meanHsv.v * 100, 1)}%")
                    KeyValue("CIELAB L*, a*, b*", "${Num.fmt(v.meanLab.l, 1)}, ${Num.fmt(v.meanLab.a, 1)}, ${Num.fmt(v.meanLab.b, 1)}")
                    KeyValue(stringResource(R.string.chroma), Num.fmt(v.meanLab.chroma, 1))
                    KeyValue(stringResource(R.string.saturation), Num.fmt(v.meanHsv.s * 100, 1) + " %")
                    KeyValue(stringResource(R.string.intensity), Num.fmt(100 - v.meanLab.l, 1))
                    KeyValue(stringResource(R.string.homogeneity), Num.fmt(v.homogeneity, 0) + " / 100")
                    KeyValue(stringResource(R.string.pixels_used), v.pixelCount.toString())
                    if (!v.calibrated) Note(stringResource(R.string.lab_uncalibrated_note), AlertRed)
                    val pf = PfundEstimator.estimate(v.meanLab.l, pfundCurve, v.calibrated)
                    when (pf) {
                        is LabResult.Ok -> {
                            KeyValue(stringResource(R.string.pfund_estimate), "${Num.fmt(pf.value.mm, 0)} ± ${Num.fmt(pf.value.halfWidth95, 0)} mm")
                            KeyValue(stringResource(R.string.usda_class), res("usda_" + pf.value.usdaClass.name.lowercase(), pf.value.usdaClass.name))
                        }
                        is LabResult.Refused -> IssuesView(pf.reasons)
                    }
                    IssuesView(s.warnings)
                }
                val ms = VisualPipeline.colorMeasurements(v).toMutableList()
                (PfundEstimator.estimate(v.meanLab.l, pfundCurve, v.calibrated) as? LabResult.Ok)?.let {
                    ms += Measurement(Parameter.PFUND_MM, it.value.mm, "mm", Provenance.ESTIMATED, it.value.halfWidth95, "pfund_curve_from_L", true)
                }
                SaveResultsPanel(ms, onReset = { stats = null; a.clear() }, calibrationId = cal?.second)
            }
            is LabResult.Refused -> IssuesView(s.reasons)
            null -> {}
        }
        SectionCard(stringResource(R.string.color_difference)) {
            ImageSlotView(b, "color_b", stringResource(R.string.second_sample_hint))
            Button(enabled = b.bitmap != null && stats is LabResult.Ok, onClick = {
                scope.launch { statsB = withContext(Dispatchers.Default) { VisualPipeline.color(Images.toArgb(b.bitmap!!), b.roi.roi, cal?.first) } }
            }) { Text(stringResource(R.string.compare)) }
            val s1 = (stats as? LabResult.Ok)?.value; val s2 = (statsB as? LabResult.Ok)?.value
            if (s1 != null && s2 != null) {
                KeyValue("ΔE₀₀ (CIEDE2000)", Num.fmt(ColorScience.deltaE2000(s1.meanLab, s2.meanLab), 2))
                KeyValue("ΔE*ab (1976)", Num.fmt(ColorScience.deltaE76(s1.meanLab, s2.meanLab), 2))
                Note(stringResource(R.string.delta_e_note))
            }
        }
        StorageTrendCard(Parameter.COLOR_L)
    }
}

/** Change of a parameter over storage time for one sample (approved measurements only). */
@Composable
fun StorageTrendCard(parameter: Parameter) {
    val repo = LocalRepo.current
    var sampleId by remember { mutableStateOf<Long?>(null) }
    SectionCard(stringResource(R.string.storage_trend)) {
        SamplePicker(sampleId) { sampleId = it.id }
        val id = sampleId
        if (id != null) {
            val ms by repo.dao.measurements(id).collectAsState(initial = emptyList())
            val series = ms.filter { it.approved && it.parameterKey == parameter.key }.sortedBy { it.timestampMs }
            if (series.size < 2) Note(stringResource(R.string.need_more_observations))
            else {
                val t0 = series.first().timestampMs
                val days = series.map { (it.timestampMs - t0) / 86_400_000.0 }.toDoubleArray()
                val vals = series.map { it.value }.toDoubleArray()
                LineChart(listOf(days to vals), listOf(HoneyGold))
                when (val d = StorageTrend.drift(days, vals)) {
                    is LabResult.Ok -> KeyValue(stringResource(R.string.drift_per_day), Num.fmt(d.value.slope, 3) + " (R² ${Num.fmt(d.value.r2, 2)})")
                    is LabResult.Refused -> IssuesView(d.reasons)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Transparency lab

@Composable
fun TransparencyLabScreen(onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val sample = remember { ImageSlot() }
    val blank = remember { ImageSlot() }
    val dark = remember { ImageSlot() }
    var result by remember { mutableStateOf<LabResult<TransparencyResult>?>(null) }
    LabScaffold(stringResource(R.string.sec_transparency), onBack) {
        Note(stringResource(R.string.transparency_intro))
        SectionCard(stringResource(R.string.blank_reference)) { ImageSlotView(blank, "blank", stringResource(R.string.blank_hint)) }
        SectionCard(stringResource(R.string.sample_image)) { ImageSlotView(sample, "trans", stringResource(R.string.backlit_hint)) }
        SectionCard(stringResource(R.string.dark_frame_optional)) { ImageSlotView(dark, "dark", stringResource(R.string.dark_hint)) }
        Button(enabled = sample.bitmap != null && blank.bitmap != null && sample.roi.roi != null && blank.roi.roi != null, onClick = {
            scope.launch {
                result = withContext(Dispatchers.Default) {
                    VisualPipeline.transparency(Images.toArgb(sample.bitmap!!), sample.roi.roi!!, Images.toArgb(blank.bitmap!!), blank.roi.roi!!, dark.bitmap?.let { Images.toArgb(it) })
                }
            }
        }) { Text(stringResource(R.string.analyze)) }
        when (val r = result) {
            is LabResult.Ok -> {
                val v = r.value
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.rel_transmittance), "R ${Num.fmt(v.tR, 3)} · G ${Num.fmt(v.tG, 3)} · B ${Num.fmt(v.tB, 3)}")
                    KeyValue(stringResource(R.string.rel_transmittance) + " (Y)", Num.fmt(v.tGray, 3))
                    KeyValue(stringResource(R.string.rel_absorbance), "R ${Num.fmt(v.aR, 3)} · G ${Num.fmt(v.aG, 3)} · B ${Num.fmt(v.aB, 3)}")
                    KeyValue(stringResource(R.string.turbidity_index), Num.fmt(v.turbidityIndex, 4))
                    Note(stringResource(R.string.relative_only_note))
                    IssuesView(r.warnings)
                }
                SaveResultsPanel(VisualPipeline.transparencyMeasurements(v), onReset = { result = null; sample.clear() })
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
        StorageTrendCard(Parameter.TRANSMITTANCE_REL)
    }
}

// ------------------------------------------------------------------ Impurity lab

@Composable
fun ImpurityLabScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    val slot = remember { ImageSlot() }
    var scale by remember { mutableStateOf<Pair<Double, Long>?>(null) }
    var result by remember { mutableStateOf<LabResult<ImpurityResult>?>(null) }
    var sensitivity by remember { mutableStateOf(4f) }
    LaunchedEffect(Unit) { scale = store.mmPerPixel() }
    val roiOffset = slot.roi.roi
    val overlays = (result as? LabResult.Ok)?.value?.objects?.map { o ->
        val c = when (o.kind) { ImpurityKind.LARGE_VISIBLE_OBJECT -> AlertRed; ImpurityKind.SEDIMENT -> Color.Magenta; ImpurityKind.LIGHT_FLOATING_FRAGMENT -> Color.Cyan; else -> Color.Red }
        Overlay(Roi((roiOffset?.x ?: 0) + o.blob.minX - 2, (roiOffset?.y ?: 0) + o.blob.minY - 2, o.blob.width + 4, o.blob.height + 4), c)
    }.orEmpty()
    LabScaffold(stringResource(R.string.sec_impurity), onBack) {
        Note(stringResource(R.string.impurity_intro))
        KeyValue(stringResource(R.string.image_scale), scale?.let { "${Num.fmt(it.first, 4)} mm/px" } ?: stringResource(R.string.none))
        SectionCard(stringResource(R.string.sample_image)) {
            ImageSlotView(slot, "impurity", stringResource(R.string.impurity_photo_hint), overlays)
            Text(stringResource(R.string.sensitivity) + ": " + Num.fmt(sensitivity.toDouble(), 1))
            Slider(sensitivity, { sensitivity = it }, valueRange = 2.5f..8f)
            Button(enabled = slot.bitmap != null, onClick = {
                scope.launch { result = withContext(Dispatchers.Default) { ps.ame.honeylab.core.image.ImpurityDetector.detect(Images.toArgb(slot.bitmap!!).let { img -> slot.roi.roi?.let { img.crop(it) } ?: img }, scale?.first, sensitivity.toDouble()) } }
            }) { Text(stringResource(R.string.analyze)) }
        }
        when (val r = result) {
            is LabResult.Ok -> {
                val v = r.value
                SectionCard(stringResource(R.string.results)) {
                    for (k in ImpurityKind.entries) KeyValue(res("impurity_" + k.name.lowercase(), k.name), v.count(k).toString())
                    KeyValue(stringResource(R.string.area_fraction), Num.fmt(v.areaFractionPercent, 3) + " %")
                    KeyValue(stringResource(R.string.vertical_distribution), v.verticalDistribution.joinToString(" / "))
                    if (scale != null) {
                        val sizes = v.objects.mapNotNull { it.sizeMm }
                        if (sizes.isNotEmpty()) KeyValue(stringResource(R.string.size_range_mm), "${Num.fmt(sizes.min(), 2)} – ${Num.fmt(sizes.max(), 2)}")
                    }
                    Note(stringResource(R.string.legend_impurities))
                    IssuesView(r.warnings)
                }
                SaveResultsPanel(VisualPipeline.impurityMeasurements(v), onReset = { result = null; slot.clear() }, calibrationId = scale?.second)
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
    }
}

// ------------------------------------------------------------------ Crystallization + fermentation indicators

@Composable
fun CrystalLabScreen(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    LabScaffold(stringResource(R.string.sec_crystal), onBack) {
        TabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.crystallization)) })
            Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.fermentation_indicators)) })
        }
        if (tab == 0) CrystalTab() else FermentationTab()
    }
}

@Composable
private fun CrystalTab() {
    val repo = LocalRepo.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    val slot = remember { ImageSlot() }
    var scale by remember { mutableStateOf<Pair<Double, Long>?>(null) }
    var mode by remember { mutableIntStateOf(0) } // 0 = analysis ROI, 1 = liquid reference, 2 = crystal reference
    var liquid by remember { mutableStateOf<Roi?>(null) }
    var crystal by remember { mutableStateOf<Roi?>(null) }
    var result by remember { mutableStateOf<LabResult<CrystallizationResult>?>(null) }
    LaunchedEffect(Unit) { scale = store.mmPerPixel() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Note(stringResource(R.string.crystallization_note))
        ChipsRow {
            FilterChip(mode == 0, { mode = 0 }, { Text(stringResource(R.string.mark_analysis_area)) })
            FilterChip(mode == 1, { mode = 1 }, { Text(stringResource(R.string.mark_liquid_ref)) })
            FilterChip(mode == 2, { mode = 2 }, { Text(stringResource(R.string.mark_crystal_ref)) })
        }
        // When marking references, capture the ROI picked into the right slot
        LaunchedEffect(slot.roi.roi, mode) {
            val r = slot.roi.roi ?: return@LaunchedEffect
            if (mode == 1) { liquid = r; slot.roi.roi = null } else if (mode == 2) { crystal = r; slot.roi.roi = null }
        }
        val extra = listOfNotNull(liquid?.let { Overlay(it, Color.Cyan) }, crystal?.let { Overlay(it, Color.White) })
        ImageSlotView(slot, "crystal", stringResource(R.string.crystal_photo_hint), extra)
        Button(enabled = slot.bitmap != null, onClick = {
            scope.launch {
                result = withContext(Dispatchers.Default) {
                    val full = Images.toArgb(slot.bitmap!!)
                    val area = slot.roi.roi
                    if (area == null) CrystallizationAnalyzer.analyze(full, scale?.first, liquid, crystal)
                    else {
                        fun shift(r: Roi?) = r?.let { Roi(it.x - area.x, it.y - area.y, it.w, it.h) }
                        CrystallizationAnalyzer.analyze(full.crop(area), scale?.first, shift(liquid), shift(crystal))
                    }
                }
            }
        }) { Text(stringResource(R.string.analyze)) }
        when (val r = result) {
            is LabResult.Ok -> {
                val v = r.value
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.crystal_area), Num.fmt(v.crystallizedAreaPercent, 1) + " %")
                    KeyValue(stringResource(R.string.crystal_uniformity), Num.fmt(v.uniformity, 0) + " / 100")
                    KeyValue(stringResource(R.string.crystal_count), v.crystalCount.toString())
                    KeyValue(stringResource(R.string.median_crystal_size), v.medianCrystalMm?.let { Num.fmt(it, 3) + " mm" } ?: stringResource(R.string.needs_scale))
                    Text(stringResource(R.string.distribution_grid), style = MaterialTheme.typography.labelMedium)
                    for (row in v.grid) Text(row.joinToString("  ") { Num.fmt(it, 0).padStart(3) }, style = MaterialTheme.typography.bodySmall)
                    IssuesView(r.warnings)
                }
                SaveResultsPanel(VisualPipeline.crystalMeasurements(v), onReset = { result = null; slot.clear(); liquid = null; crystal = null }, calibrationId = scale?.second)
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
        StorageTrendCard(Parameter.CRYSTAL_AREA_FRACTION)
    }
}

@Composable
private fun FermentationTab() {
    val repo = LocalRepo.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    val slot = remember { ImageSlot() }
    var scale by remember { mutableStateOf<Double?>(null) }
    var result by remember { mutableStateOf<LabResult<FermentationIndicators>?>(null) }
    var previous by remember { mutableStateOf<FermentationIndicators?>(null) }
    var comparison by remember { mutableStateOf<List<Issue>>(emptyList()) }
    LaunchedEffect(Unit) { scale = store.mmPerPixel()?.first }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Note(stringResource(R.string.fermentation_note))
        ImageSlotView(slot, "ferment", stringResource(R.string.fermentation_photo_hint))
        Button(enabled = slot.bitmap != null, onClick = {
            scope.launch {
                val r = withContext(Dispatchers.Default) { VisualPipeline.fermentation(Images.toArgb(slot.bitmap!!), slot.roi.roi, scale) }
                val prev = previous; val now = (r as? LabResult.Ok)?.value
                comparison = if (prev != null && now != null) ps.ame.honeylab.core.image.FermentationAnalyzer.compare(prev, now) else emptyList()
                result = r
            }
        }) { Text(stringResource(R.string.analyze)) }
        when (val r = result) {
            is LabResult.Ok -> {
                val v = r.value
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.bubble_count), v.bubbleCount.toString())
                    KeyValue(stringResource(R.string.mean_bubble_size), v.meanBubbleDiameterMm?.let { Num.fmt(it, 2) + " mm" } ?: (Num.fmt(v.meanBubbleDiameterPx, 1) + " px"))
                    KeyValue(stringResource(R.string.foam_area), Num.fmt(v.foamAreaPercentTopZone, 1) + " %")
                    KeyValue(stringResource(R.string.layers), (v.layerBoundaries.size + 1).toString())
                    IssuesView(v.alerts + comparison)
                    Button(onClick = { previous = v }) { Text(stringResource(R.string.keep_as_baseline)) }
                    if (previous != null) Note(stringResource(R.string.baseline_set))
                }
                SaveResultsPanel(VisualPipeline.fermentationMeasurements(v), onReset = { result = null; slot.clear() })
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
    }
}
