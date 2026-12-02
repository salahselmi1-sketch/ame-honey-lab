package ps.ame.honeylab.data

import ps.ame.honeylab.core.color.ColorAnalyzer
import ps.ame.honeylab.core.color.ColorCalibration
import ps.ame.honeylab.core.color.ColorStats
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.image.CrystallizationAnalyzer
import ps.ame.honeylab.core.image.CrystallizationResult
import ps.ame.honeylab.core.image.FermentationAnalyzer
import ps.ame.honeylab.core.image.FermentationIndicators
import ps.ame.honeylab.core.image.ImpurityDetector
import ps.ame.honeylab.core.image.ImpurityResult
import ps.ame.honeylab.core.image.Roi
import ps.ame.honeylab.core.image.TransparencyAnalyzer
import ps.ame.honeylab.core.image.TransparencyResult

/** Converts core analysis results into storable measurements with honest provenance. */
object VisualPipeline {
    fun colorMeasurements(s: ColorStats, now: Long = System.currentTimeMillis()): List<Measurement> {
        val prov = if (s.calibrated) Provenance.MEASURED else Provenance.RELATIVE_INDEX
        val method = if (s.calibrated) "camera_cielab_calibrated" else "camera_cielab_uncalibrated"
        return listOf(
            Measurement(Parameter.COLOR_L, s.meanLab.l, "", prov, null, method, s.calibrated, timestampMs = now),
            Measurement(Parameter.COLOR_A, s.meanLab.a, "", prov, null, method, s.calibrated, timestampMs = now),
            Measurement(Parameter.COLOR_B, s.meanLab.b, "", prov, null, method, s.calibrated, timestampMs = now),
        )
    }

    fun color(img: ArgbImage, roi: Roi?, cal: ColorCalibration?): LabResult<ColorStats> =
        ColorAnalyzer.analyze((if (roi != null) img.crop(roi) else img).pixels, cal)

    fun impurityMeasurements(r: ImpurityResult, now: Long = System.currentTimeMillis()) = listOf(
        Measurement(Parameter.IMPURITY_COUNT, r.objects.size.toDouble(), "count", Provenance.MEASURED, null, "camera_local_contrast", false, timestampMs = now),
        Measurement(Parameter.IMPURITY_AREA_FRACTION, r.areaFractionPercent, "%", Provenance.MEASURED, null, "camera_local_contrast", false, timestampMs = now),
    )

    fun impurities(img: ArgbImage, roi: Roi?, mmPerPx: Double?): LabResult<ImpurityResult> =
        ImpurityDetector.detect(if (roi != null) img.crop(roi) else img, mmPerPx)

    fun fermentationMeasurements(r: FermentationIndicators, now: Long = System.currentTimeMillis()) = listOf(
        Measurement(Parameter.BUBBLE_COUNT, r.bubbleCount.toDouble(), "count", Provenance.MEASURED, null, "camera_bright_blobs", false, timestampMs = now),
        Measurement(Parameter.FOAM_AREA_FRACTION, r.foamAreaPercentTopZone, "%", Provenance.MEASURED, null, "camera_top_texture", false, timestampMs = now),
        Measurement(Parameter.LAYER_COUNT, (r.layerBoundaries.size + 1).toDouble(), "count", Provenance.MEASURED, null, "camera_row_profile", false, timestampMs = now),
    )

    fun fermentation(img: ArgbImage, roi: Roi?, mmPerPx: Double?) = FermentationAnalyzer.analyze(if (roi != null) img.crop(roi) else img, mmPerPx)

    fun crystalMeasurements(r: CrystallizationResult, now: Long = System.currentTimeMillis()) = listOf(
        Measurement(Parameter.CRYSTAL_AREA_FRACTION, r.crystallizedAreaPercent, "%", Provenance.MEASURED, null, "camera_texture_${r.method}", false, timestampMs = now),
    )

    fun crystallization(img: ArgbImage, roi: Roi?, mmPerPx: Double?, liquid: Roi? = null, crystal: Roi? = null) =
        CrystallizationAnalyzer.analyze(if (roi != null) img.crop(roi) else img, mmPerPx, liquid, crystal)

    fun transparencyMeasurements(r: TransparencyResult, now: Long = System.currentTimeMillis()) = listOf(
        Measurement(Parameter.TRANSMITTANCE_REL, r.tGray, "", Provenance.RELATIVE_INDEX, null, "camera_vs_blank", false, timestampMs = now),
        Measurement(Parameter.TURBIDITY_INDEX, r.turbidityIndex, "", Provenance.RELATIVE_INDEX, null, "camera_local_std", false, timestampMs = now),
    )

    fun transparency(sample: ArgbImage, sampleRoi: Roi, blank: ArgbImage, blankRoi: Roi, dark: ArgbImage?) =
        TransparencyAnalyzer.analyze(sample.crop(sampleRoi), blank.crop(blankRoi), dark?.crop(blankRoi))
}
