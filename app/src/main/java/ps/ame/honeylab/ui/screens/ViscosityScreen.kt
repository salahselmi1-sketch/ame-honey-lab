package ps.ame.honeylab.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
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
import org.json.JSONObject
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.camera.FrameSet
import ps.ame.honeylab.camera.VideoFrames
import ps.ame.honeylab.camera.rememberSensorHub
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.ai.InputDist
import ps.ame.honeylab.core.ai.McResult
import ps.ame.honeylab.core.ai.MonteCarlo
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.motion.BlobTracker
import ps.ame.honeylab.core.motion.FlowFrontTracker
import ps.ame.honeylab.core.motion.Kinematic
import ps.ame.honeylab.core.motion.Kinematics
import ps.ame.honeylab.core.motion.Polarity
import ps.ame.honeylab.core.motion.TrackPoint
import ps.ame.honeylab.core.stats.Statistics
import ps.ame.honeylab.core.viscosity.BubbleRise
import ps.ame.honeylab.core.viscosity.FallingBall
import ps.ame.honeylab.core.viscosity.InclineFlow
import ps.ame.honeylab.core.viscosity.ViscosityResult
import ps.ame.honeylab.data.CalKind
import ps.ame.honeylab.data.CalibrationStore
import ps.ame.honeylab.ui.components.AnnotatedImage
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.LineChart
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.Overlay
import ps.ame.honeylab.ui.components.RoiPicker
import ps.ame.honeylab.ui.components.SaveResultsPanel
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.util.Num
import kotlin.math.sqrt

@Composable
fun ViscosityScreen(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    LabScaffold(stringResource(R.string.sec_viscosity), onBack) {
        TabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.visc_incline)) })
            Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.visc_bubble)) })
            Tab(tab == 2, { tab = 2 }, text = { Text(stringResource(R.string.visc_ball)) })
        }
        Note(stringResource(R.string.viscosity_intro))
        when (tab) { 0 -> InclineTab(); 1 -> BubbleTab(); else -> BallTab() }
    }
}

/** Video → frames, two-tap scale marks (known distance), optional ROI, then tracking. */
class VideoState {
    var frames by mutableStateOf<FrameSet?>(null)
    var loading by mutableStateOf(false)
    var scaleA by mutableStateOf<Offset?>(null)
    var scaleB by mutableStateOf<Offset?>(null)
    var scaleMm by mutableStateOf("")
    var markingScale by mutableStateOf(true)
    val roi = RoiPicker()
    var track by mutableStateOf<List<TrackPoint>>(emptyList())
    var kin by mutableStateOf<LabResult<Kinematics>?>(null)

    /** mm per pixel in the (downscaled) frame coordinates. */
    fun mmPerPx(previewW: Int, frameW: Int): Double? {
        val a = scaleA ?: return null; val b = scaleB ?: return null
        val mm = Num.parse(scaleMm) ?: return null
        val dPx = sqrt(((a.x - b.x) * (a.x - b.x) + (a.y - b.y) * (a.y - b.y)).toDouble()) * frameW / previewW
        return if (dPx < 10) null else mm / dPx
    }
}

@Composable
private fun VideoInput(state: VideoState) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        state.loading = true
        scope.launch {
            state.frames = withContext(Dispatchers.IO) { runCatching { VideoFrames.extract(ctx, uri) }.getOrNull() }
            state.loading = false; state.track = emptyList(); state.kin = null
            if (state.frames == null) toast(ctx, ctx.getString(R.string.video_read_failed))
        }
    }
    val record = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { }
    SectionCard(stringResource(R.string.video)) {
        Note(stringResource(R.string.video_hint))
        ChipsRow {
            Button(onClick = { pick.launch("video/*") }) { Text(stringResource(R.string.pick_video)) }
            OutlinedButton(onClick = {
                val f = java.io.File(java.io.File(ctx.filesDir, "media"), "visc_${System.currentTimeMillis()}.mp4").apply { parentFile?.mkdirs() }
                record.launch(androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f))
            }) { Text(stringResource(R.string.record_video)) }
        }
        if (state.loading) CircularProgressIndicator()
        state.frames?.let { fs ->
            KeyValue(stringResource(R.string.frames), "${fs.frames.size} · ${Num.fmt(fs.timesS.lastOrNull() ?: 0.0, 2)} s" + (fs.sourceFps?.let { " · ${Num.fmt(it, 0)} fps" } ?: ""))
            fs.preview?.let { bmp: Bitmap ->
                ChipsRow {
                    FilterChip(state.markingScale, { state.markingScale = true }, { Text(stringResource(R.string.mark_scale)) })
                    FilterChip(!state.markingScale, { state.markingScale = false }, { Text(stringResource(R.string.mark_roi)) })
                }
                val pts = listOfNotNull(state.scaleA?.let { it to Color.Cyan }, state.scaleB?.let { it to Color.Cyan }) +
                    state.track.map { Offset((it.xPx * bmp.width / fs.frames[0].width).toFloat(), (it.yPx * bmp.width / fs.frames[0].width).toFloat()) to AlertRed }
                AnnotatedImage(bmp, listOfNotNull(state.roi.roi?.let { Overlay(it, HoneyGold) }), pts) { x, y ->
                    if (state.markingScale) { if (state.scaleA == null || state.scaleB != null) { state.scaleA = Offset(x, y); state.scaleB = null } else state.scaleB = Offset(x, y) }
                    else state.roi.tap(x, y)
                }
                NumberField(stringResource(R.string.scale_distance_mm), state.scaleMm, { state.scaleMm = it })
                val mmpp = state.mmPerPx(bmp.width, fs.frames[0].width)
                KeyValue(stringResource(R.string.image_scale), mmpp?.let { Num.fmt(it, 4) + " mm/px" } ?: stringResource(R.string.none), if (mmpp == null) AlertRed else Color.Unspecified)
            }
        }
    }
}

private fun roiInFrame(state: VideoState): Roi? {
    val fs = state.frames ?: return null
    val bmp = fs.preview ?: return null
    val r = state.roi.roi ?: return null
    val f = fs.frames[0].width.toDouble() / bmp.width
    return Roi((r.x * f).toInt(), (r.y * f).toInt(), (r.w * f).toInt(), (r.h * f).toInt())
}

@Composable
private fun KinematicsView(k: LabResult<Kinematics>?, track: List<TrackPoint>) {
    when (k) {
        is LabResult.Ok -> SectionCard(stringResource(R.string.kinematics)) {
            KeyValue(stringResource(R.string.velocity), "${Num.fmt(k.value.velocityMmS, 3)} ± ${Num.fmt(k.value.velocityCi95, 3)} mm/s")
            KeyValue(stringResource(R.string.acceleration), Num.fmt(k.value.accelerationMmS2, 3) + " mm/s²")
            KeyValue(stringResource(R.string.distance), Num.fmt(k.value.distanceMm, 2) + " mm")
            KeyValue(stringResource(R.string.duration), Num.fmt(k.value.durationS, 2) + " s")
            KeyValue(stringResource(R.string.terminal_ratio), Num.fmt(k.value.terminalRatio, 3))
            KeyValue("R²", Num.fmt(k.value.r2, 4))
            if (track.isNotEmpty()) LineChart(listOf(track.map { it.tS }.toDoubleArray() to track.map { it.yPx }.toDoubleArray()), listOf(HoneyGold))
        }
        is LabResult.Refused -> IssuesView(k.reasons)
        null -> {}
    }
}

@Composable
private fun ViscosityResultView(r: LabResult<ViscosityResult>?, onReset: () -> Unit, calibrationId: Long?) {
    when (r) {
        is LabResult.Ok -> {
            val v = r.value
            SectionCard(stringResource(R.string.results)) {
                v.mPas?.let { KeyValue(stringResource(R.string.dynamic_viscosity), "${Num.fmt(it, 0)} ± ${Num.fmt((v.uncertaintyPas ?: 0.0) * 1000, 0)} mPa·s") }
                v.pas?.let { KeyValue("", "${Num.fmt(it, 3)} Pa·s") }
                v.relativeToReference?.let { KeyValue(stringResource(R.string.relative_viscosity), Num.fmt(it, 3)) }
                v.reynolds?.let { KeyValue("Re", Num.fmt(it, 5)) }
                KeyValue(stringResource(R.string.temperature), Num.fmt(v.temperatureC, 1) + " °C")
                IssuesView(v.issues)
            }
            val ms = buildList {
                v.mPas?.let { add(Measurement(Parameter.VISCOSITY_DYNAMIC, it, "mPa·s", if (v.method.contains("incline")) Provenance.ESTIMATED else Provenance.MEASURED, (v.uncertaintyPas ?: 0.0) * 1000, v.method, true, v.temperatureC)) }
                v.relativeToReference?.let { add(Measurement(Parameter.VISCOSITY_RELATIVE, it, "", Provenance.RELATIVE_INDEX, null, v.method, true, v.temperatureC)) }
                add(Measurement(Parameter.SAMPLE_TEMPERATURE, v.temperatureC, "°C", Provenance.ENTERED, null, "thermometer"))
            }
            SaveResultsPanel(ms, onReset, calibrationId)
        }
        is LabResult.Refused -> IssuesView(r.reasons)
        null -> {}
    }
}

@Composable
private fun InclineTab() {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    val sensors = rememberSensorHub(prefs.tiltOffsetDeg.toDouble())
    val tilt by sensors.tilt.collectAsState()
    val v = remember { VideoState() }
    var angle by remember { mutableStateOf("") }
    var volume by remember { mutableStateOf("") }
    var density by remember { mutableStateOf("1.42") }
    var temp by remember { mutableStateOf("") }
    var refEta by remember { mutableStateOf("") }
    var ref by remember { mutableStateOf<Triple<InclineFlow.Run, Double?, Long>?>(null) }
    var result by remember { mutableStateOf<LabResult<ViscosityResult>?>(null) }
    LaunchedEffect(Unit) { ref = store.inclineReference() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionCard(stringResource(R.string.plate_angle)) {
            KeyValue(stringResource(R.string.live_tilt), tilt?.let { Num.fmt(it, 2) + "°" } ?: stringResource(R.string.not_available))
            val stable = sensors.tiltSamples().let { ps.ame.honeylab.core.motion.Inclination.isStable(it) }
            Note(stringResource(if (stable) R.string.stable else R.string.not_stable), if (stable) Color.Unspecified else AlertRed)
            Button(enabled = tilt != null && stable, onClick = { angle = Num.fmt(sensors.tiltSamples().average(), 2) }) { Text(stringResource(R.string.record_angle)) }
            NumberField(stringResource(R.string.angle_deg), angle, { angle = it })
        }
        VideoInput(v)
        Note(stringResource(R.string.incline_video_hint))
        Button(enabled = v.frames != null, onClick = {
            val fs = v.frames ?: return@Button
            val mmpp = v.mmPerPx(fs.preview?.width ?: 1, fs.frames[0].width) ?: run { toast(ctx, ctx.getString(R.string.issue_scale_calibration_required)); return@Button }
            scope.launch {
                v.kin = withContext(Dispatchers.Default) {
                    val roi = roiInFrame(v)
                    val crop = { g: ps.ame.honeylab.core.image.GrayImage -> if (roi == null) g else cropGray(g, roi) }
                    val frames = fs.frames.map(crop)
                    val pos = FlowFrontTracker.frontPositions(frames.drop(1), frames[0])
                    val idx = pos.indices.filter { !pos[it].isNaN() }
                    if (idx.size < 6) LabResult.Refused(ps.ame.honeylab.core.common.blocking("object_lost"))
                    else Kinematic.fromPositions(DoubleArray(idx.size) { fs.timesS[idx[it] + 1] }, DoubleArray(idx.size) { (pos[idx[it]] - pos[idx[0]]) * mmpp })
                }
            }
        }) { Text(stringResource(R.string.track_flow)) }
        KinematicsView(v.kin, emptyList())
        SectionCard(stringResource(R.string.conditions)) {
            NumberField(stringResource(R.string.honey_volume_ml), volume, { volume = it })
            NumberField(stringResource(R.string.density_gml), density, { density = it })
            NumberField(stringResource(R.string.temperature_c), temp, { temp = it })
            Note(stringResource(R.string.temperature_manual_note))
        }
        val kin = (v.kin as? LabResult.Ok)?.value
        val run = if (kin != null && Num.parse(angle) != null && Num.parse(volume) != null && Num.parse(density) != null && Num.parse(temp) != null)
            InclineFlow.Run(kin.velocityMmS, Num.parse(angle)!!, Num.parse(volume)!!, Num.parse(density)!!, Num.parse(temp)!!) else null
        SectionCard(stringResource(R.string.reference_run)) {
            KeyValue(stringResource(R.string.reference_run), ref?.let { "v=${Num.fmt(it.first.velocityMmS, 3)} mm/s · θ=${Num.fmt(it.first.angleDeg, 1)}° · ${Num.fmt(it.first.volumeMl, 1)} mL" + (it.second?.let { e -> " · η=${Num.fmt(e, 2)} Pa·s" } ?: "") } ?: stringResource(R.string.none))
            NumberField(stringResource(R.string.ref_viscosity_pas_optional), refEta, { refEta = it })
            Button(enabled = run != null, onClick = {
                scope.launch {
                    val o = JSONObject().put("v", run!!.velocityMmS).put("angle", run.angleDeg).put("vol", run.volumeMl).put("rho", run.densityGcm3).put("T", run.temperatureC).put("eta", Num.parse(refEta) ?: JSONObject.NULL)
                    store.save(CalKind.INCLINE_REF, "incline reference", o, prefs.calibrationValidityDays)
                    ref = store.inclineReference(); toast(ctx, ctx.getString(R.string.saved))
                }
            }) { Text(stringResource(R.string.save_as_reference)) }
        }
        Button(enabled = run != null, onClick = { result = InclineFlow.relative(run!!, ref?.first, ref?.second) }) { Text(stringResource(R.string.compute)) }
        ViscosityResultView(result, onReset = { result = null; v.kin = null }, ref?.third)
    }
}

fun cropGray(g: ps.ame.honeylab.core.image.GrayImage, r: Roi): ps.ame.honeylab.core.image.GrayImage {
    val c = r.clampTo(g.width, g.height)
    val out = FloatArray(c.w * c.h)
    for (y in 0 until c.h) for (x in 0 until c.w) out[y * c.w + x] = g[c.x + x, c.y + y]
    return ps.ame.honeylab.core.image.GrayImage(c.w, c.h, out)
}

@Composable
private fun trackObject(v: VideoState, polarity: Polarity): () -> Unit {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    return {
        val fs = v.frames
        val mmpp = fs?.let { v.mmPerPx(it.preview?.width ?: 1, it.frames[0].width) }
        if (fs == null || mmpp == null) toast(ctx, ctx.getString(R.string.issue_scale_calibration_required))
        else scope.launch {
            withContext(Dispatchers.Default) {
                when (val t = BlobTracker.track(fs.frames, fs.timesS, roiInFrame(v), polarity)) {
                    is LabResult.Ok -> {
                        v.track = t.value
                        v.kin = Kinematic.fromPositions(t.value.map { it.tS }.toDoubleArray(), BlobTracker.axisPositionsMm(t.value, mmpp))
                    }
                    is LabResult.Refused -> { v.track = emptyList(); v.kin = t }
                }
            }
        }
    }
}

@Composable
private fun BubbleTab() {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    val v = remember { VideoState() }
    var cal by remember { mutableStateOf<Pair<BubbleRise.Calibration, Long>?>(null) }
    var bubbleD by remember { mutableStateOf("") }
    var tube by remember { mutableStateOf("") }
    var density by remember { mutableStateOf("1.42") }
    var temp by remember { mutableStateOf("") }
    var refEta by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<LabResult<ViscosityResult>?>(null) }
    LaunchedEffect(Unit) { cal = store.bubble() }
    val track = trackObject(v, Polarity.ANY)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KeyValue(stringResource(R.string.bubble_calibration), cal?.let { "K=${"%.4g".format(it.first.k)} · d=${Num.fmt(it.first.bubbleDiameterMm, 2)} mm · D=${Num.fmt(it.first.tubeDiameterMm, 1)} mm" } ?: stringResource(R.string.none), if (cal == null) AlertRed else Color.Unspecified)
        VideoInput(v)
        Button(enabled = v.frames != null, onClick = track) { Text(stringResource(R.string.track_object)) }
        KinematicsView(v.kin, v.track)
        val fs = v.frames
        val mmpp = fs?.let { v.mmPerPx(it.preview?.width ?: 1, it.frames[0].width) }
        if (v.track.isNotEmpty() && mmpp != null) {
            val measuredD = Statistics.median(v.track.map { it.diameterPx }.toDoubleArray()) * mmpp
            KeyValue(stringResource(R.string.tracked_bubble_diameter), Num.fmt(measuredD, 2) + " mm")
            LaunchedEffect(measuredD) { if (bubbleD.isBlank()) bubbleD = Num.fmt(measuredD, 2) }
        }
        SectionCard(stringResource(R.string.conditions)) {
            NumberField(stringResource(R.string.bubble_diameter_mm), bubbleD, { bubbleD = it })
            NumberField(stringResource(R.string.tube_inner_diameter_mm), tube, { tube = it })
            NumberField(stringResource(R.string.density_gml), density, { density = it })
            NumberField(stringResource(R.string.temperature_c), temp, { temp = it })
            NumberField(stringResource(R.string.ref_viscosity_pas), refEta, { refEta = it })
        }
        val kin = (v.kin as? LabResult.Ok)?.value
        val ready = kin != null && listOf(bubbleD, tube, density, temp).all { Num.parse(it) != null }
        ChipsRow {
            Button(enabled = ready && Num.parse(refEta) != null, onClick = {
                when (val c = BubbleRise.calibrate(Num.parse(refEta)!!, Num.parse(density)!!, Num.parse(bubbleD)!!, kotlin.math.abs(kin!!.velocityMmS), Num.parse(tube)!!, Num.parse(temp)!!)) {
                    is LabResult.Ok -> scope.launch {
                        val o = JSONObject().put("k", c.value.k).put("d", c.value.bubbleDiameterMm).put("D", c.value.tubeDiameterMm).put("T", c.value.temperatureC)
                        store.save(CalKind.BUBBLE, "bubble rise reference", o, prefs.calibrationValidityDays); cal = store.bubble(); toast(ctx, ctx.getString(R.string.saved))
                    }
                    is LabResult.Refused -> result = c
                }
            }) { Text(stringResource(R.string.save_as_calibration)) }
            Button(enabled = ready, onClick = {
                result = BubbleRise.compute(cal?.first, Num.parse(density)!!, Num.parse(bubbleD)!!, kotlin.math.abs(kin!!.velocityMmS), Num.parse(tube)!!, Num.parse(temp)!!, Num.parse(refEta))
            }) { Text(stringResource(R.string.compute)) }
        }
        ViscosityResultView(result, onReset = { result = null; v.kin = null; v.track = emptyList() }, cal?.second)
    }
}

@Composable
private fun BallTab() {
    val v = remember { VideoState() }
    var ballD by remember { mutableStateOf("") }
    var ballRho by remember { mutableStateOf("7.80") }
    var fluidRho by remember { mutableStateOf("1.42") }
    var tube by remember { mutableStateOf("") }
    var temp by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<LabResult<ViscosityResult>?>(null) }
    var mc by remember { mutableStateOf<LabResult<McResult>?>(null) }
    val track = trackObject(v, Polarity.DARKER)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionCard(stringResource(R.string.conditions)) {
            NumberField(stringResource(R.string.ball_diameter_mm), ballD, { ballD = it })
            NumberField(stringResource(R.string.ball_density), ballRho, { ballRho = it })
            NumberField(stringResource(R.string.honey_density), fluidRho, { fluidRho = it })
            NumberField(stringResource(R.string.tube_inner_diameter_mm), tube, { tube = it })
            NumberField(stringResource(R.string.temperature_c), temp, { temp = it })
            Note(stringResource(R.string.stokes_conditions))
        }
        VideoInput(v)
        Note(stringResource(R.string.ball_roi_hint))
        Button(enabled = v.frames != null, onClick = track) { Text(stringResource(R.string.track_object)) }
        KinematicsView(v.kin, v.track)
        val kin = (v.kin as? LabResult.Ok)?.value
        Button(enabled = kin != null && listOf(ballD, ballRho, fluidRho, tube, temp).all { Num.parse(it) != null }, onClick = {
            val v = kotlin.math.abs(kin!!.velocityMmS)
            result = FallingBall.compute(FallingBall.Input(Num.parse(ballD)!!, Num.parse(ballRho)!!, Num.parse(fluidRho)!!, Num.parse(tube)!!,
                v, kin.velocityCi95, kin.terminalRatio, Num.parse(temp)!!))
            // AI uncertainty estimation: Monte Carlo propagation of all input uncertainties
            mc = MonteCarlo.fallingBall(InputDist("d", Num.parse(ballD)!!, 0.01), InputDist("rs", Num.parse(ballRho)!!, 0.02),
                InputDist("rf", Num.parse(fluidRho)!!, 0.005), InputDist("D", Num.parse(tube)!!, 0.1),
                InputDist("v", v, (kin.velocityCi95.takeIf { it.isFinite() } ?: v * 0.02) / 1.96))
        }) { Text(stringResource(R.string.compute)) }
        (mc as? LabResult.Ok)?.let { m ->
            if (result is LabResult.Ok) SectionCard(stringResource(R.string.monte_carlo)) {
                KeyValue(stringResource(R.string.mc_interval), "${Num.fmt(m.value.p025 * 1000, 0)} – ${Num.fmt(m.value.p975 * 1000, 0)} mPa·s")
                KeyValue(stringResource(R.string.mc_sd), Num.fmt(m.value.sd * 1000, 0) + " mPa·s")
                Note(stringResource(R.string.mc_note, m.value.draws))
            }
        }
        ViscosityResultView(result, onReset = { result = null; v.kin = null; v.track = emptyList() }, null)
    }
}
