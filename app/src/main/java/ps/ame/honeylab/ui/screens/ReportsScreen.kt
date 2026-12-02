package ps.ame.honeylab.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.data.Codecs
import ps.ame.honeylab.data.SampleEntity
import ps.ame.honeylab.report.ReportGenerator
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.toast
import java.io.File
import java.util.Locale

@Composable
fun ReportsScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sample by remember { mutableStateOf<SampleEntity?>(null) }
    var pdf by remember { mutableStateOf<File?>(null) }
    var busy by remember { mutableStateOf(false) }
    var pendingText by remember { mutableStateOf<ByteArray?>(null) }

    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val bytes = pendingText ?: pdf?.readBytes()
        if (uri != null && bytes != null) scope.launch(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
        pendingText = null
    }

    fun share(f: File, mime: String) {
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
        ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    LabScaffold(stringResource(R.string.sec_reports), onBack) {
        Note(stringResource(R.string.report_intro))
        SectionCard(stringResource(R.string.sample)) { SamplePicker(sample?.id) { sample = it; pdf = null } }
        val s = sample
        if (s != null) SectionCard(stringResource(R.string.report_title)) {
            Button(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    pdf = withContext(Dispatchers.IO) {
                        runCatching {
                            val e = repo.evaluate(s.id) ?: return@runCatching null
                            ReportGenerator(ctx).generate(e, repo.dao.measurementsOnce(s.id), repo.dao.photosOnce(s.id), repo.dao.calibrations().first(),
                                prefs.examinerName, prefs.apiaryName, prefs.logoPath, File(repo.exportDir(), "report_${s.sampleCode}.pdf"))
                        }.getOrNull()
                    }
                    busy = false
                    if (pdf == null) toast(ctx, ctx.getString(R.string.operation_failed))
                }
            }) { Text(stringResource(R.string.generate_pdf)) }
            if (busy) CircularProgressIndicator()
            pdf?.let { f ->
                Note(f.name)
                ChipsRow {
                    Button(onClick = { share(f, "application/pdf") }) { Text(stringResource(R.string.share)) }
                    OutlinedButton(onClick = { pendingText = null; saveAs.launch(f.name) }) { Text(stringResource(R.string.save_as)) }
                }
            }
            ChipsRow {
                OutlinedButton(onClick = {
                    scope.launch {
                        val ms = repo.dao.measurementsOnce(s.id)
                        val csv = buildString {
                            append("sample_code,parameter,value,unit,uncertainty,provenance,method,calibrated,temperature_c,instrument,approved,timestamp_ms\n")
                            for (m in ms) append(listOf(s.sampleCode, m.parameterKey, String.format(Locale.US, "%.6g", m.value), m.unit, m.uncertainty?.let { String.format(Locale.US, "%.4g", it) } ?: "",
                                m.provenance, m.method, m.calibrated, m.temperatureC ?: "", m.instrument, m.approved, m.timestampMs).joinToString(",") { "\"" + it.toString().replace("\"", "\"\"") + "\"" }).append('\n')
                        }
                        pendingText = ("﻿" + csv).toByteArray(); saveAs.launch("${s.sampleCode}.csv")
                    }
                }) { Text(stringResource(R.string.export_csv)) }
                OutlinedButton(onClick = {
                    scope.launch {
                        val ms = repo.dao.measurementsOnce(s.id)
                        val o = JSONObject().put("format", "ame-honey-lab/sample/1").put("sample", JSONObject().put("code", s.sampleCode).put("hive", s.hiveNumber).put("batch", s.batchNumber)
                            .put("apiary", s.apiaryName).put("type", s.honeyTypeId ?: JSONObject.NULL).put("extractionDateMs", s.extractionDateMs ?: JSONObject.NULL))
                            .put("measurements", JSONArray().apply { ms.forEach { put(Codecs.measurementToJson(it)) } })
                        repo.evaluate(s.id)?.let { e -> o.put("quality", JSONObject().put("internalIndex", e.quality.internalIndex ?: JSONObject.NULL).put("completeness", e.quality.completenessPercent)
                            .put("reliability", e.quality.reliabilityPercent).put("suspicion", e.quality.suspicion.name)) }
                        pendingText = o.toString(2).toByteArray(); saveAs.launch("${s.sampleCode}.json")
                    }
                }) { Text(stringResource(R.string.export_json)) }
            }
        }
    }
}
