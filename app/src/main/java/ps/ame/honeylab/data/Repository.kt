package ps.ame.honeylab.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.honeydb.HoneyTypesSeed
import ps.ame.honeylab.core.inference.DefaultRules
import ps.ame.honeylab.core.inference.InferenceContext
import ps.ame.honeylab.core.inference.InferenceEngine
import ps.ame.honeylab.core.inference.InferenceReport
import ps.ame.honeylab.core.inference.ReferencePopulation
import ps.ame.honeylab.core.inference.Rule
import ps.ame.honeylab.core.quality.QualityReport
import ps.ame.honeylab.core.quality.QualityScorer
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.ReferenceLimit
import ps.ame.honeylab.core.standards.StandardsSeed
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Single entry point to persistence and to the AME Honey Intelligence Engine. */
class Repository(private val context: Context) {
    val dao: LabDao = LabDatabase.get(context).dao()
    private val engine = InferenceEngine()

    /** Seeds built-in rules, unverified reference limits and honey-type identities on first start (never overwrites edits). */
    suspend fun seedIfNeeded() {
        dao.insertRulesIfAbsent(DefaultRules.rules.map { RuleEntity(it.id, Codecs.ruleToJson(it).toString(), it.enabled, true) })
        dao.insertLimitsIfAbsent(StandardsSeed.limits.map { LimitEntity(it.id, Codecs.limitToJson(it).toString(), it.verified, it.enabled) })
        dao.insertHoneyTypesIfAbsent(HoneyTypesSeed.types.map {
            HoneyTypeEntity(it.id, it.nameEn, it.nameAr, it.botanicalSource, it.category.name, it.scopes.joinToString(",") { s -> s.name })
        })
    }

    suspend fun rules(): List<Rule> = dao.rulesOnce().mapNotNull { e ->
        runCatching { Codecs.ruleFromJson(JSONObject(e.json)).copy(enabled = e.enabled) }.getOrNull()
    }

    suspend fun limits(): List<ReferenceLimit> = dao.limitsOnce().mapNotNull { e ->
        runCatching { Codecs.limitFromJson(JSONObject(e.json)).copy(verified = e.verified, enabled = e.enabled) }.getOrNull()
    }

    suspend fun saveRule(r: Rule, reason: String) {
        val old = dao.rulesOnce().firstOrNull { it.id == r.id }
        dao.upsertRule(RuleEntity(r.id, Codecs.ruleToJson(r).toString(), r.enabled, r.builtIn))
        dao.log(ChangeLogEntity(entityType = "rule", entityId = r.id, field = "json", oldValue = old?.json, newValue = Codecs.ruleToJson(r).toString(), reason = reason))
    }

    suspend fun saveLimit(l: ReferenceLimit, reason: String) {
        val old = dao.limitsOnce().firstOrNull { it.id == l.id }
        dao.upsertLimit(LimitEntity(l.id, Codecs.limitToJson(l).toString(), l.verified, l.enabled))
        dao.log(ChangeLogEntity(entityType = "limit", entityId = l.id, field = "json", oldValue = old?.json, newValue = Codecs.limitToJson(l).toString(), reason = reason))
    }

    suspend fun newSampleCode(): String {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())
        val n = dao.samplesOnce().count { it.sampleCode.startsWith("S-$day") } + 1
        return "S-$day-%03d".format(Locale.US, n)
    }

    suspend fun saveSample(s: SampleEntity, reason: String = ""): Long {
        return if (s.id == 0L) {
            val code = s.sampleCode.ifBlank { newSampleCode() }
            dao.insertSample(s.copy(sampleCode = code))
        } else {
            val old = dao.sample(s.id)
            dao.updateSample(s.copy(updatedMs = System.currentTimeMillis()))
            if (old != null) logDiff(old, s, reason)
            s.id
        }
    }

    private suspend fun logDiff(a: SampleEntity, b: SampleEntity, reason: String) {
        fun fields(s: SampleEntity): List<Pair<String, Any?>> = listOf(
            "apiaryName" to s.apiaryName, "hiveNumber" to s.hiveNumber, "batchNumber" to s.batchNumber, "sampleCode" to s.sampleCode,
            "extractionDateMs" to s.extractionDateMs, "productionLocation" to s.productionLocation, "expectedFloralSource" to s.expectedFloralSource,
            "honeyTypeId" to s.honeyTypeId, "productionWeightKg" to s.productionWeightKg, "temperatureC" to s.temperatureC,
            "feedingStatus" to s.feedingStatus, "storageConditions" to s.storageConditions, "recheckDateMs" to s.recheckDateMs,
            "season" to s.season, "notes" to s.notes,
        )
        val fa = fields(a); val fb = fields(b)
        for (i in fa.indices) if (fa[i].second != fb[i].second) {
            dao.log(ChangeLogEntity(entityType = "sample", entityId = a.id.toString(), field = fa[i].first,
                oldValue = fa[i].second?.toString(), newValue = fb[i].second?.toString(), reason = reason))
        }
    }

    /** Stores a result as NOT approved; the user must approve it before it is used. */
    suspend fun addMeasurement(sampleId: Long, m: Measurement, sessionId: String? = null, instrument: String = "", note: String = "", calibrationId: Long? = null, approved: Boolean = false): Long =
        dao.insertMeasurement(
            MeasurementEntity(sampleId = sampleId, sessionId = sessionId, parameterKey = m.parameter.key, value = m.value, unit = m.unit,
                provenance = m.provenance.name, uncertainty = m.uncertainty, method = m.method, calibrated = m.calibrated,
                calibrationId = calibrationId, temperatureC = m.temperatureC, instrument = instrument, approved = approved, note = note,
                timestampMs = if (m.timestampMs > 0) m.timestampMs else System.currentTimeMillis())
        ).also { id -> dao.log(ChangeLogEntity(entityType = "measurement", entityId = id.toString(), field = m.parameter.key, oldValue = null, newValue = m.value.toString(), reason = "created")) }

    suspend fun setApproval(m: MeasurementEntity, approved: Boolean, reason: String) {
        dao.updateMeasurement(m.copy(approved = approved))
        dao.log(ChangeLogEntity(entityType = "measurement", entityId = m.id.toString(), field = "approved", oldValue = m.approved.toString(), newValue = approved.toString(), reason = reason))
    }

    suspend fun editMeasurement(m: MeasurementEntity, newValue: Double, reason: String) {
        require(reason.isNotBlank())
        dao.updateMeasurement(m.copy(value = newValue, note = (m.note + " [manual edit: $reason]").trim()))
        dao.log(ChangeLogEntity(entityType = "measurement", entityId = m.id.toString(), field = "value", oldValue = m.value.toString(), newValue = newValue.toString(), reason = reason))
    }

    suspend fun scopesOf(sample: SampleEntity): Set<HoneyScope> {
        val t = sample.honeyTypeId?.let { dao.honeyType(it) } ?: return setOf(HoneyScope.GENERAL)
        return t.scopesCsv.split(',').filter { it.isNotBlank() }.mapNotNull { runCatching { HoneyScope.valueOf(it) }.getOrNull() }.toSet() + HoneyScope.GENERAL
    }

    data class Evaluation(val sample: SampleEntity, val measurements: List<Measurement>, val inference: InferenceReport, val quality: QualityReport)

    /** Runs the inference engine and quality scorer on the APPROVED measurements of a sample. */
    suspend fun evaluate(sampleId: Long): Evaluation? {
        val s = dao.sample(sampleId) ?: return null
        val ms = dao.measurementsOnce(sampleId).filter { it.approved }.mapNotNull { Codecs.toCore(it) }
        val refs = s.honeyTypeId?.let { tid ->
            dao.referenceValuesOnce(tid).groupBy { it.parameterKey }.mapNotNull { (k, v) ->
                Parameter.fromKey(k)?.let { ReferencePopulation(it, v.map { r -> r.value }.toDoubleArray()) }
            }
        }.orEmpty()
        val ctx = InferenceContext(ms, scopesOf(s), limits(), rules(), refs)
        val rep = engine.run(ctx)
        return Evaluation(s, ms, rep, QualityScorer.score(ms, rep))
    }

    data class MultivariateCheck(val features: List<Parameter>, val result: ps.ame.honeylab.core.common.LabResult<ps.ame.honeylab.core.ai.AnomalyScore>)

    /**
     * Multivariate anomaly (Mahalanobis) of a sample against the OTHER documented samples of the same honey type,
     * using the features this sample actually has (moisture, density, colour L*, EC).
     */
    suspend fun multivariateCheck(sampleId: Long): MultivariateCheck? {
        val s = dao.sample(sampleId) ?: return null
        val type = s.honeyTypeId ?: return null
        val candidates = listOf(Parameter.MOISTURE, Parameter.DENSITY, Parameter.COLOR_L, Parameter.ELECTRICAL_CONDUCTIVITY)
        fun latest(ms: List<MeasurementEntity>, p: Parameter) = ms.filter { it.approved && it.parameterKey == p.key }.maxByOrNull { it.timestampMs }?.value
        val mine = dao.measurementsOnce(sampleId)
        val feats = candidates.filter { latest(mine, it) != null }
        if (feats.size < 2) return MultivariateCheck(feats, ps.ame.honeylab.core.common.LabResult.Refused(ps.ame.honeylab.core.common.blocking("feature_mismatch")))
        val rows = dao.samplesOnce().filter { it.id != sampleId && it.honeyTypeId == type }.mapNotNull { o ->
            val ms = dao.measurementsOnce(o.id)
            val v = feats.map { latest(ms, it) }
            if (v.any { it == null }) null else v.map { it!! }.toDoubleArray()
        }
        val x = feats.map { latest(mine, it)!! }.toDoubleArray()
        val res = when (val m = ps.ame.honeylab.core.ai.MultivariateAnomaly.fit(rows)) {
            is ps.ame.honeylab.core.common.LabResult.Ok -> ps.ame.honeylab.core.common.LabResult.Ok(m.value.score(x))
            is ps.ame.honeylab.core.common.LabResult.Refused -> m
        }
        return MultivariateCheck(feats, res)
    }

    fun mediaDir(): File = File(context.filesDir, "media").apply { mkdirs() }
    fun exportDir(): File = File(context.cacheDir, "exports").apply { mkdirs() }

    /** Full JSON export of user data (samples, measurements, rules, limits, types, references, training data). */
    suspend fun exportAllJson(): JSONObject = JSONObject().apply {
        put("format", "ame-honey-lab/1")
        put("exportedMs", System.currentTimeMillis())
        put("samples", JSONArray().apply { dao.samplesOnce().forEach { s -> put(JSONObject().put("id", s.id).put("code", s.sampleCode).put("apiary", s.apiaryName).put("hive", s.hiveNumber).put("batch", s.batchNumber).put("type", s.honeyTypeId ?: JSONObject.NULL).put("season", s.season).put("location", s.productionLocation)) } })
        put("measurements", JSONArray().apply { dao.allApprovedMeasurements().forEach { put(Codecs.measurementToJson(it)) } })
        put("rules", JSONArray().apply { dao.rulesOnce().forEach { put(JSONObject(it.json)) } })
        put("limits", JSONArray().apply { dao.limitsOnce().forEach { put(JSONObject(it.json).put("verified", it.verified)) } })
        put("training", JSONArray().apply { dao.allTrainingSamples().forEach { t -> put(JSONObject().put("task", t.task).put("features", t.featuresCsv).put("names", t.featureNamesCsv).put("label", t.label).put("review", t.review).put("evidence", t.labEvidence)) } })
    }
}
