package ps.ame.honeylab.data

import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.core.color.ColorCalibration
import ps.ame.honeylab.core.color.PfundEstimator
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.spectral.WavelengthCalibration
import ps.ame.honeylab.core.stats.LinearFit
import ps.ame.honeylab.core.viscosity.BubbleRise
import ps.ame.honeylab.core.viscosity.InclineFlow

/** Calibration kinds handled by the calibration centre. */
object CalKind {
    const val COLOR = "COLOR"
    const val SCALE_MM = "SCALE_MM"          // macro photos: mm per pixel
    const val SCALE_UM = "SCALE_UM"          // microscope: µm per pixel
    const val WAVELENGTH = "WAVELENGTH"
    const val BUBBLE = "BUBBLE"
    const val INCLINE_REF = "INCLINE_REF"
    const val PFUND = "PFUND"
    const val TILT = "TILT"
    const val LIGHT = "LIGHT"
    const val EXTERNAL = "EXTERNAL_DEVICE"
    const val REFRACTO_SCALE = "REFRACTO_SCALE"
    val all = listOf(COLOR, SCALE_MM, SCALE_UM, WAVELENGTH, BUBBLE, INCLINE_REF, PFUND, TILT, LIGHT, EXTERNAL, REFRACTO_SCALE)
}

/** Reads only VALID (non-expired, active) calibrations: quantitative methods are refused without one. */
class CalibrationStore(private val dao: LabDao) {
    suspend fun valid(kind: String): CalibrationEntity? = dao.latestCalibration(kind)?.takeIf { it.validUntilMs > System.currentTimeMillis() }

    suspend fun color(): Pair<ColorCalibration, Long>? = valid(CalKind.COLOR)?.let { e ->
        val o = JSONObject(e.dataJson); val m = o.getJSONArray("m")
        val mat = Array(3) { r -> val row = m.getJSONArray(r); DoubleArray(4) { row.getDouble(it) } }
        ColorCalibration.fromMatrix(mat, o.optDouble("residual", 0.0), o.optInt("n", 0)) to e.id
    }

    suspend fun mmPerPixel(): Pair<Double, Long>? = valid(CalKind.SCALE_MM)?.let { JSONObject(it.dataJson).getDouble("mmPerPx") to it.id }
    suspend fun umPerPixel(): Pair<Double, Long>? = valid(CalKind.SCALE_UM)?.let { JSONObject(it.dataJson).getDouble("umPerPx") to it.id }

    suspend fun wavelength(): Pair<WavelengthCalibration, Long>? = valid(CalKind.WAVELENGTH)?.let { e ->
        val o = JSONObject(e.dataJson); val c = o.getJSONArray("coef")
        WavelengthCalibration.restore(DoubleArray(c.length()) { c.getDouble(it) }, o.optInt("lines", 0)) to e.id
    }

    suspend fun bubble(): Pair<BubbleRise.Calibration, Long>? = valid(CalKind.BUBBLE)?.let { e ->
        val o = JSONObject(e.dataJson)
        BubbleRise.Calibration(o.getDouble("k"), o.getDouble("d"), o.getDouble("D"), o.getDouble("T")) to e.id
    }

    suspend fun inclineReference(): Triple<InclineFlow.Run, Double?, Long>? = valid(CalKind.INCLINE_REF)?.let { e ->
        val o = JSONObject(e.dataJson)
        Triple(InclineFlow.Run(o.getDouble("v"), o.getDouble("angle"), o.getDouble("vol"), o.getDouble("rho"), o.getDouble("T")),
            if (o.isNull("eta")) null else o.getDouble("eta"), e.id)
    }

    suspend fun pfund(): LinearFit? = valid(CalKind.PFUND)?.let { e ->
        val o = JSONObject(e.dataJson)
        val f = o.getJSONArray("feature"); val p = o.getJSONArray("pfund")
        (PfundEstimator.buildCurve(DoubleArray(f.length()) { f.getDouble(it) }, DoubleArray(p.length()) { p.getDouble(it) }) as? LabResult.Ok)?.value
    }

    suspend fun refractometerScale(): JSONObject? = valid(CalKind.REFRACTO_SCALE)?.let { JSONObject(it.dataJson) }

    suspend fun save(kind: String, name: String, data: JSONObject, validDays: Int, residual: Double? = null, notes: String = ""): Long {
        // previous calibrations of the same kind are kept for traceability but deactivated
        for (c in dao.calibrationsOf(kind)) if (c.active) dao.updateCalibration(c.copy(active = false))
        return dao.insertCalibration(CalibrationEntity(kind = kind, name = name, dataJson = data.toString(), residual = residual,
            validUntilMs = System.currentTimeMillis() + validDays * 86_400_000L, notes = notes))
    }

    companion object {
        fun matrixJson(m: Array<DoubleArray>, residual: Double, n: Int) =
            JSONObject().put("m", JSONArray().apply { m.forEach { put(JSONArray(it.toList())) } }).put("residual", residual).put("n", n)
    }
}
