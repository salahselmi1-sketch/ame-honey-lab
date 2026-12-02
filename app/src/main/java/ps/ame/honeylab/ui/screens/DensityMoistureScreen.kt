package ps.ame.honeylab.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.density.DensityCalculator
import ps.ame.honeylab.core.density.DensityResult
import ps.ame.honeylab.core.moisture.MoistureRegressionModel
import ps.ame.honeylab.core.moisture.MoistureResult
import ps.ame.honeylab.core.moisture.RefractometerScaleReader
import ps.ame.honeylab.core.moisture.Refractometry
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.StandardsSeed
import ps.ame.honeylab.data.HoneyTypeEntity
import ps.ame.honeylab.data.ModelEntity
import ps.ame.honeylab.ui.components.AnnotatedImage
import ps.ame.honeylab.ui.components.Dropdown
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.SamplePicker
import ps.ame.honeylab.ui.components.SaveResultsPanel
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.paramLabel
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num

@Composable
fun DensityMoistureScreen(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    LabScaffold(stringResource(R.string.sec_density), onBack) {
        ScrollableTabRow(tab, edgePadding = 0.dp) {
            Tab(tab == 0, { tab = 0 }, text = { Text(stringResource(R.string.density)) })
            Tab(tab == 1, { tab = 1 }, text = { Text(stringResource(R.string.moisture_refractometer)) })
            Tab(tab == 2, { tab = 2 }, text = { Text(stringResource(R.string.moisture_camera)) })
            Tab(tab == 3, { tab = 3 }, text = { Text(stringResource(R.string.moisture_estimate)) })
        }
        when (tab) { 0 -> DensityTab(); 1 -> RefractometerTab(); 2 -> ScaleReaderTab(); else -> MoistureModelTab() }
    }
}

@Composable
private fun DensityTab() {
    var empty by remember { mutableStateOf("") }
    var full by remember { mutableStateOf("") }
    var vol by remember { mutableStateOf("") }
    var temp by remember { mutableStateOf("") }
    var res by remember { mutableStateOf("0.01") }
    var volU by remember { mutableStateOf("0.05") }
    var calibratedWare by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<LabResult<DensityResult>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionCard(stringResource(R.string.density_calculator)) {
            NumberField(stringResource(R.string.mass_empty_g), empty, { empty = it }, unit = "g")
            NumberField(stringResource(R.string.mass_full_g), full, { full = it }, unit = "g")
            NumberField(stringResource(R.string.volume_ml), vol, { vol = it }, unit = "mL")
            NumberField(stringResource(R.string.temperature_c), temp, { temp = it }, unit = "°C")
            NumberField(stringResource(R.string.balance_resolution), res, { res = it }, unit = "g")
            NumberField(stringResource(R.string.volume_uncertainty), volU, { volU = it }, unit = "mL")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(calibratedWare, { calibratedWare = it }); Text(stringResource(R.string.calibrated_ware))
            }
            Button(onClick = {
                val v = listOf(empty, full, vol, temp, res, volU).map { Num.parse(it) }
                result = if (v.any { it == null }) LabResult.Refused(ps.ame.honeylab.core.common.blocking("invalid_input"))
                else DensityCalculator.compute(v[0]!!, v[1]!!, v[2]!!, v[3]!!, v[4]!!, v[5]!!)
            }) { Text(stringResource(R.string.compute)) }
            Note(stringResource(R.string.density_note))
        }
        when (val r = result) {
            is LabResult.Ok -> {
                val d = r.value
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.density), "${Num.fmt(d.densityGml, 4)} ± ${Num.fmt(d.uncertaintyGml, 4)} g/mL")
                    KeyValue(stringResource(R.string.specific_gravity), Num.fmt(d.specificGravity, 4) + " (${Num.fmt(d.temperatureC, 1)}/${Num.fmt(d.temperatureC, 1)} °C)")
                    KeyValue(stringResource(R.string.water_density), Num.fmt(d.waterDensityGml, 6) + " g/mL")
                    IssuesView(d.issues)
                }
                SaveResultsPanel(listOf(
                    Measurement(Parameter.DENSITY, d.densityGml, "g/mL", Provenance.MEASURED, d.uncertaintyGml, "gravimetric_volumetric", calibratedWare, d.temperatureC),
                    Measurement(Parameter.SPECIFIC_GRAVITY, d.specificGravity, "", Provenance.MEASURED, d.uncertaintyGml / d.waterDensityGml, "gravimetric_volumetric", calibratedWare, d.temperatureC),
                ), onReset = { result = null }, instrument = "balance+volumetric")
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
    }
}

@Composable
fun MoistureLimitCheck(moisture: Double) {
    val repo = LocalRepo.current
    val types by repo.dao.honeyTypes().collectAsState(initial = emptyList())
    var type by remember { mutableStateOf<HoneyTypeEntity?>(null) }
    var limits by remember { mutableStateOf(StandardsSeed.limits) }
    LaunchedEffect(Unit) { limits = repo.limits() }
    val lang = AppLanguage.current()
    Dropdown(stringResource(R.string.honey_type), types, type, { if (lang == AppLanguage.AR) it.nameAr else it.nameEn }, { type = it })
    val scopes = type?.scopesCsv?.split(',')?.mapNotNull { runCatching { HoneyScope.valueOf(it) }.getOrNull() }?.toSet() ?: emptySet()
    for (c in StandardsSeed.check(limits, scopes, Parameter.MOISTURE, moisture)) {
        KeyValue("${c.limit.source} ${c.limit.clause} (≤ ${Num.fmt(c.limit.value, 1)} %)", stringResource(if (c.pass) R.string.within_limit else R.string.exceeds_limit), if (c.pass) OkGreen else AlertRed)
        if (!c.limit.verified) Note(stringResource(R.string.limit_unverified), AlertRed)
    }
}

@Composable
private fun RefractometerTab() {
    var mode by remember { mutableIntStateOf(0) }
    var reading by remember { mutableStateOf("") }
    var temp by remember { mutableStateOf("20") }
    var unc by remember { mutableStateOf("") }
    var atc by remember { mutableStateOf(true) }
    var instrument by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<LabResult<MoistureResult>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == 0, { mode = 0 }, { Text(stringResource(R.string.direct_moisture)) })
            FilterChip(mode == 1, { mode = 1 }, { Text(stringResource(R.string.refractive_index)) })
        }
        SectionCard(stringResource(R.string.manual_reading)) {
            NumberField(if (mode == 0) stringResource(R.string.moisture_percent) else stringResource(R.string.refractive_index), reading, { reading = it })
            NumberField(stringResource(R.string.temperature_c), temp, { temp = it })
            NumberField(stringResource(R.string.instrument_uncertainty), unc, { unc = it })
            if (mode == 0) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(atc, { atc = it }); Text(stringResource(R.string.atc)) }
            ps.ame.honeylab.ui.components.TextInput(stringResource(R.string.instrument_name), instrument, { instrument = it })
            Button(onClick = {
                val r = Num.parse(reading); val t = Num.parse(temp)
                result = if (r == null || t == null) LabResult.Refused(ps.ame.honeylab.core.common.blocking("invalid_input"))
                else if (mode == 0) Refractometry.fromDirectReading(r, Num.parse(unc) ?: 0.2, atc, t)
                else Refractometry.fromRefractiveIndex(r, t, Num.parse(unc) ?: 0.0002)
            }) { Text(stringResource(R.string.compute)) }
            Note(stringResource(R.string.refractometer_note))
        }
        when (val r = result) {
            is LabResult.Ok -> {
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.moisture_measured), "${Num.fmt(r.value.moisturePercent, 1)} ± ${Num.fmt(r.value.uncertainty, 1)} %")
                    IssuesView(r.value.issues)
                    MoistureLimitCheck(r.value.moisturePercent)
                }
                SaveResultsPanel(buildList {
                    add(Measurement(Parameter.MOISTURE, r.value.moisturePercent, "%", Provenance.ENTERED, r.value.uncertainty, r.value.method, true, Num.parse(temp)))
                    if (mode == 1) Num.parse(reading)?.let { add(Measurement(Parameter.REFRACTIVE_INDEX, it, "", Provenance.ENTERED, Num.parse(unc) ?: 0.0002, "refractometer", true, Num.parse(temp))) }
                }, onReset = { result = null }, instrument = instrument.ifBlank { "refractometer" })
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
    }
}

@Composable
private fun ScaleReaderTab() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var bmp by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var row1 by remember { mutableStateOf<Float?>(null) }
    var row2 by remember { mutableStateOf<Float?>(null) }
    var v1 by remember { mutableStateOf("") }
    var v2 by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<LabResult<RefractometerScaleReader.Reading>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Note(stringResource(R.string.scale_reader_intro))
        ImageSourceButtons("refracto") { uri -> scope.launch { bmp = withContext(Dispatchers.IO) { Images.load(ctx, uri, 1200) }; row1 = null; row2 = null; result = null } }
        bmp?.let { b ->
            val pts = listOfNotNull(row1?.let { Offset(b.width / 2f, it) to Color.Cyan }, row2?.let { Offset(b.width / 2f, it) to Color.Magenta })
            AnnotatedImage(b, emptyList(), pts) { _, y -> if (row1 == null || row2 != null) { row1 = y; row2 = null } else row2 = y }
            Note(stringResource(R.string.tap_two_graduations))
            NumberField(stringResource(R.string.graduation_1_value), v1, { v1 = it })
            NumberField(stringResource(R.string.graduation_2_value), v2, { v2 = it })
            Button(enabled = row1 != null && row2 != null && Num.parse(v1) != null && Num.parse(v2) != null, onClick = {
                val cal = RefractometerScaleReader.ScaleCalibration(row1!!.toDouble(), Num.parse(v1)!!, row2!!.toDouble(), Num.parse(v2)!!)
                scope.launch { result = withContext(Dispatchers.Default) { RefractometerScaleReader.read(Images.toArgb(b).toGray(), cal) } }
            }) { Text(stringResource(R.string.read_scale)) }
        }
        when (val r = result) {
            is LabResult.Ok -> {
                SectionCard(stringResource(R.string.results)) {
                    KeyValue(stringResource(R.string.boundary_row), Num.fmt(r.value.boundaryRow, 1))
                    KeyValue(stringResource(R.string.camera_reading), "${Num.fmt(r.value.value, 2)} ± ${Num.fmt(r.value.uncertainty, 2)}")
                    IssuesView(r.warnings)
                    Note(stringResource(R.string.scale_reading_units_note))
                }
                SaveResultsPanel(listOf(Measurement(Parameter.MOISTURE, r.value.value, "%", Provenance.MEASURED, r.value.uncertainty, "refractometer_camera_scale", true)),
                    onReset = { result = null; bmp = null }, instrument = "refractometer+camera")
            }
            is LabResult.Refused -> IssuesView(r.reasons)
            null -> {}
        }
    }
}

/** Empirical moisture model trained only on the user's documented samples (refractometer moisture as truth). */
@Composable
private fun MoistureModelTab() {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val candidates = listOf(Parameter.DENSITY, Parameter.VISCOSITY_DYNAMIC, Parameter.COLOR_L, Parameter.ELECTRICAL_CONDUCTIVITY)
    var chosen by remember { mutableStateOf(setOf(Parameter.DENSITY)) }
    var trainResult by remember { mutableStateOf<LabResult<MoistureRegressionModel>?>(null) }
    val models by repo.dao.models().collectAsState(initial = emptyList())
    val active = models.firstOrNull { it.task == "moisture_regression" && it.status == "ACTIVE" }
    var sampleId by remember { mutableStateOf<Long?>(null) }
    var prediction by remember { mutableStateOf<LabResult<MoistureResult>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Note(stringResource(R.string.moisture_model_intro))
        SectionCard(stringResource(R.string.features)) {
            for (p in candidates) Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(p in chosen, { chosen = if (it) chosen + p else chosen - p }); Text(paramLabel(p))
            }
            Button(enabled = chosen.isNotEmpty(), onClick = {
                scope.launch {
                    trainResult = withContext(Dispatchers.IO) {
                        val all = repo.dao.allApprovedMeasurements().groupBy { it.sampleId }
                        val names = chosen.toList()
                        val xs = ArrayList<DoubleArray>(); val ys = ArrayList<Double>()
                        for ((_, ms) in all) {
                            val truth = ms.filter { it.parameterKey == Parameter.MOISTURE.key && it.provenance != Provenance.ESTIMATED.name }.maxByOrNull { it.timestampMs } ?: continue
                            val f = names.map { p -> ms.filter { it.parameterKey == p.key }.maxByOrNull { it.timestampMs }?.value }
                            if (f.any { it == null }) continue
                            xs += f.map { it!! }.toDoubleArray(); ys += truth.value
                        }
                        MoistureRegressionModel.train(names.map { it.key }, xs, ys.toDoubleArray())
                    }
                }
            }) { Text(stringResource(R.string.train_model)) }
        }
        when (val t = trainResult) {
            is LabResult.Ok -> SectionCard(stringResource(R.string.model_candidate)) {
                KeyValue(stringResource(R.string.training_samples), t.value.trainingSize.toString())
                KeyValue(stringResource(R.string.loo_rmse), Num.fmt(t.value.looRmse, 2) + " %")
                Button(onClick = {
                    scope.launch {
                        val versions = repo.dao.modelsOnce().filter { it.task == "moisture_regression" }
                        for (m in versions) if (m.status == "ACTIVE") repo.dao.upsertModel(m.copy(status = "RETIRED"))
                        val ver = (versions.maxOfOrNull { it.version } ?: 0) + 1
                        val payload = JSONObject(t.value.export().mapValues { (_, v) -> if (v is List<*>) JSONArray(v) else v }).toString()
                        repo.dao.upsertModel(ModelEntity("moisture_regression_v$ver", "moisture_regression", ver, "local_training", "", "ACTIVE", null, t.value.trainingSize, null, "", payload))
                        toast(ctx, ctx.getString(R.string.model_activated))
                    }
                }) { Text(stringResource(R.string.approve_and_activate)) }
            }
            is LabResult.Refused -> IssuesView(t.reasons)
            null -> {}
        }
        SectionCard(stringResource(R.string.estimate_for_sample)) {
            KeyValue(stringResource(R.string.active_model), active?.let { "${it.id} (n=${it.testSize})" } ?: stringResource(R.string.none), if (active == null) AlertRed else Color.Unspecified)
            SamplePicker(sampleId) { sampleId = it.id }
            Button(enabled = active != null && sampleId != null, onClick = {
                scope.launch {
                    val o = JSONObject(active!!.payloadJson)
                    fun arr(k: String) = o.getJSONArray(k).let { a -> DoubleArray(a.length()) { a.getDouble(it) } }
                    val feats = o.getJSONArray("features").let { a -> (0 until a.length()).map { a.getString(it) } }
                    val model = MoistureRegressionModel.restore(feats, arr("coefficients"), o.getDouble("looRmse"), o.getInt("n"), arr("min"), arr("max"))
                    val ms = repo.dao.measurementsOnce(sampleId!!).filter { it.approved }
                    val x = feats.map { k -> ms.filter { it.parameterKey == k }.maxByOrNull { it.timestampMs }?.value }
                    prediction = if (x.any { it == null }) LabResult.Refused(ps.ame.honeylab.core.common.blocking("feature_mismatch")) else model.predict(x.map { it!! }.toDoubleArray())
                }
            }) { Text(stringResource(R.string.estimate)) }
            when (val p = prediction) {
                is LabResult.Ok -> {
                    KeyValue(stringResource(R.string.moisture_estimated), "${Num.fmt(p.value.moisturePercent, 1)} ± ${Num.fmt(p.value.uncertainty, 1)} %", Color(0xFF1565C0))
                    IssuesView(p.value.issues)
                    OutlinedButton(onClick = {
                        scope.launch {
                            repo.addMeasurement(sampleId!!, Measurement(Parameter.MOISTURE_ESTIMATED, p.value.moisturePercent, "%", Provenance.ESTIMATED, p.value.uncertainty, p.value.method), approved = true)
                            toast(ctx, ctx.getString(R.string.saved)); prediction = null
                        }
                    }) { Text(stringResource(R.string.save_estimate)) }
                }
                is LabResult.Refused -> IssuesView(p.reasons)
                null -> {}
            }
        }
    }
}
