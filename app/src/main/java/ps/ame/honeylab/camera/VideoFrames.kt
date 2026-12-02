package ps.ame.honeylab.camera

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import ps.ame.honeylab.core.image.GrayImage

data class FrameSet(val frames: List<GrayImage>, val timesS: DoubleArray, val preview: Bitmap?, val sourceFps: Double?)

/** Extracts evenly spaced frames (with true timestamps) from a recorded video — slow-motion videos are supported. */
object VideoFrames {
    fun extract(context: Context, uri: Uri, maxFrames: Int = 120, maxSide: Int = 360, startS: Double = 0.0, endS: Double? = null): FrameSet {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            val durMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val count = if (Build.VERSION.SDK_INT >= 28) r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull() else null
            val captureFps = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)?.toDoubleOrNull()
            val durS = durMs / 1000.0
            val t1 = (endS ?: durS).coerceAtMost(durS); val t0 = startS.coerceIn(0.0, t1)
            val frames = ArrayList<GrayImage>(); val times = ArrayList<Double>()
            var preview: Bitmap? = null
            if (count != null && count > 1 && Build.VERSION.SDK_INT >= 28) {
                val fps = count / durS.coerceAtLeast(1e-3)
                val i0 = (t0 * fps).toInt(); val i1 = (t1 * fps).toInt().coerceAtMost(count - 1)
                val step = ((i1 - i0) / maxFrames).coerceAtLeast(1)
                var i = i0
                while (i <= i1) {
                    val b = r.getFrameAtIndex(i) ?: break
                    if (preview == null) preview = b.copy(Bitmap.Config.ARGB_8888, false)
                    frames += toGray(b, maxSide); times += i / fps
                    i += step
                }
            } else {
                val n = maxFrames.coerceAtLeast(2)
                for (k in 0 until n) {
                    val t = t0 + (t1 - t0) * k / (n - 1)
                    val b = r.getFrameAtTime((t * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST) ?: continue
                    if (preview == null) preview = b.copy(Bitmap.Config.ARGB_8888, false)
                    frames += toGray(b, maxSide); times += t
                }
            }
            // Slow-motion files play back slower than real time: rescale timestamps to real time
            val playbackFps = count?.let { it / durS.coerceAtLeast(1e-3) }
            val factor = if (captureFps != null && playbackFps != null && captureFps > playbackFps * 1.5) playbackFps / captureFps else 1.0
            return FrameSet(frames, times.map { it * factor }.toDoubleArray(), preview, captureFps)
        } finally { r.release() }
    }

    private fun toGray(b: Bitmap, maxSide: Int): GrayImage {
        val s = maxSide.toFloat() / maxOf(b.width, b.height)
        val bm = if (s < 1f) Bitmap.createScaledBitmap(b, (b.width * s).toInt(), (b.height * s).toInt(), true) else b
        val px = IntArray(bm.width * bm.height)
        bm.getPixels(px, 0, bm.width, 0, 0, bm.width, bm.height)
        return GrayImage(bm.width, bm.height, FloatArray(px.size) { val p = px[it]; 0.299f * ((p shr 16) and 0xFF) + 0.587f * ((p shr 8) and 0xFF) + 0.114f * (p and 0xFF) })
    }
}
