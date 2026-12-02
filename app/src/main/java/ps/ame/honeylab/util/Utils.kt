package ps.ame.honeylab.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.image.ArgbImage
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.Locale

object Images {
    /** Decodes an image with subsampling so the longer side is ≤ maxSide, honouring EXIF rotation. */
    fun load(context: Context, uri: Uri, maxSide: Int = 1600): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        if (opts.outWidth <= 0) return null
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > maxSide * 2) sample *= 2
        val bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
        } ?: return null
        val rot = context.contentResolver.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
            }
        } ?: 0f
        var out = bmp
        if (rot != 0f) out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot) }, true)
        val scale = maxSide.toFloat() / maxOf(out.width, out.height)
        if (scale < 1f) out = Bitmap.createScaledBitmap(out, (out.width * scale).toInt(), (out.height * scale).toInt(), true)
        return out
    }

    fun loadFile(path: String, maxSide: Int = 1600): Bitmap? {
        val f = File(path); if (!f.exists()) return null
        return load0(f, maxSide)
    }

    private fun load0(f: File, maxSide: Int): Bitmap? {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.absolutePath, opts)
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > maxSide * 2) sample *= 2
        return BitmapFactory.decodeFile(f.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    fun toArgb(b: Bitmap): ArgbImage {
        val src = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false)
        val px = IntArray(src.width * src.height)
        src.getPixels(px, 0, src.width, 0, 0, src.width, src.height)
        return ArgbImage(src.width, src.height, px)
    }

    fun save(b: Bitmap, dir: File, prefix: String): File {
        dir.mkdirs()
        val f = File(dir, "${prefix}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(f).use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        return f
    }
}

object Num {
    private val arabicDigits = "٠١٢٣٤٥٦٧٨٩"
    private val persianDigits = "۰۱۲۳۴۵۶۷۸۹"

    /** Parses numbers typed with Latin or Arabic-Indic digits and either '.', '٫' or ',' as decimal separator. */
    fun parse(s: String): Double? {
        val sb = StringBuilder()
        for (c in s.trim()) {
            val a = arabicDigits.indexOf(c); val p = persianDigits.indexOf(c)
            when {
                a >= 0 -> sb.append(('0' + a)); p >= 0 -> sb.append(('0' + p))
                c == '٫' || c == ',' -> sb.append('.')
                c == '−' || c == '–' -> sb.append('-')
                c == '٬' || c == ' ' -> {}
                else -> sb.append(c)
            }
        }
        return sb.toString().toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun fmt(v: Double?, digits: Int = 2): String = if (v == null || !v.isFinite()) "—" else String.format(Locale.US, "%.${digits}f", v)
}

/** Localised text for core Issue codes (strings: issue_<code>). */
object IssueText {
    fun of(context: Context, issue: Issue): String {
        val id = context.resources.getIdentifier("issue_${issue.code}", "string", context.packageName)
        return if (id != 0) runCatching { context.getString(id, *issue.args.toTypedArray()) }.getOrElse { context.getString(id) }
        else issue.code.replace('_', ' ') + if (issue.args.isNotEmpty()) " (${issue.args.joinToString()})" else ""
    }
}

/** Bilingual inline text for content-heavy data (guides, formulas). */
data class Bi(val en: String, val ar: String) {
    fun get(lang: String) = if (lang == AppLanguage.AR) ar else en
}

object Files {
    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins -> val buf = ByteArray(8192); while (true) { val n = ins.read(buf); if (n < 0) break; md.update(buf, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun copyUriTo(context: Context, uri: Uri, dest: File): File {
        dest.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)!!.use { i -> FileOutputStream(dest).use { o -> i.copyTo(o) } }
        return dest
    }
}
