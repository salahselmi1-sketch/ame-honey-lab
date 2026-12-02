package ps.ame.honeylab.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.spectral.RawSpectrum
import ps.ame.honeylab.core.spectral.ReferenceLines
import ps.ame.honeylab.core.spectral.SpectralMath
import ps.ame.honeylab.core.spectral.Spectrum
import ps.ame.honeylab.core.spectral.SpectrumExtractor
import ps.ame.honeylab.core.spectral.WavelengthCalibration
import ps.ame.honeylab.data.CalKind
import ps.ame.honeylab.data.CalibrationStore
import ps.ame.honeylab.data.Codecs
import ps.ame.honeylab.data.HoneyTypeEntity
import ps.ame.honeylab.data.SpectrumEntity
import ps.ame.honeylab.ui.components.AnnotatedImage
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.Dropdown
import ps.ame.honeylab.ui.components.ImageSourceButtons
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.LineChart
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.Overlay
import ps.ame.honeylab.ui.components.SaveResultsPanel
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.HoneyAmber
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num

@Composable
fun SpectralScreen(onBack: () -> Unit) {
    val repo = LocalRepo.current
    val prefs = LocalPrefs.current
    val ctx = LocalContext.current
    val store = remember { CalibrationStore(repo.dao) }
    val scope = rememberCoroutineScope()
    var cal by remember { mutableStateOf<Pair<WavelengthCalibration, Long>?>(null) }
    var bmp by remember { mutableStateOf<Bitmap?>(null) }
    var band by remember { mutableStateOf(0.45f..0.55f) }
    var raw by remember { mutableStateOf<LabResult<RawSpectrum>?>(null) }
    var slot by remember { mutableIntStateOf(2) } // 0 dark, 1 reference, 2 sample
    val captured = remember { mutableStateMapOf<Int, Spectrum>() }
    val assignments = remember { mutableStateMapOf<Int, String>() } // peak index → nm text
    var degree by remember { mutableIntStateOf(1) }
    var calIssues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    val types by repo.dao.honeyTypes().collectAsState(initial = emptyList())
    var type by remember { mutableStateOf<HoneyTypeEntity?>(null) }
    LaunchedEffect(Unit) { cal = store.wavelength() }
    val lang = AppLanguage.current()

    LabScaffold(stringResource(R.string.sec_spectral), onBack) {
        Note(stringResource(R.string.spectral_intro))
        Note(stringResource(R.string.spectral_no_ir_uv), AlertRed)
        SectionCard(stringResource(R.string.calibration_status)) {
            KeyValue(stringResource(R.string.wavelength_calibration), cal?.let { "${it.first.lines} lines · RMSE ${Num.fmt(it.first.rmseNm, 2)} nm" } ?: stringResource(R.string.none), if (cal != null) OkGreen else AlertRed)
        }
        SectionCard(stringResource(R.string.spectrum_image)) {
            ImageSourceButtons("spectrum") { uri -> scope.launch { bmp = withContext(Dispatchers.IO) { Images.load(ctx, uri, 1600) }; raw = null; assignments.clear() } }
            bmp?.let { b ->
                val r0 = (band.start * b.height).toInt(); val r1 = (band.endInclusive * b.height).toInt()
                AnnotatedImage(b, listOf(Overlay(Roi(0, r0, b.width, (r1 - r0).coerceAtLeast(1)), HoneyGold)))
                Text(stringResource(R.string.select_band))
                RangeSlider(band, { band = it }, valueRange = 0f..1f)
                Button(onClick = {
                    scope.launch { raw = withContext(Dispatchers.Default) { SpectrumExtractor.extract(Images.toArgb(b), r0, r1.coerceAtLeast(r0 + 3).coerceAtMost(b.height)) } }
                }) { Text(stringResource(R.string.extract_profile)) }
            }
        }
        val rs = (raw as? LabResult.Ok)?.value
        (raw as? LabResult.Refused)?.let { IssuesView(it.reasons) }
        (raw as? LabResult.Ok)?.let { IssuesView(it.warnings) }
        if (rs != null) {
            val peaks = remember(rs) { SpectrumExtractor.findPeaks(rs.intensity) }
            SectionCard(stringResource(R.string.intensity_profile)) {
                LineChart(listOf(DoubleArray(rs.intensity.size) { it.toDouble() } to rs.intensity), listOf(HoneyAmber), markersX = peaks.map { it.toDouble() })
                Note(stringResource(R.string.peaks_found, peaks.size))
            }
            SectionCard(stringResource(R.string.wavelength_calibration)) {
                Note(stringResource(R.string.wavelength_cal_hint))
                Note(ReferenceLines.HG_CFL.entries.joinToString(" · ") { "${it.key}" } + " · " + ReferenceLines.EU_RED_CFL.keys.joinToString())
                for (p in peaks.take(8)) NumberField(stringResource(R.string.peak_at_px, p), assignments[p] ?: "", { assignments[p] = it }, unit = "nm")
                ChipsRow {
                    FilterChip(degree == 1, { degree = 1 }, { Text(stringResource(R.string.linear)) })
                    FilterChip(degree == 2, { degree = 2 }, { Text(stringResource(R.string.quadratic)) })
                }
                Button(onClick = {
                    val pairs = assignments.mapNotNull { (k, v) -> Num.parse(v)?.let { SpectrumExtractor.refinePeak(rs.intensity, k) to it } }
                    when (val c = WavelengthCalibration.fit(pairs.map { it.first }.toDoubleArray(), pairs.map { it.second }.toDoubleArray(), degree)) {
                        is LabResult.Ok -> scope.launch {
                            val o = JSONObject().put("coef", JSONArray(c.value.fit.coefficients.toList())).put("lines", c.value.lines)
                            store.save(CalKind.WAVELENGTH, "wavelength (${c.value.lines} lines)", o, prefs.calibrationValidityDays, c.value.rmseNm)
                            cal = store.wavelength(); calIssues = c.warnings; toast(ctx, ctx.getString(R.string.saved))
                        }
                        is LabResult.Refused -> calIssues = c.reasons
                    }
                }) { Text(stringResource(R.string.save_calibration)) }
                IssuesView(calIssues)
            }
            SectionCard(stringResource(R.string.store_spectrum_as)) {
                ChipsRow {
                    FilterChip(slot == 0, { slot = 0 }, { Text(stringResource(R.string.dark_signal)) })
                    FilterChip(slot == 1, { slot = 1 }, { Text(stringResource(R.string.reference_spectrum)) })
                    FilterChip(slot == 2, { slot = 2 }, { Text(stringResource(R.string.sample_spectrum)) })
                }
                Button(enabled = cal != null, onClick = { captured[slot] = SpectralMath.toGrid(rs, cal!!.first) }) { Text(stringResource(R.string.use_this_spectrum)) }
                Note(stringResource(R.string.same_exposure_note))
                KeyValue(stringResource(R.string.captured), listOf(0, 1, 2).filter { it in captured }.joinToString { listOf(ctx.getString(R.string.dark_signal), ctx.getString(R.string.reference_spectrum), ctx.getString(R.string.sample_spectrum))[it] })
            }
        }
        val s = captured[2]; val ref = captured[1]
        if (s != null && ref != null) {
            when (val t = SpectralMath.transmission(s, ref, captured[0])) {
                is LabResult.Ok -> {
                    val absorb = t.value.absorbance
                    SectionCard(stringResource(R.string.relative_spectra)) {
                        LineChart(listOf(t.value.transmittance.wavelengthsNm to t.value.transmittance.values), listOf(HoneyGold))
                        Note(stringResource(R.string.transmittance_curve))
                        LineChart(listOf(absorb.wavelengthsNm to absorb.values), listOf(HoneyAmber))
                        Note(stringResource(R.string.absorbance_curve))
                        IssuesView(t.value.issues)
                    }
                    var lib by remember { mutableStateOf<List<Spectrum>>(emptyList()) }
                    SectionCard(stringResource(R.string.compare_with_library)) {
                        Dropdown(stringResource(R.string.honey_type), types, type, { if (lang == AppLanguage.AR) it.nameAr else it.nameEn }, { type = it })
                        LaunchedEffect(type) {
                            lib = type?.let { tp -> repo.dao.referenceSpectra(tp.id).filter { it.kind == "ABSORBANCE" }.map { Spectrum(Codecs.parseCsv(it.wavelengthsCsv), Codecs.parseCsv(it.valuesCsv)) } }.orEmpty()
                        }
                        val sameGrid = lib.filter { it.wavelengthsNm.contentEquals(absorb.wavelengthsNm) }
                        KeyValue(stringResource(R.string.library_spectra), "${sameGrid.size}")
                        var corr: Double? = null
                        if (sameGrid.isNotEmpty()) {
                            corr = sameGrid.map { SpectralMath.correlation(absorb, it) }.filter { it.isFinite() }.average()
                            KeyValue(stringResource(R.string.mean_correlation), Num.fmt(corr, 4))
                            KeyValue(stringResource(R.string.spectral_angle), Num.fmt(sameGrid.map { SpectralMath.spectralAngle(absorb, it) }.average(), 4) + " rad")
                        }
                        when (val a = SpectralMath.anomaly(absorb, sameGrid)) {
                            is LabResult.Ok -> {
                                KeyValue(stringResource(R.string.out_of_band), Num.fmt(a.value.outOfBandFraction * 100, 1) + " %")
                                KeyValue(stringResource(R.string.max_deviation), "z=${Num.fmt(a.value.maxZ, 1)} @ ${Num.fmt(a.value.wavelengthOfMaxZ, 0)} nm")
                            }
                            is LabResult.Refused -> IssuesView(a.reasons)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = type != null, onClick = {
                                scope.launch {
                                    repo.dao.insertSpectrum(SpectrumEntity(name = "reference ${type!!.id}", kind = "ABSORBANCE", honeyTypeId = type!!.id, isReference = true,
                                        wavelengthsCsv = Codecs.csv(absorb.wavelengthsNm), valuesCsv = Codecs.csv(absorb.values.map { if (it.isFinite()) it else 0.0 }.toDoubleArray()), calibrationId = cal?.second))
                                    toast(ctx, ctx.getString(R.string.saved))
                                }
                            }) { Text(stringResource(R.string.add_to_reference_library)) }
                        }
                        Note(stringResource(R.string.reference_library_note))
                        if (corr != null) SaveResultsPanel(listOf(Measurement(Parameter.SPECTRAL_SIMILARITY, corr, "", Provenance.RELATIVE_INDEX, null, "vis_absorbance_correlation", true)),
                            onReset = { captured.remove(2) }, calibrationId = cal?.second, instrument = "diy_spectrometer")
                    }
                }
                is LabResult.Refused -> IssuesView(t.reasons)
            }
        }
    }
}
