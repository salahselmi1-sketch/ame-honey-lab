package ps.ame.honeylab.camera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CaptureRequest
import android.speech.tts.TextToSpeech
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.guidance.CaptureGuidance
import ps.ame.honeylab.core.guidance.FrameObservation
import ps.ame.honeylab.core.guidance.GuidanceConfig
import ps.ame.honeylab.core.image.GrayImage
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.IssuesView
import ps.ame.honeylab.ui.theme.HoneyGold
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.IssueText
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.sqrt

/** Relative guide frames (fractions of the portrait 3:4 frame). */
object GuideFrames {
    val sample = floatArrayOf(0.28f, 0.34f, 0.72f, 0.80f)    // left, top, right, bottom
    val reference = floatArrayOf(0.36f, 0.06f, 0.64f, 0.24f)
    fun roi(f: FloatArray, w: Int, h: Int) = Roi((f[0] * w).toInt(), (f[1] * h).toInt(), ((f[2] - f[0]) * w).toInt(), ((f[3] - f[1]) * h).toInt())
}

/** Downsamples the Y plane to a small gray image rotated to display orientation. */
internal fun ImageProxy.toSmallGray(targetW: Int = 120): GrayImage {
    val plane = planes[0]
    val buf = plane.buffer
    val rs = plane.rowStride; val ps = plane.pixelStride
    val step = (width / targetW).coerceAtLeast(1)
    val w = width / step; val h = height / step
    val raw = FloatArray(w * h)
    for (y in 0 until h) for (x in 0 until w) raw[y * w + x] = (buf.get(y * step * rs + x * step * ps).toInt() and 0xFF).toFloat()
    return when (imageInfo.rotationDegrees) {
        90 -> GrayImage(h, w, FloatArray(w * h) { i -> val nx = i % h; val ny = i / h; raw[(h - 1 - nx) * w + ny] })
        180 -> GrayImage(w, h, FloatArray(w * h) { i -> raw[w * h - 1 - i] })
        270 -> GrayImage(h, w, FloatArray(w * h) { i -> val nx = i % h; val ny = i / h; raw[nx * w + (w - 1 - ny)] })
        else -> GrayImage(w, h, raw)
    }
}

private fun stats(g: GrayImage, r: Roi): Pair<Double, Double> {
    val c = r.clampTo(g.width, g.height)
    var s = 0.0; var s2 = 0.0
    for (y in c.y until c.y + c.h) for (x in c.x until c.x + c.w) { val v = g[x, y].toDouble(); s += v; s2 += v * v }
    val m = s / c.area
    return m to sqrt((s2 / c.area - m * m).coerceAtLeast(0.0))
}

class VoiceGuide(context: Context, lang: String) {
    private var ready = false
    private var last = ""; private var lastMs = 0L
    private lateinit var tts: TextToSpeech
    init {
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (ready) tts.language = Locale(if (lang == AppLanguage.AR) "ar" else "en")
        }
    }
    fun say(text: String) {
        val now = System.currentTimeMillis()
        if (!ready || (text == last && now - lastMs < 6000) || now - lastMs < 2500) return
        last = text; lastMs = now
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "guide")
    }
    fun shutdown() = tts.shutdown()
}

/**
 * Live camera that monitors position, stability, light, focus, reflections, sample and reference visibility.
 * Capture is only allowed when no blocking issue is present.
 */
@OptIn(ExperimentalCamera2Interop::class)
@Composable
fun GuidedCamera(
    config: GuidanceConfig,
    outputDir: File,
    onIssues: (List<Issue>) -> Unit,
    onCaptured: (File) -> Unit,
    captureAllowed: Boolean = true,
    sensors: SensorHub = rememberSensorHub(LocalPrefs.current.tiltOffsetDeg.toDouble()),
) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val prefs = LocalPrefs.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val req = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) req.launch(Manifest.permission.CAMERA) }
    if (!granted) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(R.string.camera_permission_needed))
            Button(onClick = { req.launch(Manifest.permission.CAMERA) }) { Text(stringResource(R.string.grant_permission)) }
        }
        return
    }
    var issues by remember { mutableStateOf<List<Issue>>(emptyList()) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torch by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    val capture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
        .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()).build() }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val voice = remember { VoiceGuide(ctx, AppLanguage.current()) }
    val cfg by rememberUpdatedState(config)
    val issuesCb by rememberUpdatedState(onIssues)
    DisposableEffect(Unit) { onDispose { voice.shutdown(); executor.shutdown() } }

    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FIT_CENTER } }
    DisposableEffect(owner) {
        val providerF = ProcessCameraProvider.getInstance(ctx)
        var provider: ProcessCameraProvider? = null
        providerF.addListener({
            val p = providerF.get(); provider = p
            val rs = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
            val preview = Preview.Builder().setResolutionSelector(rs).build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val analysis = ImageAnalysis.Builder().setResolutionSelector(rs).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            var prev: GrayImage? = null
            var lastT = 0L
            analysis.setAnalyzer(executor) { img ->
                try {
                    val now = System.currentTimeMillis()
                    if (now - lastT < 250) return@setAnalyzer
                    lastT = now
                    val g = img.toSmallGray()
                    val sRoi = GuideFrames.roi(GuideFrames.sample, g.width, g.height)
                    val rRoi = GuideFrames.roi(GuideFrames.reference, g.width, g.height)
                    val (rm, rsd) = stats(g, rRoi)
                    val refPresent = rm > 150 && rsd < 25 // white reference card
                    val obs = FrameObservation(g, prev, sensors.tilt.value, sensors.gyro.value, sensors.lux.value, sRoi, if (refPresent) rRoi else null)
                    val found = CaptureGuidance.evaluate(obs, cfg)
                    prev = g
                    previewView.post {
                        issues = found; issuesCb(found)
                        if (prefs.voiceGuidance) found.firstOrNull { it.severity == Issue.Severity.BLOCKING }?.let { voice.say(IssueText.of(ctx, it)) }
                    }
                } finally { img.close() }
            }
            p.unbindAll()
            camera = p.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis, capture)
        }, ContextCompat.getMainExecutor(ctx))
        onDispose { provider?.unbindAll() }
    }

    val blocking = issues.any { it.severity == Issue.Severity.BLOCKING }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(Color.Black)) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                fun frame(f: FloatArray, c: Color) = drawRect(c, Offset(f[0] * size.width, f[1] * size.height), Size((f[2] - f[0]) * size.width, (f[3] - f[1]) * size.height), style = Stroke(3.dp.toPx()))
                frame(GuideFrames.sample, if (blocking) Color.Red else HoneyGold)
                frame(GuideFrames.reference, Color.White)
            }
            Text(stringResource(R.string.reference_frame), color = Color.White, modifier = Modifier.align(Alignment.TopCenter).padding(top = 2.dp))
        }
        ChipsRow {
            FilterChip(selected = torch, enabled = camera?.cameraInfo?.hasFlashUnit() == true, onClick = { torch = !torch; camera?.cameraControl?.enableTorch(torch) }, label = { Text(stringResource(R.string.flash)) })
            FilterChip(selected = locked, onClick = {
                locked = !locked
                camera?.let { cam ->
                    Camera2CameraControl.from(cam.cameraControl).setCaptureRequestOptions(
                        CaptureRequestOptions.Builder().setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK, locked)
                            .setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK, locked).build())
                }
            }, label = { Text(stringResource(R.string.lock_exposure)) })
            Button(enabled = captureAllowed && !blocking, onClick = {
                outputDir.mkdirs()
                val f = File(outputDir, "capture_${System.currentTimeMillis()}.jpg")
                capture.takePicture(ImageCapture.OutputFileOptions.Builder(f).build(), ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(r: ImageCapture.OutputFileResults) = onCaptured(f)
                    override fun onError(e: ImageCaptureException) { issuesCb(listOf(Issue("capture_failed", Issue.Severity.BLOCKING))) }
                })
            }) { Text(stringResource(R.string.capture)) }
        }
        IssuesView(issues)
        if (issues.isEmpty()) Text(stringResource(R.string.guide_all_ok), color = HoneyGold)
    }
}
