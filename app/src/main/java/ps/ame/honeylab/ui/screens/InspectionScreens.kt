package ps.ame.honeylab.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.camera.GuideFrames
import ps.ame.honeylab.camera.GuidedCamera
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.guidance.GuidanceConfig
import ps.ame.honeylab.core.inference.InferenceContext
import ps.ame.honeylab.core.inference.InferenceEngine
import ps.ame.honeylab.core.inference.InferenceReport
import ps.ame.honeylab.core.moisture.Refractometry
import ps.ame.honeylab.core.density.DensityCalculator
import ps.ame.honeylab.core.quality.QualityReport
import ps.ame.honeylab.core.quality.QualityScorer
import ps.ame.honeylab.core.session.InspectionSession
import ps.ame.honeylab.core.session.SessionState
import ps.ame.honeylab.data.CalibrationStore
import ps.ame.honeylab.data.Codecs
import ps.ame.honeylab.data.PhotoEntity
import ps.ame.honeylab.data.Repository
import ps.ame.honeylab.data.SampleEntity
import ps.ame.honeylab.data.SessionEntity
import ps.ame.honeylab.data.VisualPipeline
import ps.ame.honeylab.ui.components.BarChart
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Dropdown
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.paramLabel
import ps.ame.honeylab.ui.components.provLabel
import ps.ame.honeylab.ui.components.res
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.ui.theme.WarnOrange
import ps.ame.honeylab.util.IssueText
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import java.io.File
import java.util.UUID

// ---------------------------------------------------------------- session persistence helpers

private fun msToJson(ms: List<Measurement>) = JSONArray().apply {
    ms.forEach { put(JSONObject().put("p", it.parameter.key).put("v", it.value).put("u", it.uncertainty ?: JSONObject.NULL).put("unit", it.unit)
        .put("prov", it.provenance.name).put("m", it.method).put("cal", it.calibrated).put("t", it.temperatureC ?: JSONObject.NULL)) }
}.toString()

/** Stage result with an optional photo file: {"file": path, "ms": [...]} */
private fun stageJson(ms: List<Measurement>, file: String?) = JSONObject().put("file", file ?: JSONObject.NULL).put("ms", JSONArray(msToJson(ms))).toString()

private fun stageFile(s: String): String? = runCatching { JSONObject(s).let { if (it.isNull("file")) null else it.getString("file") } }.getOrNull()

private fun msFromJson(s: String): List<Measurement> = runCatching {
    val a = if (s.trimStart().startsWith("{")) JSONObject(s).getJSONArray("ms") else JSONArray(s)
    (0 until a.length()).mapNotNull { i ->
        val o = a.getJSONObject(i)
        Parameter.fromKey(o.getString("p"))?.let {
            Measurement(it, o.getDouble("v"), o.getString("unit"), Provenance.valueOf(o.getString("prov")), if (o.isNull("u")) null else o.getDouble("u"),
                o.getString("m"), o.getBoolean("cal"), if (o.isNull("t")) null else o.getDouble("t"))
        }
    }
}.getOrDefault(emptyList())

class SessionHolder(private val repo: Repository, initial: InspectionSession, private val lab: String) {
    var session by mutableStateOf(initial)
        private set
    var version by mutableIntStateOf(0)
        private set

    /** Applies an action and persists the snapshot immediately (resume from the last saved stage). */
    suspend fun act(block: InspectionSession.() -> Unit) {
        runCatching { session.block() }
        version++
        val s = session.snapshot
        repo.dao.saveSession(SessionEntity(s.id, s.sampleId, lab, Codecs.snapshotToJson(s), s.state.name))
    }
}

@Composable
fun SessionControls(holder: SessionHolder, currentIssues: List<Issue>, onApprove: suspend () -> Unit, onManualEdit: (() -> Unit)?) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val v = holder.version
    val snap = holder.session.snapshot
    SectionCard(stringResource(R.string.inspection_control)) {
        KeyValue(stringResource(R.string.state), res("state_" + snap.state.name.lowercase(), snap.state.name),
            when (snap.state) { SessionState.ERROR -> AlertRed; SessionState.APPROVED -> OkGreen; SessionState.PAUSED -> WarnOrange; else -> MaterialTheme.colorScheme.onSurface })
        holder.session.currentStage?.let { KeyValue(stringResource(R.string.stage), res("stage_$it", it) + " (${snap.currentIndex + 1}/${snap.stages.size})") }
        snap.pendingError?.let { Text(stringResource(R.string.error_detected) + ": " + IssueText.of(ctx, it), color = AlertRed) }
        ChipsRow {
            Button(enabled = snap.state == SessionState.IDLE, onClick = { scope.launch { holder.act { start() } } }) { Text(stringResource(R.string.start_inspection)) }
            OutlinedButton(enabled = snap.state == SessionState.RUNNING, onClick = { scope.launch { holder.act { pause() } } }) { Text(stringResource(R.string.pause)) }
            Button(enabled = snap.state == SessionState.PAUSED || snap.state == SessionState.ERROR, onClick = {
                scope.launch {
                    holder.act { resume { currentIssues } }
                    if (holder.session.snapshot.state == SessionState.ERROR) toast(ctx, ctx.getString(R.string.fix_error_first))
                }
            }) { Text(stringResource(R.string.resume)) }
            OutlinedButton(enabled = snap.state in listOf(SessionState.RUNNING, SessionState.PAUSED, SessionState.ERROR, SessionState.AWAITING_APPROVAL), onClick = { scope.launch { holder.act { redo() } } }) { Text(stringResource(R.string.remeasure)) }
            Button(enabled = snap.state == SessionState.AWAITING_APPROVAL, onClick = { scope.launch { onApprove(); holder.act { approve() } } }) { Text(stringResource(R.string.approve_result)) }
            OutlinedButton(enabled = snap.state != SessionState.APPROVED && snap.state != SessionState.CANCELLED, onClick = { scope.launch { holder.act { cancel("user") } } }) { Text(stringResource(R.string.cancel_result)) }
            if (onManualEdit != null) OutlinedButton(enabled = snap.state in listOf(SessionState.RUNNING, SessionState.PAUSED, SessionState.AWAITING_APPROVAL), onClick = onManualEdit) { Text(stringResource(R.string.manual_edit)) }
        }
        if (snap.log.isNotEmpty()) {
            Text(stringResource(R.string.inspection_log), fontWeight = FontWeight.SemiBold)
            for (l in snap.log.takeLast(8).reversed()) Note("${fmtDate(l.timeMs)} · ${res("stage_" + l.stage, l.stage)} · ${l.event}" + if (l.detail.isNotBlank()) " · ${l.detail}" else "")
        }
    }
}

/** Forwards the first blocking camera issue into the session state machine while RUNNING. */
@Composable
private fun rememberIssueSink(holder: SessionHolder): (List<Issue>) -> Unit {
    val scope = rememberCoroutineScope()
    return { issues ->
        val b = issues.firstOrNull { it.severity == Issue.Severity.BLOCKING }
        if (b != null && holder.session.snapshot.state == SessionState.RUNNING) scope.launch { holder.act { reportIssue(b) } }
    }
}

// ---------------------------------------------------------------- Smart camera

@Composable
fun SmartCameraScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val holder = remember { SessionHolder(repo, InspectionSession.new(UUID.randomUUID().toString(), null, listOf("position", "capture", "review")), "camera") }
    var issues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    var photo by remember { mutableStateOf<File?>(null) }
    var sample by remember { mutableStateOf<SampleEntity?>(null) }
    var color by remember { mutableStateOf<List<Measurement>>(emptyList()) }
    var requireRef by remember { mutableStateOf(true) }
    val sink = rememberIssueSink(holder)
    @Suppress("UNUSED_VARIABLE") val v = holder.version
    val state = holder.session.snapshot.state
    LabScaffold(stringResource(R.string.sec_camera), onBack) {
        Note(stringResource(R.string.smart_camera_intro))
        ChipsRow { FilterChip(requireRef, { requireRef = !requireRef }, { Text(stringResource(R.string.require_reference_card)) }) }
        GuidedCamera(GuidanceConfig(requireReference = requireRef), repo.mediaDir(), onIssues = { issues = it; sink(it) }, captureAllowed = state == SessionState.RUNNING, onCaptured = { f ->
            photo = f
            scope.launch {
                if (holder.session.currentStage == "position") holder.act { completeStage("ok") }
                holder.act { completeStage(f.absolutePath) }
                val cal = CalibrationStore(repo.dao).color()?.first
                color = withContext(Dispatchers.Default) {
                    Images.loadFile(f.absolutePath)?.let { b ->
                        val img = Images.toArgb(b)
                        (VisualPipeline.color(img, GuideFrames.roi(GuideFrames.sample, img.width, img.height), cal) as? LabResult.Ok)?.value?.let { VisualPipeline.colorMeasurements(it) }
                    }.orEmpty()
                }
                holder.act { completeStage("analysed") }
            }
        })
        SessionControls(holder, issues, onApprove = {
            val s = sample ?: return@SessionControls
            val f = photo ?: return@SessionControls
            repo.dao.insertPhoto(PhotoEntity(sampleId = s.id, path = f.absolutePath, kind = "smart_camera"))
            for (m in color) repo.addMeasurement(s.id, m, holder.session.snapshot.id, "phone_camera", approved = true)
            toast(ctx, ctx.getString(R.string.result_approved))
        }, onManualEdit = null)
        photo?.let { f ->
            SectionCard(stringResource(R.string.captured_photo)) {
                remember(f) { Images.loadFile(f.absolutePath, 900) }?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth()) }
                for (m in color) KeyValue("${paramLabel(m.parameter)} (${provLabel(m.provenance)})", Num.fmt(m.value, 2))
                SamplePicker(sample?.id) { sample = it }
                if (sample == null) Note(stringResource(R.string.select_sample_to_approve), AlertRed)
            }
        }
    }
}

// ---------------------------------------------------------------- Smart full inspection

private val inspectionStages = listOf("sample", "photo_front", "photo_backlit", "moisture", "density", "review")

@Composable
fun InspectionScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val open by repo.dao.openSessions().collectAsState(initial = emptyList())
    var holder by remember { mutableStateOf<SessionHolder?>(null) }
    val h = holder
    if (h == null) {
        LabScaffold(stringResource(R.string.sec_inspection), onBack) {
            Note(stringResource(R.string.inspection_intro))
            Button(onClick = { holder = SessionHolder(repo, InspectionSession.new(UUID.randomUUID().toString(), null, inspectionStages), "inspection") }) { Text(stringResource(R.string.new_inspection)) }
            val resumable = open.filter { it.labKey == "inspection" }
            if (resumable.isNotEmpty()) SectionCard(stringResource(R.string.resume_saved_inspection)) {
                for (s in resumable) OutlinedButton(onClick = {
                    holder = SessionHolder(repo, InspectionSession(Codecs.snapshotFromJson(s.snapshotJson)), "inspection")
                }) { Text("${fmtDate(s.updatedMs)} · ${res("state_" + s.state.lowercase(), s.state)}") }
            }
        }
    } else InspectionRun(h, onBack)
}

@Composable
private fun InspectionRun(holder: SessionHolder, onBack: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { CalibrationStore(repo.dao) }
    var issues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    val sink = rememberIssueSink(holder)
    @Suppress("UNUSED_VARIABLE") val ver = holder.version
    val snap = holder.session.snapshot
    val stage = holder.session.currentStage
    var sample by remember { mutableStateOf<SampleEntity?>(null) }
    LaunchedEffect(snap.sampleId, snap.stageResults["sample"]) {
        val id = snap.stageResults["sample"]?.toLongOrNull()
        if (id != null && sample == null) sample = repo.dao.sample(id)
    }
    var manualEdit by remember { mutableStateOf(false) }
    val running = snap.state == SessionState.RUNNING
    // Collected measurements from all completed stages
    val collected = snap.stageResults.filterKeys { it != "sample" && it != "review" }.values.flatMap { msFromJson(it) }
        .map { m -> snap.manualEdits[m.parameter.key]?.toDoubleOrNull()?.let { m.copy(value = it, method = m.method + "+manual_edit") } ?: m }

    LabScaffold(stringResource(R.string.sec_inspection), onBack) {
        SessionControls(holder, issues, onApprove = {
            val s = sample ?: return@SessionControls
            for (m in collected) repo.addMeasurement(s.id, m, snap.id, "inspection", if (snap.manualEdits.containsKey(m.parameter.key)) "manual edit" else "", approved = true)
            listOf("photo_front", "photo_backlit").forEach { st -> snap.stageResults[st]?.let(::stageFile)?.let { repo.dao.insertPhoto(PhotoEntity(sampleId = s.id, path = it, kind = st)) } }
            toast(ctx, ctx.getString(R.string.result_approved))
        }, onManualEdit = { manualEdit = true })

        if (snap.state == SessionState.IDLE) Note(stringResource(R.string.press_start))
        when (stage) {
            "sample" -> SectionCard(stringResource(R.string.stage_sample)) {
                SamplePicker(sample?.id) { sample = it }
                Button(enabled = running && sample != null, onClick = { scope.launch { holder.act { completeStage(sample!!.id.toString()) } } }) { Text(stringResource(R.string.next)) }
            }
            "photo_front" -> SectionCard(stringResource(R.string.stage_photo_front)) {
                Note(stringResource(R.string.front_photo_hint))
                GuidedCamera(GuidanceConfig(), repo.mediaDir(), onIssues = { issues = it; sink(it) }, captureAllowed = running, onCaptured = { f ->
                    scope.launch {
                        val res = withContext(Dispatchers.Default) {
                            val b = Images.loadFile(f.absolutePath) ?: return@withContext emptyList<Measurement>()
                            val img = Images.toArgb(b)
                            // AI: prefer the automatically detected honey region when it is confident and inside the guide frame
                            val frame = GuideFrames.roi(GuideFrames.sample, img.width, img.height)
                            val auto = ps.ame.honeylab.core.ai.SmartVision.detect(img).honey?.takeIf { it.confidence > 0.5 }?.roi
                            val roi = auto?.takeIf { it.x >= frame.x - 20 && it.y >= frame.y - 20 && it.x + it.w <= frame.x + frame.w + 20 && it.y + it.h <= frame.y + frame.h + 20 } ?: frame
                            val cal = store.color()?.first
                            val mm = store.mmPerPixel()?.first
                            buildList {
                                (VisualPipeline.color(img, roi, cal) as? LabResult.Ok)?.let { addAll(VisualPipeline.colorMeasurements(it.value)) }
                                (VisualPipeline.impurities(img, roi, mm) as? LabResult.Ok)?.let { addAll(VisualPipeline.impurityMeasurements(it.value)) }
                                (VisualPipeline.fermentation(img, roi, mm) as? LabResult.Ok)?.let { addAll(VisualPipeline.fermentationMeasurements(it.value)) }
                            }
                        }
                        holder.act { completeStage(stageJson(res, f.absolutePath)) }
                    }
                })
            }
            "photo_backlit" -> SectionCard(stringResource(R.string.stage_photo_backlit)) {
                Note(stringResource(R.string.backlit_stage_hint))
                ImageSourceButtons("inspect_backlit") { uri ->
                    if (!running) return@ImageSourceButtons
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { Images.load(ctx, uri)?.let { Images.save(it, repo.mediaDir(), "backlit") } }
                        val res = withContext(Dispatchers.Default) {
                            val b = saved?.let { Images.loadFile(it.absolutePath) } ?: return@withContext emptyList<Measurement>()
                            (VisualPipeline.crystallization(Images.toArgb(b), null, store.mmPerPixel()?.first) as? LabResult.Ok)?.let { VisualPipeline.crystalMeasurements(it.value) }.orEmpty()
                        }
                        holder.act { completeStage(stageJson(res, saved?.absolutePath)) }
                    }
                }
                OutlinedButton(enabled = running, onClick = { scope.launch { holder.act { completeStage(stageJson(emptyList(), null)) } } }) { Text(stringResource(R.string.skip_stage)) }
            }
            "moisture" -> MoistureStage(running) { ms -> scope.launch { holder.act { completeStage(stageJson(ms, null)) } } }
            "density" -> DensityStage(running) { ms -> scope.launch { holder.act { completeStage(stageJson(ms, null)) } } }
            "review" -> ReviewStage(sample, collected, running) { scope.launch { holder.act { completeStage("reviewed") } } }
            null -> if (snap.state == SessionState.AWAITING_APPROVAL || snap.state == SessionState.APPROVED) ReviewStage(sample, collected, false) {}
        }
        if (collected.isNotEmpty()) SectionCard(stringResource(R.string.collected_results)) {
            for (m in collected) KeyValue("${paramLabel(m.parameter)} (${provLabel(m.provenance)})", "${Num.fmt(m.value, 3)} ${m.unit}")
        }
    }
    if (manualEdit && collected.isNotEmpty()) {
        var param by remember { mutableStateOf(collected.first().parameter) }
        var value by remember { mutableStateOf(Num.fmt(collected.first().value, 4)) }
        var reason by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { manualEdit = false }, title = { Text(stringResource(R.string.manual_edit)) }, text = {
            Column {
                Dropdown(stringResource(R.string.parameter), collected.map { it.parameter }.distinct(), param, { paramLabel(it) }, { p -> param = p; value = Num.fmt(collected.first { it.parameter == p }.value, 4) })
                NumberField(stringResource(R.string.value), value, { value = it })
                TextInput(stringResource(R.string.reason_required), reason, { reason = it })
            }
        }, confirmButton = {
            TextButton(enabled = Num.parse(value) != null && reason.isNotBlank(), onClick = {
                scope.launch { holder.act { manualEdit(param.key, Num.parse(value)!!.toString(), reason) } }; manualEdit = false
            }) { Text(stringResource(R.string.ok)) }
        }, dismissButton = { TextButton(onClick = { manualEdit = false }) { Text(stringResource(R.string.cancel)) } })
    }
}

@Composable
private fun MoistureStage(running: Boolean, onDone: (List<Measurement>) -> Unit) {
    var v by remember { mutableStateOf("") }
    var t by remember { mutableStateOf("20") }
    SectionCard(stringResource(R.string.stage_moisture)) {
        NumberField(stringResource(R.string.moisture_percent), v, { v = it }, unit = "%")
        NumberField(stringResource(R.string.temperature_c), t, { t = it }, unit = "°C")
        val r = Num.parse(v)?.let { Refractometry.fromDirectReading(it, 0.2, true, Num.parse(t) ?: 20.0) }
        (r as? LabResult.Refused)?.let { IssuesView(it.reasons) }
        ChipsRow {
            Button(enabled = running && r is LabResult.Ok, onClick = {
                val x = (r as LabResult.Ok).value
                onDone(listOf(Measurement(Parameter.MOISTURE, x.moisturePercent, "%", Provenance.ENTERED, x.uncertainty, x.method, true, Num.parse(t))))
            }) { Text(stringResource(R.string.next)) }
            OutlinedButton(enabled = running, onClick = { onDone(emptyList()) }) { Text(stringResource(R.string.skip_stage)) }
        }
    }
}

@Composable
private fun DensityStage(running: Boolean, onDone: (List<Measurement>) -> Unit) {
    var e by remember { mutableStateOf("") }
    var f by remember { mutableStateOf("") }
    var vol by remember { mutableStateOf("") }
    var t by remember { mutableStateOf("20") }
    SectionCard(stringResource(R.string.stage_density)) {
        NumberField(stringResource(R.string.mass_empty_g), e, { e = it }, unit = "g")
        NumberField(stringResource(R.string.mass_full_g), f, { f = it }, unit = "g")
        NumberField(stringResource(R.string.volume_ml), vol, { vol = it }, unit = "mL")
        NumberField(stringResource(R.string.temperature_c), t, { t = it }, unit = "°C")
        val r = listOf(e, f, vol, t).map { Num.parse(it) }.let { p -> if (p.any { it == null }) null else DensityCalculator.compute(p[0]!!, p[1]!!, p[2]!!, p[3]!!, 0.01, 0.05) }
        (r as? LabResult.Refused)?.let { IssuesView(it.reasons) }
        (r as? LabResult.Ok)?.let { KeyValue(stringResource(R.string.density), "${Num.fmt(it.value.densityGml, 4)} ± ${Num.fmt(it.value.uncertaintyGml, 4)} g/mL") }
        ChipsRow {
            Button(enabled = running && r is LabResult.Ok, onClick = {
                val d = (r as LabResult.Ok).value
                onDone(listOf(Measurement(Parameter.DENSITY, d.densityGml, "g/mL", Provenance.MEASURED, d.uncertaintyGml, "gravimetric_volumetric", false, d.temperatureC)))
            }) { Text(stringResource(R.string.next)) }
            OutlinedButton(enabled = running, onClick = { onDone(emptyList()) }) { Text(stringResource(R.string.skip_stage)) }
        }
    }
}

@Composable
private fun ReviewStage(sample: SampleEntity?, ms: List<Measurement>, running: Boolean, onDone: () -> Unit) {
    val repo = LocalRepo.current
    var report by remember { mutableStateOf<Pair<InferenceReport, QualityReport>?>(null) }
    LaunchedEffect(ms, sample) {
        val scopes = sample?.let { repo.scopesOf(it) } ?: emptySet()
        val rep = InferenceEngine().run(InferenceContext(ms, scopes, repo.limits(), repo.rules()))
        report = rep to QualityScorer.score(ms, rep)
    }
    SectionCard(stringResource(R.string.stage_review)) {
        report?.let { (inf, q) ->
            BarChart(q.axes.map { res("axis_" + it.axis.name.lowercase(), it.axis.name) }, q.axes.map { it.score?.toDouble() })
            KeyValue(stringResource(R.string.internal_index), q.internalIndex?.let { "$it / 100" } ?: stringResource(R.string.not_computed))
            KeyValue(stringResource(R.string.completeness), "${q.completenessPercent} %")
            KeyValue(stringResource(R.string.reliability), "${q.reliabilityPercent} %")
            KeyValue(stringResource(R.string.classification), res("susp_" + q.suspicion.name.lowercase(), q.suspicion.name))
            Note(stringResource(R.string.internal_index_note))
            FindingsView(inf)
            inf.nextTest?.let { KeyValue(stringResource(R.string.next_test), res("test_" + it.name.lowercase(), it.name)) }
        }
        if (running) Button(onClick = onDone) { Text(stringResource(R.string.finish_review)) }
    }
}
