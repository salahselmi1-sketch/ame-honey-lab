package ps.ame.honeylab.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import ps.ame.honeylab.R
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.inference.TestKind
import ps.ame.honeylab.data.CalibrationEntity
import ps.ame.honeylab.data.MeasurementEntity
import ps.ame.honeylab.data.PhotoEntity
import ps.ame.honeylab.data.Repository
import ps.ame.honeylab.ui.components.resOf
import ps.ame.honeylab.ui.screens.fmtDate
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Images
import ps.ame.honeylab.util.Num
import ps.ame.honeylab.util.Qr
import java.io.File
import java.io.FileOutputStream

/**
 * "Digital inspection report" (never called a certified laboratory certificate).
 * Uses StaticLayout so Arabic text is shaped and laid out right-to-left correctly.
 */
class ReportGenerator(private val ctx: Context) {
    private val pageW = 595; private val pageH = 842; private val margin = 36f
    private val doc = PdfDocument()
    private var page: PdfDocument.Page? = null
    private var canvas: Canvas? = null
    private var y = margin
    private var pageNo = 0
    private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9.5f; color = Color.BLACK }
    private val bold = TextPaint(body).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 11f }
    private val title = TextPaint(body).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 16f; color = Color.rgb(0xB8, 0x74, 0x0E) }
    private val small = TextPaint(body).apply { textSize = 8f; color = Color.DKGRAY }

    private fun s(id: Int, vararg a: Any) = ctx.getString(id, *a)

    private fun newPage() {
        page?.let { finishPage(it) }
        pageNo++
        val p = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
        page = p; canvas = p.canvas; y = margin
    }

    private fun finishPage(p: PdfDocument.Page) {
        p.canvas.drawText("${s(R.string.report_title)} · ${pageNo}", margin, pageH - 16f, small)
        doc.finishPage(p)
    }

    private fun ensure(h: Float) { if (y + h > pageH - 40) newPage() }

    private fun text(t: String, paint: TextPaint = body, width: Float = pageW - 2 * margin, x: Float = margin) {
        val lay = StaticLayout.Builder.obtain(t, 0, t.length, paint, width.toInt()).setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
        ensure(lay.height.toFloat())
        canvas!!.save(); canvas!!.translate(x, y); lay.draw(canvas!!); canvas!!.restore()
        y += lay.height + 3f
    }

    private fun heading(t: String) { y += 6f; ensure(30f); text(t, bold); canvas!!.drawLine(margin, y, pageW - margin, y, Paint().apply { color = Color.rgb(0xD4, 0xA0, 0x17); strokeWidth = 1.5f }); y += 4f }

    private fun image(b: Bitmap, maxW: Float, maxH: Float, x: Float = margin): Float {
        val sc = minOf(maxW / b.width, maxH / b.height)
        val w = b.width * sc; val h = b.height * sc
        ensure(h)
        canvas!!.drawBitmap(b, null, RectF(x, y, x + w, y + h), null)
        return h
    }

    fun generate(e: Repository.Evaluation, all: List<MeasurementEntity>, photos: List<PhotoEntity>, calibrations: List<CalibrationEntity>, examiner: String, apiary: String, logoPath: String?, out: File): File {
        newPage()
        val ar = AppLanguage.current() == AppLanguage.AR
        // Header: logo + QR
        logoPath?.let { Images.loadFile(it, 300) }?.let { image(it, 80f, 60f) }
        val qr = Qr.bitmap(Qr.payload(e.sample), 240)
        canvas!!.drawBitmap(qr, null, RectF(pageW - margin - 70f, margin, pageW - margin, margin + 70f), null)
        y = margin + 74f
        text(s(R.string.report_title), title)
        text(s(R.string.report_disclaimer), small)
        text("$apiary · ${s(R.string.report_date)}: ${fmtDate(System.currentTimeMillis())} · ${s(R.string.examiner_name)}: ${examiner.ifBlank { "—" }}")

        heading(s(R.string.sample_data))
        val smp = e.sample
        for ((k, v) in listOf(R.string.sample_number to smp.sampleCode, R.string.hive_number to smp.hiveNumber, R.string.batch_number to smp.batchNumber,
            R.string.extraction_date to fmtDate(smp.extractionDateMs), R.string.production_location to smp.productionLocation,
            R.string.expected_floral_source to smp.expectedFloralSource, R.string.storage_conditions to smp.storageConditions, R.string.feeding_status to smp.feedingStatus))
            text("${s(k)}: ${v.ifBlank { "—" }}")

        photos.take(2).mapNotNull { Images.loadFile(it.path, 800) }.let { bs ->
            if (bs.isNotEmpty()) {
                heading(s(R.string.photos))
                var x = margin; var h = 0f
                for (b in bs) { h = maxOf(h, image(b, 250f, 180f, x)); x += 262f }
                y += h + 6f
            }
        }

        heading(s(R.string.measurements_results))
        val approved = all.filter { it.approved }
        if (approved.isEmpty()) text(s(R.string.no_measurements))
        for (m in approved.sortedBy { it.parameterKey }) {
            val label = resOf(ctx, "param_" + m.parameterKey, m.parameterKey)
            val prov = resOf(ctx, "prov_" + m.provenance.lowercase(), m.provenance)
            text("• $label: ${Num.fmt(m.value, 3)} ${m.unit}" + (m.uncertainty?.let { " ± ${Num.fmt(it, 3)}" } ?: "") +
                "  [$prov · ${m.method} · ${if (m.calibrated) s(R.string.calibrated) else s(R.string.not_calibrated)}" + (m.instrument.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "") + "]")
        }
        if (approved.any { it.provenance == Provenance.ESTIMATED.name }) text(s(R.string.estimated_note), small)

        heading(s(R.string.quality_axes))
        val q = e.quality
        ensure(q.axes.size * 14f + 10f)
        for (a in q.axes) {
            val name = resOf(ctx, "axis_" + a.axis.name.lowercase(), a.axis.name)
            canvas!!.drawText(name, margin, y + 10f, body)
            val x0 = margin + 140f; val w = 260f
            canvas!!.drawRect(x0, y + 2f, x0 + w, y + 11f, Paint().apply { color = Color.rgb(0xEE, 0xEE, 0xEE) })
            a.score?.let { sc -> canvas!!.drawRect(x0, y + 2f, x0 + w * sc / 100f, y + 11f, Paint().apply { color = Color.rgb(0xD4, 0xA0, 0x17) }) }
            canvas!!.drawText(a.score?.toString() ?: s(R.string.not_assessed), x0 + w + 8f, y + 10f, body)
            y += 14f
        }
        text("${s(R.string.internal_index)}: ${q.internalIndex?.toString() ?: s(R.string.not_computed)} / 100 · ${s(R.string.completeness)}: ${q.completenessPercent} % · ${s(R.string.reliability)}: ${q.reliabilityPercent} %")
        text(s(R.string.internal_index_note), small)
        text("${s(R.string.classification)}: ${resOf(ctx, "susp_" + q.suspicion.name.lowercase(), q.suspicion.name)}", bold)
        text(s(R.string.no_verdict_note), small)

        heading(s(R.string.findings_recommendations))
        if (e.inference.findings.isEmpty()) text(s(R.string.no_findings))
        for (f in e.inference.findings) {
            text("• " + (if (ar) f.titleAr else f.titleEn) + " — " + (if (ar) f.explanationAr else f.explanationEn))
            if (f.source.isNotBlank()) text("   ${s(R.string.source)}: ${f.source}", small)
        }
        e.inference.nextTest?.let { text("${s(R.string.next_test)}: ${resOf(ctx, "test_" + it.name.lowercase(), it.name)}") }

        heading(s(R.string.tests_not_performed))
        text(e.inference.missing.joinToString(" · ") { t: TestKind -> resOf(ctx, "test_" + t.name.lowercase(), t.name) }.ifBlank { "—" })

        heading(s(R.string.limit_checks))
        if (e.inference.limitChecks.isEmpty()) text("—")
        for (c in e.inference.limitChecks) text("• ${resOf(ctx, "param_" + c.limit.parameter.key, c.limit.parameter.key)} ${if (c.limit.op.name == "MAX") "≤" else "≥"} ${Num.fmt(c.limit.value, 2)} ${c.limit.unit} (${c.limit.source} ${c.limit.clause}${if (!c.limit.verified) ", " + s(R.string.unverified) else ""}): " +
            s(if (c.pass) R.string.within_limit else R.string.exceeds_limit))

        heading(s(R.string.calibration_status))
        val now = System.currentTimeMillis()
        val usedIds = approved.mapNotNull { it.calibrationId }.toSet()
        val relevant = calibrations.filter { it.id in usedIds || it.active }
        if (relevant.isEmpty()) text(s(R.string.no_calibrations))
        for (c in relevant) text("• ${resOf(ctx, "calkind_" + c.kind.lowercase(), c.kind)} · ${c.name} · ${fmtDate(c.createdMs)} → ${fmtDate(c.validUntilMs)} · " + s(if (c.validUntilMs > now) R.string.valid else R.string.expired_recalibrate))

        heading(s(R.string.accuracy_limits))
        text(s(R.string.accuracy_limits_text), small)
        heading(s(R.string.devices_used))
        text(approved.map { it.instrument.ifBlank { it.method } }.distinct().joinToString(" · ").ifBlank { "—" })

        y += 16f; ensure(40f)
        text("${s(R.string.examiner_name)}: ${examiner.ifBlank { "________________" }}      ${s(R.string.signature)}: ________________")
        page?.let { finishPage(it) }; page = null
        out.parentFile?.mkdirs()
        FileOutputStream(out).use { doc.writeTo(it) }
        doc.close()
        return out
    }
}
