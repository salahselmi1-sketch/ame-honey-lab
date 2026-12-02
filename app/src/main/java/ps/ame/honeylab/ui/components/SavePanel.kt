package ps.ame.honeylab.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.util.Num

/** Sample selection + the standard result actions; stores results with full provenance and a change log. */
@Composable
fun SaveResultsPanel(measurements: List<Measurement>, onReset: () -> Unit, calibrationId: Long? = null, instrument: String = "phone_camera", sessionId: String? = null) {
    val repo = LocalRepo.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sampleId by remember { mutableStateOf<Long?>(null) }
    var edited by remember(measurements) { mutableStateOf(measurements) }
    var editIdx by remember { mutableStateOf<Int?>(null) }
    var editReason by remember { mutableStateOf("") }

    SectionCard(stringResource(R.string.save_results)) {
        SamplePicker(sampleId) { sampleId = it.id }
        for ((i, m) in edited.withIndex()) {
            Box(Modifier.clickable { editIdx = i }) {
                KeyValue("${paramLabel(m.parameter)} (${provLabel(m.provenance)})", "${Num.fmt(m.value, 3)} ${m.unit}" + (m.uncertainty?.let { " ± ${Num.fmt(it, 3)}" } ?: ""))
            }
        }
        fun save(approved: Boolean) {
            val sid = sampleId ?: run { toast(ctx, ctx.getString(R.string.select_sample_first)); return }
            scope.launch {
                for (m in edited) repo.addMeasurement(sid, m, sessionId, instrument, if (editReason.isNotBlank()) "manual: $editReason" else "", calibrationId, approved)
                toast(ctx, ctx.getString(if (approved) R.string.result_approved else R.string.result_saved_pending))
                onReset()
            }
        }
        ResultActions(
            enabled = edited.isNotEmpty(),
            onApprove = { save(true) }, onSavePending = { save(false) },
            onRedo = onReset, onDiscard = { toast(ctx, ctx.getString(R.string.result_discarded)); onReset() },
            onManualEdit = { editIdx = 0 },
        )
        if (edited.size > 1) Note(stringResource(R.string.tap_row_to_edit))
    }
    editIdx?.let { idx ->
        ManualEditDialog(Num.fmt(edited[idx].value, 4), onDismiss = { editIdx = null }) { v, reason ->
            edited = edited.toMutableList().also { l -> l[idx] = l[idx].copy(value = v, method = l[idx].method + "+manual_edit") }
            editReason = reason; editIdx = null
        }
    }
}
