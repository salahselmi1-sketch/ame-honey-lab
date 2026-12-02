package ps.ame.honeylab.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.ai.Fusion
import ps.ame.honeylab.core.color.ColorScience
import ps.ame.honeylab.core.color.Lab
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.data.HoneyTypeEntity
import ps.ame.honeylab.data.MeasurementEntity
import ps.ame.honeylab.data.PhotoEntity
import ps.ame.honeylab.data.SampleEntity
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.ConfirmDialog
import ps.ame.honeylab.ui.components.Dropdown
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.ManualEditDialog
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.paramLabel
import ps.ame.honeylab.ui.components.provLabel
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.ui.theme.WarnOrange
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Files
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import ps.ame.honeylab.util.Qr
import java.io.File
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun fmtDate(ms: Long?): String = ms?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) } ?: "—"
fun parseDate(s: String): Long? = runCatching { SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(s.trim())?.time }.getOrNull()
fun isoDate(ms: Long?): String = ms?.let { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it)) } ?: ""

@Composable
fun SamplesScreen(onBack: () -> Unit, onOpen: (Long) -> Unit, onNew: () -> Unit) {
    val repo = LocalRepo.current
    val samples by repo.dao.samples().collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    LabScaffold(stringResource(R.string.sec_samples), onBack, actions = {
        IconButton(onClick = onNew) { Icon(Icons.Filled.Add, stringResource(R.string.new_sample)) }
    }) {
        TextInput(stringResource(R.string.search), query, { query = it })
        Button(onClick = onNew) { Text(stringResource(R.string.new_sample)) }
        val list = samples.filter { query.isBlank() || listOf(it.sampleCode, it.batchNumber, it.hiveNumber, it.apiaryName, it.expectedFloralSource).any { f -> f.contains(query, true) } }
        if (list.isEmpty()) Note(stringResource(R.string.no_samples_hint))
        for (s in list) SectionCard {
            Column(Modifier.fillMaxWidth().clickable { onOpen(s.id) }) {
                Text(s.sampleCode, fontWeight = FontWeight.Bold)
                Text("${stringResource(R.string.hive)}: ${s.hiveNumber} · ${stringResource(R.string.batch)}: ${s.batchNumber}", style = MaterialTheme.typography.bodySmall)
                Text("${stringResource(R.string.extraction_date)}: ${fmtDate(s.extractionDateMs)} · ${s.expectedFloralSource}", style = MaterialTheme.typography.bodySmall)
                s.recheckDateMs?.let { if (it < System.currentTimeMillis()) Text(stringResource(R.string.recheck_due), color = WarnOrange) }
            }
        }
    }
}

@Composable
fun SampleEditScreen(id: Long, onBack: () -> Unit) {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val types by repo.dao.honeyTypes().collectAsState(initial = emptyList())
    var s by remember { mutableStateOf(SampleEntity(apiaryName = prefs.apiaryName)) }
    var extraction by remember { mutableStateOf("") }
    var recheck by remember { mutableStateOf("") }
    var weight by remember { mutableStateOf("") }
    var temp by remember { mutableStateOf("") }
    var reason by remember { mutableStateOf("") }
    LaunchedEffect(id) {
        if (id != 0L) repo.dao.sample(id)?.let {
            s = it; extraction = isoDate(it.extractionDateMs); recheck = isoDate(it.recheckDateMs)
            weight = it.productionWeightKg?.toString() ?: ""; temp = it.temperatureC?.toString() ?: ""
        } else s = s.copy(sampleCode = repo.newSampleCode())
    }
    val lang = AppLanguage.current()
    LabScaffold(stringResource(if (id == 0L) R.string.new_sample else R.string.edit_sample), onBack) {
        SectionCard(stringResource(R.string.identity)) {
            TextInput(stringResource(R.string.apiary_name), s.apiaryName, { s = s.copy(apiaryName = it) })
            TextInput(stringResource(R.string.hive_number), s.hiveNumber, { s = s.copy(hiveNumber = it) })
            TextInput(stringResource(R.string.batch_number), s.batchNumber, { s = s.copy(batchNumber = it) })
            TextInput(stringResource(R.string.sample_number), s.sampleCode, { s = s.copy(sampleCode = it) })
        }
        SectionCard(stringResource(R.string.production)) {
            TextInput(stringResource(R.string.extraction_date) + " (yyyy-MM-dd)", extraction, { extraction = it })
            TextInput(stringResource(R.string.production_location), s.productionLocation, { s = s.copy(productionLocation = it) })
            TextInput(stringResource(R.string.season), s.season, { s = s.copy(season = it) })
            TextInput(stringResource(R.string.expected_floral_source), s.expectedFloralSource, { s = s.copy(expectedFloralSource = it) })
            Dropdown(stringResource(R.string.honey_type), types, types.firstOrNull { it.id == s.honeyTypeId }, { t: HoneyTypeEntity -> if (lang == AppLanguage.AR) t.nameAr else t.nameEn }, { s = s.copy(honeyTypeId = it.id) })
            NumberField(stringResource(R.string.production_weight_kg), weight, { weight = it }, unit = "kg")
            NumberField(stringResource(R.string.temperature_c), temp, { temp = it }, unit = "°C")
            TextInput(stringResource(R.string.feeding_status), s.feedingStatus, { s = s.copy(feedingStatus = it) })
            TextInput(stringResource(R.string.storage_conditions), s.storageConditions, { s = s.copy(storageConditions = it) })
            TextInput(stringResource(R.string.recheck_date) + " (yyyy-MM-dd)", recheck, { recheck = it })
            TextInput(stringResource(R.string.notes), s.notes, { s = s.copy(notes = it) }, singleLine = false)
        }
        if (id != 0L) TextInput(stringResource(R.string.change_reason), reason, { reason = it })
        Button(onClick = {
            val ext = if (extraction.isBlank()) null else parseDate(extraction)
            val rc = if (recheck.isBlank()) null else parseDate(recheck)
            if ((extraction.isNotBlank() && ext == null) || (recheck.isNotBlank() && rc == null)) { toast(ctx, ctx.getString(R.string.invalid_date)); return@Button }
            scope.launch {
                runCatching {
                    repo.saveSample(s.copy(extractionDateMs = ext, recheckDateMs = rc, productionWeightKg = Num.parse(weight), temperatureC = Num.parse(temp)), reason)
                }.onSuccess { toast(ctx, ctx.getString(R.string.saved)); onBack() }
                    .onFailure { toast(ctx, ctx.getString(R.string.sample_code_exists)) }
            }
        }) { Text(stringResource(R.string.save)) }
    }
}

@Composable
fun SampleDetailScreen(id: Long, onBack: () -> Unit, onEdit: () -> Unit, onReport: () -> Unit) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val sample by repo.dao.sampleFlow(id).collectAsState(initial = null)
    val ms by repo.dao.measurements(id).collectAsState(initial = emptyList())
    val photos by repo.dao.photos(id).collectAsState(initial = emptyList())
    val changes by repo.dao.changes("sample", id.toString()).collectAsState(initial = emptyList())
    var edit by remember { mutableStateOf<MeasurementEntity?>(null) }
    var delete by remember { mutableStateOf(false) }
    val s = sample ?: run { LabScaffold(stringResource(R.string.sample), onBack) { Note("…") }; return }
    LabScaffold(s.sampleCode, onBack) {
        SectionCard(stringResource(R.string.identity)) {
            KeyValue(stringResource(R.string.apiary_name), s.apiaryName)
            KeyValue(stringResource(R.string.hive_number), s.hiveNumber)
            KeyValue(stringResource(R.string.batch_number), s.batchNumber)
            KeyValue(stringResource(R.string.extraction_date), fmtDate(s.extractionDateMs))
            KeyValue(stringResource(R.string.production_location), s.productionLocation)
            KeyValue(stringResource(R.string.expected_floral_source), s.expectedFloralSource)
            KeyValue(stringResource(R.string.production_weight_kg), Num.fmt(s.productionWeightKg, 1))
            KeyValue(stringResource(R.string.feeding_status), s.feedingStatus)
            KeyValue(stringResource(R.string.storage_conditions), s.storageConditions)
            KeyValue(stringResource(R.string.recheck_date), fmtDate(s.recheckDateMs))
            ChipsRow {
                Button(onClick = onEdit) { Text(stringResource(R.string.edit_sample)) }
                OutlinedButton(onClick = onReport) { Text(stringResource(R.string.sec_reports)) }
                OutlinedButton(onClick = { delete = true }) { Text(stringResource(R.string.delete)) }
            }
        }
        SectionCard(stringResource(R.string.qr_code)) {
            val qr = remember(s) { Qr.bitmap(Qr.payload(s), 400) }
            Image(qr.asImageBitmap(), null, Modifier.size(180.dp))
            Note(Qr.payload(s))
        }
        SectionCard(stringResource(R.string.photos)) {
            ImageSourceButtons("sample_${s.id}") { uri ->
                scope.launch {
                    val f = withContext(Dispatchers.IO) { Files.copyUriTo(ctx, uri, File(repo.mediaDir(), "sample_${s.id}_${System.currentTimeMillis()}.jpg")) }
                    repo.dao.insertPhoto(PhotoEntity(sampleId = s.id, path = f.absolutePath, kind = "general"))
                }
            }
            for (p in photos.take(6)) {
                val b = remember(p.path) { Images.loadFile(p.path, 600) }
                b?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxWidth()) }
                Note(fmtDate(p.takenMs) + " · " + p.kind)
            }
        }
        SectionCard(stringResource(R.string.measurements)) {
            if (ms.isEmpty()) Note(stringResource(R.string.no_measurements))
            for (m in ms) {
                val p = Parameter.fromKey(m.parameterKey)
                Column {
                    KeyValue((p?.let { paramLabel(it) } ?: m.parameterKey) + " · " + provLabel(Provenance.valueOf(m.provenance)),
                        "${Num.fmt(m.value, 3)} ${m.unit}" + (m.uncertainty?.let { " ± ${Num.fmt(it, 3)}" } ?: ""), if (m.approved) OkGreen else WarnOrange)
                    Note("${m.method} · ${fmtDate(m.timestampMs)}" + (if (m.calibrated) " · ✓cal" else "") + (if (m.note.isNotBlank()) " · ${m.note}" else ""))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(m.approved, { scope.launch { repo.setApproval(m, !m.approved, "user") } }, { Text(stringResource(if (m.approved) R.string.approved else R.string.approve_result)) })
                        FilterChip(false, { edit = m }, { Text(stringResource(R.string.manual_edit)) })
                        FilterChip(false, { scope.launch { repo.dao.deleteMeasurement(m) } }, { Text(stringResource(R.string.delete)) })
                    }
                }
            }
        }
        val fusable = ms.filter { it.approved && (it.uncertainty ?: 0.0) > 0 && it.provenance != "ESTIMATED" }.groupBy { it.parameterKey }.filter { it.value.size >= 2 }
        if (fusable.isNotEmpty()) SectionCard(stringResource(R.string.fused_values)) {
            Note(stringResource(R.string.fusion_note))
            for ((k, l) in fusable) {
                // stored uncertainties are expanded (≈95 %): convert to standard uncertainty
                when (val f = Fusion.inverseVariance(l.map { it.value }.toDoubleArray(), l.map { it.uncertainty!! / 2 }.toDoubleArray())) {
                    is ps.ame.honeylab.core.common.LabResult.Ok -> KeyValue((Parameter.fromKey(k)?.let { paramLabel(it) } ?: k) + " (n=${l.size})",
                        "${Num.fmt(f.value.value, 3)} ± ${Num.fmt(2 * f.value.uncertainty, 3)} · " + stringResource(if (f.value.consistent) R.string.consistent else R.string.inconsistent_remeasure),
                        if (f.value.consistent) OkGreen else WarnOrange)
                    is ps.ame.honeylab.core.common.LabResult.Refused -> {}
                }
            }
        }
        SectionCard(stringResource(R.string.change_log)) {
            if (changes.isEmpty()) Note("—")
            for (c in changes.take(30)) Note("${fmtDate(c.timeMs)} · ${c.field}: ${c.oldValue} → ${c.newValue}" + if (c.reason.isNotBlank()) " (${c.reason})" else "")
        }
    }
    edit?.let { m ->
        ManualEditDialog(m.value.toString(), onDismiss = { edit = null }) { v, reason -> scope.launch { repo.editMeasurement(m, v, reason) }; edit = null }
    }
    if (delete) ConfirmDialog(stringResource(R.string.delete), stringResource(R.string.delete_sample_confirm), { delete = false }) {
        scope.launch {
            repo.dao.deleteMeasurementsOf(s.id); repo.dao.deletePhotosOf(s.id); repo.dao.deleteSample(s)
            repo.dao.log(ps.ame.honeylab.data.ChangeLogEntity(entityType = "sample", entityId = s.id.toString(), field = "deleted", oldValue = s.sampleCode, newValue = null, reason = "user"))
            onBack()
        }; delete = false
    }
}

/** Compare samples, hives, seasons and batches on approved measurements. */
@Composable
fun CompareScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val samples by repo.dao.samples().collectAsState(initial = emptyList())
    val selected = remember { mutableStateListOf<Long>() }
    var group by remember { mutableStateOf("sample") }
    var data by remember { mutableStateOf<Map<Long, List<MeasurementEntity>>>(emptyMap()) }
    LaunchedEffect(samples) { data = samples.associate { it.id to repo.dao.measurementsOnce(it.id).filter { m -> m.approved } } }
    val params = listOf(Parameter.MOISTURE, Parameter.DENSITY, Parameter.VISCOSITY_DYNAMIC, Parameter.COLOR_L, Parameter.COLOR_A, Parameter.COLOR_B,
        Parameter.CRYSTAL_AREA_FRACTION, Parameter.IMPURITY_AREA_FRACTION, Parameter.HMF, Parameter.DIASTASE, Parameter.SUCROSE, Parameter.ELECTRICAL_CONDUCTIVITY)
    fun latest(id: Long, p: Parameter) = data[id]?.filter { it.parameterKey == p.key }?.maxByOrNull { it.timestampMs }?.value
    LabScaffold(stringResource(R.string.sec_compare), onBack) {
        ChipsRow {
            for ((k, l) in listOf("sample" to R.string.by_sample, "hive" to R.string.by_hive, "season" to R.string.by_season, "batch" to R.string.by_batch))
                FilterChip(group == k, { group = k }, { Text(stringResource(l)) })
        }
        if (group == "sample") {
            SectionCard(stringResource(R.string.select_samples)) {
                ChipsRow { samples.forEach { s -> FilterChip(s.id in selected, { if (s.id in selected) selected.remove(s.id) else selected.add(s.id) }, { Text(s.sampleCode) }) } }
            }
            val sel = samples.filter { it.id in selected }
            if (sel.size >= 2) {
                SectionCard(stringResource(R.string.comparison)) {
                    for (p in params) {
                        val vals = sel.map { latest(it.id, p) }
                        if (vals.all { it == null }) continue
                        KeyValue(paramLabel(p), vals.joinToString(" | ") { Num.fmt(it, 2) })
                    }
                    val labs = sel.map { s -> listOf(Parameter.COLOR_L, Parameter.COLOR_A, Parameter.COLOR_B).map { latest(s.id, it) } }
                    if (labs.all { l -> l.all { it != null } }) {
                        val a = labs[0].let { Lab(it[0]!!, it[1]!!, it[2]!!) }
                        for (i in 1 until labs.size) KeyValue("ΔE₀₀ ${sel[0].sampleCode} ↔ ${sel[i].sampleCode}", Num.fmt(ColorScience.deltaE2000(a, labs[i].let { Lab(it[0]!!, it[1]!!, it[2]!!) }), 2))
                    }
                    Note(sel.joinToString(" | ") { it.sampleCode })
                }
            } else Note(stringResource(R.string.select_two_samples))
        } else {
            val keyOf: (SampleEntity) -> String = { s -> when (group) { "hive" -> s.hiveNumber; "season" -> s.season; else -> s.batchNumber }.ifBlank { "—" } }
            val groups = samples.groupBy(keyOf)
            for (p in params) {
                val rows = groups.mapNotNull { (k, ss) ->
                    val v = ss.mapNotNull { latest(it.id, p) }
                    if (v.isEmpty()) null else Triple(k, v.average(), v.size)
                }
                if (rows.isEmpty()) continue
                SectionCard(paramLabel(p)) { for ((k, avg, n) in rows) KeyValue(k, "${Num.fmt(avg, 2)} (n=$n)") }
            }
        }
    }
}
