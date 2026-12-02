package ps.ame.honeylab.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.camera.rememberSensorHub
import ps.ame.honeylab.core.color.ColorCalibration
import ps.ame.honeylab.core.color.PfundEstimator
import ps.ame.honeylab.core.color.Rgb
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.stats.Statistics
import ps.ame.honeylab.data.CalKind
import ps.ame.honeylab.data.CalibrationStore
import ps.ame.honeylab.ui.components.AnnotatedImage
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.res
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import kotlin.math.sqrt

@Composable
fun CalibrationScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { CalibrationStore(repo.dao) }
    val cals by repo.dao.calibrations().collectAsState(initial = emptyList())
    var mode by remember { mutableStateOf("list") }
    val now = System.currentTimeMillis()

    LabScaffold(stringResource(R.string.sec_calibration), onBack) {
        Note(stringResource(R.string.calibration_intro))
        ChipsRow {
            for (m in listOf("list", "color", "scale", "angle", "light", "pfund", "external", "repeat"))
                FilterChip(mode == m, { mode = m }, { Text(res("calmode_$m", m)) })
        }
        when (mode) {
            "list" -> SectionCard(stringResource(R.string.calibration_records)) {
                if (cals.isEmpty()) Note(stringResource(R.string.none))
                for (c in cals) Column {
                    val valid = c.active && c.validUntilMs > now
                    Text("${res("calkind_" + c.kind.lowercase(), c.kind)} · ${c.name}", fontWeight = FontWeight.SemiBold)
                    Note("${fmtDate(c.createdMs)} → ${fmtDate(c.validUntilMs)}" + (c.residual?.let { " · residual ${Num.fmt(it, 3)}" } ?: ""))
                    Text(stringResource(when { !c.active -> R.string.superseded; valid -> R.string.valid; else -> R.string.expired_recalibrate }),
                        color = when { !c.active -> Color.Gray; valid -> OkGreen; else -> AlertRed })
                }
            }
            "color" -> ColorCalibrationCard(store, prefs.calibrationValidityDays)
            "scale" -> ScaleCalibrationCard(store, prefs.calibrationValidityDays)
            "angle" -> AngleCalibrationCard(store, prefs.calibrationValidityDays)
            "light" -> LightCalibrationCard(store, prefs.calibrationValidityDays)
            "pfund" -> PfundCard(store, prefs.calibrationValidityDays)
            "external" -> ExternalDeviceCard(store)
            "repeat" -> RepeatabilityCard()
        }
    }
}

@Composable
private fun ColorCalibrationCard(store: CalibrationStore, days: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    val taps = remember { mutableStateListOf<Offset>() }
    val refs = remember { mutableStateListOf<String>() }
    var issues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    SectionCard(stringResource(R.string.color_calibration)) {
        Note(stringResource(R.string.color_cal_hint))
        ImageSourceButtons("colorchart") { uri -> scope.launch { bmp = withContext(Dispatchers.IO) { Images.load(ctx, uri) }; taps.clear(); refs.clear() } }
        bmp?.let { b ->
            AnnotatedImage(b, emptyList(), taps.map { it to HoneyGold }) { x, y -> taps.add(Offset(x, y)); refs.add("") }
            taps.forEachIndexed { i, _ -> TextInput(stringResource(R.string.patch_reference_hex, i + 1), refs[i], { refs[i] = it.uppercase().take(7) }) }
            ChipsRow {
                OutlinedButton(enabled = taps.isNotEmpty(), onClick = { taps.removeAt(taps.size - 1); refs.removeAt(refs.size - 1) }) { Text(stringResource(R.string.undo)) }
                Button(enabled = taps.size >= 6, onClick = {
                    val img = Images.toArgb(b)
                    val measured = taps.map { t ->
                        var r = 0.0; var g = 0.0; var bl = 0.0; var n = 0
                        for (dy in -4..4) for (dx in -4..4) {
                            val x = (t.x.toInt() + dx).coerceIn(0, img.width - 1); val y = (t.y.toInt() + dy).coerceIn(0, img.height - 1)
                            val p = img.pixels[y * img.width + x]; r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; bl += p and 0xFF; n++
                        }
                        Rgb(r / n, g / n, bl / n)
                    }
                    val reference = refs.map { h -> runCatching { val v = h.removePrefix("#").toInt(16); Rgb(((v shr 16) and 0xFF).toDouble(), ((v shr 8) and 0xFF).toDouble(), (v and 0xFF).toDouble()) }.getOrNull() }
                    if (reference.any { it == null }) { toast(ctx, ctx.getString(R.string.invalid_hex)); return@Button }
                    when (val c = ColorCalibration.fit(measured, reference.map { it!! })) {
                        is LabResult.Ok -> scope.launch {
                            store.save(CalKind.COLOR, "colour chart (${c.value.patchCount} patches)", CalibrationStore.matrixJson(c.value.matrix(), c.value.residualDeltaE, c.value.patchCount), days, c.value.residualDeltaE)
                            issues = c.warnings; toast(ctx, ctx.getString(R.string.saved) + " · ΔE₀₀ " + Num.fmt(c.value.residualDeltaE, 2))
                        }
                        is LabResult.Refused -> issues = c.reasons
                    }
                }) { Text(stringResource(R.string.fit_and_save)) }
            }
            IssuesView(issues)
        }
    }
}

@Composable
private fun ScaleCalibrationCard(store: CalibrationStore, days: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var a by remember { mutableStateOf<Offset?>(null) }
    var b2 by remember { mutableStateOf<Offset?>(null) }
    var mm by remember { mutableStateOf("") }
    SectionCard(stringResource(R.string.scale_calibration)) {
        Note(stringResource(R.string.scale_cal_hint))
        ImageSourceButtons("ruler") { uri -> scope.launch { bmp = withContext(Dispatchers.IO) { Images.load(ctx, uri) }; a = null; b2 = null } }
        bmp?.let { b ->
            AnnotatedImage(b, emptyList(), listOfNotNull(a?.let { it to Color.Cyan }, b2?.let { it to Color.Cyan })) { x, y -> if (a == null || b2 != null) { a = Offset(x, y); b2 = null } else b2 = Offset(x, y) }
            NumberField(stringResource(R.string.scale_distance_mm), mm, { mm = it }, unit = "mm")
            Button(enabled = a != null && b2 != null && Num.parse(mm) != null, onClick = {
                val d = sqrt(((a!!.x - b2!!.x) * (a!!.x - b2!!.x) + (a!!.y - b2!!.y) * (a!!.y - b2!!.y)).toDouble())
                if (d < 50) { toast(ctx, ctx.getString(R.string.issue_scale_reference_too_short)); return@Button }
                scope.launch {
                    store.save(CalKind.SCALE_MM, "ruler ${mm} mm", JSONObject().put("mmPerPx", Num.parse(mm)!! / d).put("imageWidth", b.width), days)
                    toast(ctx, ctx.getString(R.string.saved) + " · " + Num.fmt(Num.parse(mm)!! / d, 4) + " mm/px")
                }
            }) { Text(stringResource(R.string.save_calibration)) }
            Note(stringResource(R.string.scale_validity_note))
        }
    }
}

@Composable
private fun AngleCalibrationCard(store: CalibrationStore, days: Int) {
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hub = rememberSensorHub(0.0)
    val tilt by hub.tilt.collectAsState()
    SectionCard(stringResource(R.string.angle_calibration)) {
        Note(stringResource(R.string.angle_cal_hint))
        KeyValue(stringResource(R.string.live_tilt), tilt?.let { Num.fmt(it, 2) + "°" } ?: stringResource(R.string.not_available))
        KeyValue(stringResource(R.string.current_offset), Num.fmt(prefs.tiltOffsetDeg.toDouble(), 2) + "°")
        Button(enabled = tilt != null, onClick = {
            scope.launch {
                delay(1500)
                val s = hub.tiltSamples()
                if (s.size < 5 || Statistics.sd(s) > 0.3) { toast(ctx, ctx.getString(R.string.not_stable)); return@launch }
                val mean = s.average()
                prefs.tiltOffsetDeg = mean.toFloat()
                store.save(CalKind.TILT, "level surface", JSONObject().put("offsetDeg", mean).put("sd", Statistics.sd(s)).put("n", s.size), days, Statistics.sd(s))
                toast(ctx, ctx.getString(R.string.saved) + " · " + Num.fmt(mean, 2) + "°")
            }
        }) { Text(stringResource(R.string.record_zero)) }
    }
}

@Composable
private fun LightCalibrationCard(store: CalibrationStore, days: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val hub = rememberSensorHub(0.0)
    val lux by hub.lux.collectAsState()
    var name by remember { mutableStateOf("") }
    SectionCard(stringResource(R.string.light_calibration)) {
        Note(stringResource(R.string.light_cal_hint))
        KeyValue(stringResource(R.string.ambient_light), lux?.let { Num.fmt(it, 0) + " lx" } ?: stringResource(R.string.not_available))
        TextInput(stringResource(R.string.light_source_name), name, { name = it })
        Button(enabled = lux != null, onClick = {
            scope.launch { store.save(CalKind.LIGHT, name.ifBlank { "light box" }, JSONObject().put("lux", lux), days); toast(ctx, ctx.getString(R.string.saved)) }
        }) { Text(stringResource(R.string.save_calibration)) }
    }
}

@Composable
private fun PfundCard(store: CalibrationStore, days: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var lText by remember { mutableStateOf("") }
    var pText by remember { mutableStateOf("") }
    var issues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    SectionCard(stringResource(R.string.pfund_curve)) {
        Note(stringResource(R.string.pfund_cal_hint))
        TextInput(stringResource(R.string.l_values_csv), lText, { lText = it }, singleLine = false)
        TextInput(stringResource(R.string.pfund_values_csv), pText, { pText = it }, singleLine = false)
        Button(onClick = {
            val l = lText.split(Regex("[;\\s،]+")).mapNotNull { Num.parse(it) }
            val p = pText.split(Regex("[;\\s،]+")).mapNotNull { Num.parse(it) }
            if (l.size != p.size) { toast(ctx, ctx.getString(R.string.issue_calibration_size_mismatch)); return@Button }
            when (val c = PfundEstimator.buildCurve(l.toDoubleArray(), p.toDoubleArray())) {
                is LabResult.Ok -> scope.launch {
                    store.save(CalKind.PFUND, "Pfund curve (n=${l.size})", JSONObject().put("feature", JSONArray(l)).put("pfund", JSONArray(p)), days * 6, c.value.se)
                    issues = c.warnings; toast(ctx, ctx.getString(R.string.saved) + " · R² " + Num.fmt(c.value.r2, 3))
                }
                is LabResult.Refused -> issues = c.reasons
            }
        }) { Text(stringResource(R.string.fit_and_save)) }
        IssuesView(issues)
    }
}

@Composable
private fun ExternalDeviceCard(store: CalibrationStore) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var device by remember { mutableStateOf("") }
    var standard by remember { mutableStateOf("") }
    var refV by remember { mutableStateOf("") }
    var readV by remember { mutableStateOf("") }
    var validDays by remember { mutableStateOf("180") }
    SectionCard(stringResource(R.string.external_calibration)) {
        Note(stringResource(R.string.external_cal_hint))
        TextInput(stringResource(R.string.device_name), device, { device = it })
        TextInput(stringResource(R.string.reference_standard), standard, { standard = it })
        NumberField(stringResource(R.string.reference_value), refV, { refV = it })
        NumberField(stringResource(R.string.device_reading), readV, { readV = it })
        NumberField(stringResource(R.string.validity_days), validDays, { validDays = it })
        val r = Num.parse(refV); val d = Num.parse(readV)
        if (r != null && d != null) KeyValue(stringResource(R.string.offset), Num.fmt(d - r, 4))
        Button(enabled = device.isNotBlank() && standard.isNotBlank() && r != null && d != null, onClick = {
            scope.launch {
                store.save(CalKind.EXTERNAL + ":" + device, device, JSONObject().put("standard", standard).put("reference", r).put("reading", d).put("offset", d!! - r!!), Num.parse(validDays)?.toInt() ?: 180, d - r)
                toast(ctx, ctx.getString(R.string.saved))
            }
        }) { Text(stringResource(R.string.save_calibration)) }
    }
}

@Composable
private fun RepeatabilityCard() {
    var text by remember { mutableStateOf("") }
    SectionCard(stringResource(R.string.repeatability)) {
        Note(stringResource(R.string.repeatability_hint))
        TextInput(stringResource(R.string.readings), text, { text = it }, singleLine = false)
        val x = text.split(Regex("[;\\s،]+")).mapNotNull { Num.parse(it) }.toDoubleArray()
        if (x.size >= 2) {
            val s = Statistics.summarize(x)
            KeyValue("n", s.n.toString())
            KeyValue(stringResource(R.string.mean), Num.fmt(s.mean, 4))
            KeyValue(stringResource(R.string.std_dev), Num.fmt(s.sd, 4))
            KeyValue("RSD", Num.fmt(s.rsdPercent, 2) + " %")
            KeyValue(stringResource(R.string.margin_of_error_95), "± " + Num.fmt(s.ci95, 4))
            val out = Statistics.madOutliers(x)
            if (out.any { it }) Note(stringResource(R.string.outliers) + ": " + x.filterIndexed { i, _ -> out[i] }.joinToString { Num.fmt(it, 3) }, AlertRed)
        }
    }
}
