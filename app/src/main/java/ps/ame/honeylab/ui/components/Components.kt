package ps.ame.honeylab.ui.components

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.data.SampleEntity
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.HoneyDark
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.ui.theme.WarnOrange
import ps.ame.honeylab.util.IssueText
import ps.ame.honeylab.util.Num
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabScaffold(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(title, fontWeight = FontWeight.Bold) },
            navigationIcon = { if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) } },
            actions = { actions() },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = HoneyDark, titleContentColor = HoneyGold, navigationIconContentColor = HoneyGold, actionIconContentColor = HoneyGold),
        )
    }) { pad ->
        val m = Modifier.padding(pad).fillMaxSize().padding(horizontal = 12.dp)
        Column(if (scroll) m.verticalScroll(rememberScrollState()) else m, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Spacer(Modifier.height(4.dp))
            content()
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
fun SectionCard(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun Note(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = color)

@Composable
fun NumberField(label: String, value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), unit: String? = null) {
    val invalid = value.isNotBlank() && Num.parse(value) == null
    OutlinedTextField(
        value = value, onValueChange = onValue, label = { Text(label) }, singleLine = true, isError = invalid,
        suffix = if (unit != null) ({ Text(unit) }) else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier,
        supportingText = if (invalid) ({ Text(stringResource(R.string.invalid_number)) }) else null,
    )
}

@Composable
fun TextInput(label: String, value: String, onValue: (String) -> Unit, modifier: Modifier = Modifier.fillMaxWidth(), singleLine: Boolean = true) =
    OutlinedTextField(value = value, onValueChange = onValue, label = { Text(label) }, singleLine = singleLine, modifier = modifier)

@Composable
fun KeyValue(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = valueColor)
    }
}

@Composable
fun <T> Dropdown(label: String, options: List<T>, selected: T?, labelOf: @Composable (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier.fillMaxWidth()) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: " + (selected?.let { labelOf(it) } ?: "—"), modifier = Modifier.weight(1f))
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(labelOf(o)) }, onClick = { onSelect(o); open = false }) }
        }
    }
}

@Composable
fun SamplePicker(selectedId: Long?, onSelect: (SampleEntity) -> Unit) {
    val repo = LocalRepo.current
    val samples by repo.dao.samples().collectAsState(initial = emptyList())
    val sel = samples.firstOrNull { it.id == selectedId }
    if (samples.isEmpty()) Note(stringResource(R.string.no_samples_hint))
    else Dropdown(stringResource(R.string.sample), samples, sel, { "${it.sampleCode} · ${it.hiveNumber}" }, onSelect)
}

@Composable
fun IssuesView(issues: List<Issue>) {
    val ctx = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in issues) Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, color) = when (i.severity) {
                Issue.Severity.BLOCKING -> Icons.Filled.Error to AlertRed
                Issue.Severity.WARNING -> Icons.Filled.Warning to WarnOrange
                Issue.Severity.INFO -> Icons.Filled.Info to MaterialTheme.colorScheme.primary
            }
            Icon(icon, null, tint = color, modifier = Modifier.padding(end = 6.dp))
            Text(IssueText.of(ctx, i), style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Camera (full-resolution file) or gallery source for an analysis image. */
@Composable
fun ImageSourceButtons(prefix: String, onImage: (Uri) -> Unit) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<Uri?>(null) }
    val take = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) pending?.let(onImage) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { it?.let(onImage) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = {
            val f = File(File(ctx.filesDir, "media"), "${prefix}_${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
            val u = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            pending = u; take.launch(u)
        }) { Text(stringResource(R.string.take_photo)) }
        OutlinedButton(onClick = { pick.launch("image/*") }) { Text(stringResource(R.string.pick_image)) }
    }
}

data class Overlay(val roi: Roi, val color: Color, val filled: Boolean = false)

/**
 * Displays a bitmap scaled to width with overlays. [onTap] receives image-pixel coordinates.
 */
@Composable
fun AnnotatedImage(bitmap: Bitmap, overlays: List<Overlay> = emptyList(), points: List<Pair<Offset, Color>> = emptyList(), onTap: ((Float, Float) -> Unit)? = null) {
    val ratio = bitmap.width.toFloat() / bitmap.height
    Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
        Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        Canvas(Modifier.fillMaxSize().let { m ->
            if (onTap != null) m.pointerInput(bitmap) {
                detectTapGestures { o -> onTap(o.x / size.width * bitmap.width, o.y / size.height * bitmap.height) }
            } else m
        }) {
            val sx = size.width / bitmap.width; val sy = size.height / bitmap.height
            for (o in overlays) {
                val tl = Offset(o.roi.x * sx, o.roi.y * sy); val sz = Size(o.roi.w * sx, o.roi.h * sy)
                if (o.filled) drawRect(o.color.copy(alpha = 0.35f), tl, sz)
                drawRect(o.color, tl, sz, style = Stroke(width = 2.dp.toPx()))
            }
            for ((p, c) in points) drawCircle(c, 6.dp.toPx(), Offset(p.x * sx, p.y * sy), style = Stroke(2.dp.toPx()))
        }
    }
}

/** Two taps on the image define a rectangle. */
class RoiPicker {
    var first by mutableStateOf<Offset?>(null)
    var roi by mutableStateOf<Roi?>(null)
    fun tap(x: Float, y: Float) {
        val f = first
        if (f == null) { first = Offset(x, y); roi = null }
        else {
            val x0 = minOf(f.x, x).toInt(); val y0 = minOf(f.y, y).toInt()
            roi = Roi(x0, y0, (kotlin.math.abs(x - f.x)).toInt().coerceAtLeast(2), (kotlin.math.abs(y - f.y)).toInt().coerceAtLeast(2))
            first = null
        }
    }
}

@Composable
fun LineChart(series: List<Pair<DoubleArray, DoubleArray>>, colors: List<Color>, modifier: Modifier = Modifier.fillMaxWidth().height(180.dp), markersX: List<Double> = emptyList()) {
    val axis = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(modifier) {
        val all = series.filter { it.first.isNotEmpty() }
        if (all.isEmpty()) return@Canvas
        val xs = all.flatMap { s -> s.first.toList() }; val ys = all.flatMap { s -> s.second.filter { it.isFinite() } }
        if (ys.isEmpty()) return@Canvas
        val x0 = xs.min(); val x1 = xs.max().let { if (it == x0) x0 + 1 else it }
        val y0 = ys.min(); val y1 = ys.max().let { if (it == y0) y0 + 1 else it }
        fun px(x: Double) = ((x - x0) / (x1 - x0) * size.width).toFloat()
        fun py(y: Double) = (size.height - (y - y0) / (y1 - y0) * size.height).toFloat()
        drawLine(axis, Offset(0f, size.height), Offset(size.width, size.height))
        drawLine(axis, Offset(0f, 0f), Offset(0f, size.height))
        for ((k, s) in all.withIndex()) {
            val path = Path(); var started = false
            for (i in s.first.indices) {
                val y = s.second[i]; if (!y.isFinite()) { started = false; continue }
                if (!started) { path.moveTo(px(s.first[i]), py(y)); started = true } else path.lineTo(px(s.first[i]), py(y))
            }
            drawPath(path, colors[k % colors.size], style = Stroke(2.dp.toPx()))
        }
        for (m in markersX) drawLine(AlertRed, Offset(px(m), 0f), Offset(px(m), size.height))
    }
}

@Composable
fun BarChart(labels: List<String>, values: List<Double?>, max: Double = 100.0) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.forEachIndexed { i, l ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(l, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(110.dp))
                val v = values[i]
                Box(Modifier.weight(1f).height(14.dp)) {
                    Canvas(Modifier.fillMaxSize()) {
                        drawRect(Color.LightGray.copy(alpha = 0.4f), size = size)
                        if (v != null) drawRect(HoneyGold, size = Size((size.width * (v / max)).toFloat().coerceIn(0f, size.width), size.height))
                    }
                }
                Text(v?.let { Num.fmt(it, 0) } ?: stringResource(R.string.not_assessed), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 6.dp).width(64.dp))
            }
        }
    }
}

/** Standard result actions required by the specification. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResultActions(enabled: Boolean, onApprove: () -> Unit, onSavePending: () -> Unit, onRedo: () -> Unit, onDiscard: () -> Unit, onManualEdit: (() -> Unit)? = null) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Button(onClick = onApprove, enabled = enabled) { Text(stringResource(R.string.approve_result)) }
        FilledTonalButton(onClick = onSavePending, enabled = enabled) { Text(stringResource(R.string.save_pending)) }
        OutlinedButton(onClick = onRedo) { Text(stringResource(R.string.remeasure)) }
        OutlinedButton(onClick = onDiscard, enabled = enabled) { Text(stringResource(R.string.discard_result)) }
        if (onManualEdit != null) OutlinedButton(onClick = onManualEdit, enabled = enabled) { Text(stringResource(R.string.manual_edit)) }
    }
}

@Composable
fun ManualEditDialog(initial: String, onDismiss: () -> Unit, onConfirm: (Double, String) -> Unit) {
    var v by remember { mutableStateOf(initial) }
    var reason by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.manual_edit)) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberField(stringResource(R.string.value), v, { v = it })
            TextInput(stringResource(R.string.reason_required), reason, { reason = it })
        }
    }, confirmButton = {
        TextButton(enabled = Num.parse(v) != null && reason.isNotBlank(), onClick = { onConfirm(Num.parse(v)!!, reason) }) { Text(stringResource(R.string.ok)) }
    }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })
}

@Composable
fun ConfirmDialog(title: String, text: String, onDismiss: () -> Unit, onConfirm: () -> Unit) =
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } })

fun toast(ctx: android.content.Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipsRow(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
