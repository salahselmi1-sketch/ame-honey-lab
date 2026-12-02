package ps.ame.honeylab.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.ai.GaussianNaiveBayes
import ps.ame.honeylab.core.ai.Prediction
import ps.ame.honeylab.core.ai.ValidationReport
import ps.ame.honeylab.core.ml.Evaluator
import ps.ame.honeylab.core.ml.ModelRegistry
import ps.ame.honeylab.core.ml.ModelStatus
import ps.ame.honeylab.core.ml.ModelVersion
import ps.ame.honeylab.core.ml.SampleReview
import ps.ame.honeylab.core.ml.TrainingSample
import ps.ame.honeylab.data.Codecs
import ps.ame.honeylab.data.ModelEntity
import ps.ame.honeylab.data.TrainingSampleEntity
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.res
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.ui.theme.WarnOrange
import ps.ame.honeylab.util.Files
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import ps.ame.honeylab.util.TfliteClassifier
import java.io.File

const val TASK_FEATURES = "honey_type_features"
const val TASK_POLLEN = "pollen_image"
val featureParams = listOf(Parameter.COLOR_L, Parameter.COLOR_A, Parameter.COLOR_B, Parameter.DENSITY, Parameter.MOISTURE, Parameter.ELECTRICAL_CONDUCTIVITY)

private fun ModelEntity.toCore() = ModelVersion(id, task, version, origin, sha256, ModelStatus.valueOf(status), accuracy, testSize, createdMs)
private fun ModelVersion.mergeInto(e: ModelEntity) = e.copy(status = status.name, accuracy = testAccuracy, testSize = testSize)
private fun TrainingSampleEntity.toCore() = TrainingSample(id, Codecs.parseCsv(featuresCsv), label, SampleReview.valueOf(review))

@Composable
fun TrainingScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf(TASK_FEATURES) }
    val samples by repo.dao.trainingSamples(task).collectAsState(initial = emptyList())
    val models by repo.dao.models().collectAsState(initial = emptyList())
    var sampleId by remember { mutableStateOf<Long?>(null) }
    var label by remember { mutableStateOf("") }
    var evidence by remember { mutableStateOf("") }
    var cv by remember { mutableStateOf<LabResult<ValidationReport>?>(null) }
    var labelsCsv by remember { mutableStateOf("") }
    var pendingImage by remember { mutableStateOf<Uri?>(null) }

    val importModel = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val f = withContext(Dispatchers.IO) { Files.copyUriTo(ctx, uri, File(File(ctx.filesDir, "models"), "pollen_${System.currentTimeMillis()}.tflite")) }
            val ok = withContext(Dispatchers.IO) { runCatching { TfliteClassifier(f, labelsCsv.split(','), "probe").close() }.isSuccess }
            if (!ok) { f.delete(); toast(ctx, ctx.getString(R.string.invalid_model)); return@launch }
            val ver = (models.filter { it.task == TASK_POLLEN }.maxOfOrNull { it.version } ?: 0) + 1
            repo.dao.upsertModel(ModelEntity("pollen_v$ver", TASK_POLLEN, ver, "imported:${uri.lastPathSegment}", withContext(Dispatchers.IO) { Files.sha256(f) }, ModelStatus.IMPORTED.name, path = f.absolutePath, labelsCsv = labelsCsv))
            toast(ctx, ctx.getString(R.string.model_imported))
        }
    }
    val exportData = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val a = JSONArray(); repo.dao.allTrainingSamples().forEach { a.put(JSONObject().put("task", it.task).put("features", it.featuresCsv).put("names", it.featureNamesCsv).put("label", it.label).put("review", it.review).put("evidence", it.labEvidence)) }
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(a.toString(2).toByteArray()) }
        }
    }
    val importData = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatching {
                    val a = JSONArray(ctx.contentResolver.openInputStream(uri)!!.bufferedReader().readText())
                    for (i in 0 until a.length()) {
                        val o = a.getJSONObject(i)
                        // Imported examples always start as PENDING: the user must review them.
                        repo.dao.insertTrainingSample(TrainingSampleEntity(task = o.getString("task"), featuresCsv = o.optString("features"), featureNamesCsv = o.optString("names"),
                            label = o.getString("label"), review = SampleReview.PENDING.name, labEvidence = o.optString("evidence")))
                    }
                    a.length()
                }.getOrDefault(-1)
            }
            toast(ctx, if (n >= 0) ctx.getString(R.string.imported_n, n) else ctx.getString(R.string.operation_failed))
        }
    }

    LabScaffold(stringResource(R.string.sec_training), onBack) {
        Note(stringResource(R.string.training_intro))
        ChipsRow {
            FilterChip(task == TASK_FEATURES, { task = TASK_FEATURES; cv = null }, { Text(stringResource(R.string.task_features)) })
            FilterChip(task == TASK_POLLEN, { task = TASK_POLLEN; cv = null }, { Text(stringResource(R.string.task_pollen)) })
        }
        SectionCard(stringResource(R.string.add_training_example)) {
            TextInput(stringResource(R.string.label), label, { label = it })
            TextInput(stringResource(R.string.lab_evidence), evidence, { evidence = it })
            if (task == TASK_FEATURES) {
                SamplePicker(sampleId) { s -> sampleId = s.id; if (label.isBlank()) label = s.honeyTypeId ?: "" }
                Button(enabled = sampleId != null && label.isNotBlank(), onClick = {
                    scope.launch {
                        val ms = repo.dao.measurementsOnce(sampleId!!).filter { it.approved }
                        val f = featureParams.map { p -> ms.filter { it.parameterKey == p.key }.maxByOrNull { it.timestampMs }?.value }
                        if (f.any { it == null }) toast(ctx, ctx.getString(R.string.missing_features, featureParams.filterIndexed { i, _ -> f[i] == null }.joinToString { it.key }))
                        else {
                            repo.dao.insertTrainingSample(TrainingSampleEntity(task = TASK_FEATURES, featuresCsv = Codecs.csv(f.map { it!! }.toDoubleArray()),
                                featureNamesCsv = featureParams.joinToString(",") { it.key }, label = label.trim(), review = SampleReview.PENDING.name, labEvidence = evidence))
                            toast(ctx, ctx.getString(R.string.saved))
                        }
                    }
                }) { Text(stringResource(R.string.add_from_sample)) }
            } else {
                ImageSourceButtons("train") { pendingImage = it }
                Button(enabled = pendingImage != null && label.isNotBlank(), onClick = {
                    scope.launch {
                        val f = withContext(Dispatchers.IO) { Files.copyUriTo(ctx, pendingImage!!, File(repo.mediaDir(), "train_${System.currentTimeMillis()}.jpg")) }
                        repo.dao.insertTrainingSample(TrainingSampleEntity(task = TASK_POLLEN, featuresCsv = "", featureNamesCsv = "", label = label.trim(), review = SampleReview.PENDING.name, mediaPath = f.absolutePath, labEvidence = evidence))
                        pendingImage = null; toast(ctx, ctx.getString(R.string.saved))
                    }
                }) { Text(stringResource(R.string.add_image_example)) }
            }
            Note(stringResource(R.string.examples_pending_note))
        }
        SectionCard(stringResource(R.string.training_examples) + " (${samples.size})") {
            for (t in samples.take(60)) Column {
                Text("${t.label} · ${res("review_" + t.review.lowercase(), t.review)}", fontWeight = FontWeight.SemiBold,
                    color = when (t.review) { "APPROVED" -> OkGreen; "REJECTED" -> AlertRed; else -> WarnOrange })
                if (t.labEvidence.isNotBlank()) Note(t.labEvidence)
                ChipsRow {
                    FilterChip(t.review == "APPROVED", { scope.launch { repo.dao.updateTrainingSample(t.copy(review = SampleReview.APPROVED.name)) } }, { Text(stringResource(R.string.approve)) })
                    FilterChip(t.review == "REJECTED", { scope.launch { repo.dao.updateTrainingSample(t.copy(review = SampleReview.REJECTED.name)) } }, { Text(stringResource(R.string.reject)) })
                    FilterChip(false, { if (label.isNotBlank()) scope.launch { repo.dao.updateTrainingSample(t.copy(label = label.trim(), review = SampleReview.PENDING.name)) } }, { Text(stringResource(R.string.correct_label_to_current)) })
                }
            }
            ChipsRow {
                OutlinedButton(onClick = { exportData.launch("ame-honey-training.json") }) { Text(stringResource(R.string.export)) }
                OutlinedButton(onClick = { importData.launch(arrayOf("application/json")) }) { Text(stringResource(R.string.import_)) }
            }
        }
        if (task == TASK_FEATURES) SectionCard(stringResource(R.string.local_training)) {
            Note(stringResource(R.string.local_training_note))
            Button(onClick = { scope.launch { cv = withContext(Dispatchers.Default) { GaussianNaiveBayes.validate(samples.map { it.toCore() }) } } }) { Text(stringResource(R.string.evaluate_loocv)) }
            when (val r = cv) {
                is LabResult.Ok -> {
                    KeyValue(stringResource(R.string.selective_accuracy), Num.fmt(r.value.selectiveAccuracy * 100, 1) + " % (n=${r.value.n})")
                    KeyValue(stringResource(R.string.coverage), Num.fmt(r.value.coverage * 100, 0) + " %")
                    KeyValue(stringResource(R.string.accuracy), Num.fmt(r.value.rawAccuracy * 100, 1) + " %")
                    KeyValue(stringResource(R.string.brier_score), Num.fmt(r.value.brier, 3))
                    Note(stringResource(R.string.validation_explained))
                    Button(onClick = {
                        scope.launch {
                            val m = GaussianNaiveBayes.train(samples.map { it.toCore() })
                            if (m is LabResult.Ok) {
                                val ver = (models.filter { it.task == TASK_FEATURES }.maxOfOrNull { it.version } ?: 0) + 1
                                val payload = JSONObject(m.value.export().mapValues { (_, v) -> toJson(v) }).put("features", JSONArray(featureParams.map { it.key })).put("kind", "gnb")
                                repo.dao.upsertModel(ModelEntity("features_v$ver", TASK_FEATURES, ver, "local_training", "", ModelStatus.TESTED.name, r.value.selectiveAccuracy, r.value.n, payloadJson = payload.toString()))
                                toast(ctx, ctx.getString(R.string.model_candidate_saved))
                            }
                        }
                    }) { Text(stringResource(R.string.save_as_candidate)) }
                }
                is LabResult.Refused -> IssuesView(r.reasons)
                null -> {}
            }
            PredictCard(models.firstOrNull { it.task == TASK_FEATURES && it.status == "ACTIVE" })
        } else SectionCard(stringResource(R.string.import_model)) {
            Note(stringResource(R.string.import_model_note))
            TextInput(stringResource(R.string.model_labels_csv), labelsCsv, { labelsCsv = it })
            Button(enabled = labelsCsv.contains(','), onClick = { importModel.launch(arrayOf("application/octet-stream", "*/*")) }) { Text(stringResource(R.string.import_tflite)) }
        }
        SectionCard(stringResource(R.string.model_versions)) {
            val list = models.filter { it.task == task }
            if (list.isEmpty()) Note(stringResource(R.string.no_models))
            for (m in list) Column {
                Text("${m.id} · ${res("model_" + m.status.lowercase(), m.status)}", fontWeight = FontWeight.SemiBold, color = if (m.status == "ACTIVE") OkGreen else androidx.compose.ui.graphics.Color.Unspecified)
                Note("${m.origin} · " + (m.accuracy?.let { "acc ${Num.fmt(it * 100, 1)} % (n=${m.testSize})" } ?: stringResource(R.string.not_tested)) + if (m.sha256.isNotBlank()) " · sha256 ${m.sha256.take(12)}…" else "")
                ChipsRow {
                    if (m.task == TASK_POLLEN && m.path != null) OutlinedButton(onClick = {
                        scope.launch {
                            val test = samples.filter { it.review == "APPROVED" && it.mediaPath != null }
                            val res = withContext(Dispatchers.Default) {
                                runCatching {
                                    TfliteClassifier(File(m.path), m.labelsCsv.split(','), m.id).use { clf ->
                                        val truth = ArrayList<String>(); val pred = ArrayList<String>()
                                        for (t in test) { val b = Images.loadFile(t.mediaPath!!, 512) ?: continue; truth += t.label; pred += clf.classify(Images.toArgb(b)).first().first }
                                        if (truth.isEmpty()) null else Evaluator.evaluate(truth, pred)
                                    }
                                }.getOrNull()
                            }
                            if (res == null) toast(ctx, ctx.getString(R.string.need_test_images))
                            else {
                                val reg = ModelRegistry(models.map { it.toCore() }); reg.recordTest(m.id, res.accuracy, res.n, 0.8)
                                reg.all.first { it.id == m.id }.let { v -> repo.dao.upsertModel(v.mergeInto(m)) }
                            }
                        }
                    }) { Text(stringResource(R.string.test_model)) }
                    if (m.status == "TESTED") Button(onClick = {
                        scope.launch {
                            val reg = ModelRegistry(models.map { it.toCore() }); reg.approve(m.id)
                            for (v in reg.all) models.firstOrNull { it.id == v.id }?.let { repo.dao.upsertModel(v.mergeInto(it)) }
                            toast(ctx, ctx.getString(R.string.model_activated))
                        }
                    }) { Text(stringResource(R.string.approve_and_activate)) }
                    if (m.status == "ACTIVE") OutlinedButton(onClick = {
                        scope.launch {
                            val reg = ModelRegistry(models.map { it.toCore() })
                            if (reg.rollback(task)) { for (v in reg.all) models.firstOrNull { it.id == v.id }?.let { repo.dao.upsertModel(v.mergeInto(it)) }; toast(ctx, ctx.getString(R.string.rolled_back)) }
                            else toast(ctx, ctx.getString(R.string.no_previous_version))
                        }
                    }) { Text(stringResource(R.string.rollback)) }
                }
            }
            Note(stringResource(R.string.no_auto_learning))
        }
    }
}

private fun toJson(v: Any): Any = when (v) {
    is List<*> -> JSONArray().apply { v.forEach { put(if (it is List<*>) toJson(it) else it) } }
    else -> v
}

/** Uses the ACTIVE (user-approved) probabilistic model on a sample; shows all class probabilities and abstains when unsure. */
@Composable
private fun PredictCard(model: ModelEntity?) {
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    var sampleId by remember { mutableStateOf<Long?>(null) }
    var pred by remember { mutableStateOf<Prediction?>(null) }
    var missing by remember { mutableStateOf<String?>(null) }
    Column {
        Text(stringResource(R.string.predict_for_sample), fontWeight = FontWeight.SemiBold)
        if (model == null || !model.payloadJson.contains("\"gnb\"")) { Note(stringResource(R.string.no_active_model)); return@Column }
        SamplePicker(sampleId) { sampleId = it.id; pred = null; missing = null }
        Button(enabled = sampleId != null, onClick = {
            scope.launch {
                val o = JSONObject(model.payloadJson)
                fun arr(a: JSONArray) = DoubleArray(a.length()) { a.getDouble(it) }
                val labels = o.getJSONArray("labels").let { a -> (0 until a.length()).map { a.getString(it) } }
                val means = o.getJSONArray("means").let { a -> (0 until a.length()).map { arr(a.getJSONArray(it)) } }
                val vars = o.getJSONArray("vars").let { a -> (0 until a.length()).map { arr(a.getJSONArray(it)) } }
                val m = GaussianNaiveBayes.restore(labels, arr(o.getJSONArray("priors")), means, vars, o.getDouble("minConfidence"), o.getDouble("minTypicality"))
                val ms = repo.dao.measurementsOnce(sampleId!!).filter { it.approved }
                val f = featureParams.map { p -> ms.filter { it.parameterKey == p.key }.maxByOrNull { it.timestampMs }?.value }
                if (f.any { it == null }) { missing = featureParams.filterIndexed { i, _ -> f[i] == null }.joinToString { it.key }; pred = null }
                else { missing = null; pred = m.predict(f.map { it!! }.toDoubleArray()) }
            }
        }) { Text(stringResource(R.string.predict)) }
        missing?.let { Note(stringResource(R.string.missing_features, it), AlertRed) }
        pred?.let { p ->
            if (p.abstained) Note(res("abstain_" + (p.abstainReason ?: "low_confidence"), p.abstainReason ?: ""), WarnOrange)
            else KeyValue(stringResource(R.string.predicted_type), p.label!!, OkGreen)
            for ((l, v) in p.probabilities) KeyValue(l, Num.fmt(v * 100, 1) + " %")
            KeyValue(stringResource(R.string.typicality), Num.fmt(p.typicality, 4))
            Note(stringResource(R.string.prediction_note))
        }
    }
}
