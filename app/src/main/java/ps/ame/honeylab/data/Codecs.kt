package ps.ame.honeylab.data

import org.json.JSONArray
import org.json.JSONObject
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.inference.ActionType
import ps.ame.honeylab.core.inference.CondOp
import ps.ame.honeylab.core.inference.Condition
import ps.ame.honeylab.core.inference.FindingSeverity
import ps.ame.honeylab.core.inference.QualityAxis
import ps.ame.honeylab.core.inference.Rule
import ps.ame.honeylab.core.inference.SuspicionWeight
import ps.ame.honeylab.core.inference.TestKind
import ps.ame.honeylab.core.session.LogEntry
import ps.ame.honeylab.core.session.SessionSnapshot
import ps.ame.honeylab.core.session.SessionState
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.LimitOp
import ps.ame.honeylab.core.standards.ReferenceLimit

/** JSON (org.json, built into Android) codecs for rules, limits, sessions and measurements. */
object Codecs {

    fun ruleToJson(r: Rule): JSONObject = JSONObject().apply {
        put("id", r.id); put("nameEn", r.nameEn); put("nameAr", r.nameAr)
        put("conditions", JSONArray().apply {
            r.conditions.forEach { c ->
                put(JSONObject().put("param", c.parameter.key).put("op", c.op.name).put("value", c.value).put("param2", c.parameter2?.key ?: JSONObject.NULL))
            }
        })
        put("action", r.action.name); put("severity", r.severity.name)
        put("explanationEn", r.explanationEn); put("explanationAr", r.explanationAr)
        put("axis", r.axis?.name ?: JSONObject.NULL); put("penalty", r.penalty); put("suspicion", r.suspicion.name)
        put("suggestTest", r.suggestTest?.name ?: JSONObject.NULL); put("source", r.source)
        put("enabled", r.enabled); put("builtIn", r.builtIn); put("version", r.version)
    }

    fun ruleFromJson(o: JSONObject): Rule {
        val conds = o.getJSONArray("conditions").let { a ->
            (0 until a.length()).map { i ->
                val c = a.getJSONObject(i)
                Condition(
                    Parameter.fromKey(c.getString("param")) ?: error("unknown parameter ${c.getString("param")}"),
                    CondOp.valueOf(c.getString("op")), c.optDouble("value", 0.0),
                    if (c.isNull("param2")) null else Parameter.fromKey(c.getString("param2")),
                )
            }
        }
        return Rule(
            id = o.getString("id"), nameEn = o.getString("nameEn"), nameAr = o.getString("nameAr"), conditions = conds,
            action = ActionType.valueOf(o.getString("action")), severity = FindingSeverity.valueOf(o.getString("severity")),
            explanationEn = o.optString("explanationEn"), explanationAr = o.optString("explanationAr"),
            axis = if (o.isNull("axis")) null else QualityAxis.valueOf(o.getString("axis")),
            penalty = o.optInt("penalty", 0), suspicion = SuspicionWeight.valueOf(o.optString("suspicion", "NONE")),
            suggestTest = if (o.isNull("suggestTest")) null else TestKind.valueOf(o.getString("suggestTest")),
            source = o.optString("source"), enabled = o.optBoolean("enabled", true), builtIn = o.optBoolean("builtIn", false),
            version = o.optInt("version", 1),
        )
    }

    fun limitToJson(l: ReferenceLimit): JSONObject = JSONObject().apply {
        put("id", l.id); put("param", l.parameter.key); put("op", l.op.name); put("value", l.value); put("unit", l.unit)
        put("scope", l.scope.name); put("source", l.source); put("edition", l.edition); put("clause", l.clause)
        put("noteEn", l.noteEn); put("noteAr", l.noteAr); put("verified", l.verified); put("enabled", l.enabled)
    }

    fun limitFromJson(o: JSONObject) = ReferenceLimit(
        id = o.getString("id"), parameter = Parameter.fromKey(o.getString("param")) ?: error("unknown parameter"),
        op = LimitOp.valueOf(o.getString("op")), value = o.getDouble("value"), unit = o.optString("unit"),
        scope = HoneyScope.valueOf(o.getString("scope")), source = o.optString("source"), edition = o.optString("edition"),
        clause = o.optString("clause"), noteEn = o.optString("noteEn"), noteAr = o.optString("noteAr"),
        verified = o.optBoolean("verified", false), enabled = o.optBoolean("enabled", true),
    )

    fun snapshotToJson(s: SessionSnapshot): String = JSONObject().apply {
        put("id", s.id); put("sampleId", s.sampleId ?: JSONObject.NULL)
        put("stages", JSONArray(s.stages)); put("index", s.currentIndex); put("state", s.state.name)
        put("results", JSONObject(s.stageResults)); put("edits", JSONObject(s.manualEdits))
        put("error", s.pendingError?.let { JSONObject().put("code", it.code).put("sev", it.severity.name).put("args", JSONArray(it.args)) } ?: JSONObject.NULL)
        put("log", JSONArray().apply { s.log.forEach { put(JSONObject().put("t", it.timeMs).put("stage", it.stage).put("event", it.event).put("detail", it.detail)) } })
    }.toString()

    fun snapshotFromJson(json: String): SessionSnapshot {
        val o = JSONObject(json)
        fun map(j: JSONObject) = j.keys().asSequence().associateWith { j.getString(it) }
        val st = o.getJSONArray("stages").let { a -> (0 until a.length()).map { a.getString(it) } }
        val err = if (o.isNull("error")) null else o.getJSONObject("error").let { e ->
            val args = e.getJSONArray("args"); Issue(e.getString("code"), Issue.Severity.valueOf(e.getString("sev")), (0 until args.length()).map { args.getString(it) })
        }
        val log = o.getJSONArray("log").let { a -> (0 until a.length()).map { val e = a.getJSONObject(it); LogEntry(e.getLong("t"), e.getString("stage"), e.getString("event"), e.optString("detail")) } }
        return SessionSnapshot(o.getString("id"), if (o.isNull("sampleId")) null else o.getLong("sampleId"), st, o.getInt("index"),
            SessionState.valueOf(o.getString("state")), map(o.getJSONObject("results")), err, log, map(o.getJSONObject("edits")))
    }

    fun toCore(m: MeasurementEntity): Measurement? {
        val p = Parameter.fromKey(m.parameterKey) ?: return null
        return Measurement(p, m.value, m.unit, Provenance.valueOf(m.provenance), m.uncertainty, m.method, m.calibrated, m.temperatureC, m.timestampMs)
    }

    fun csv(d: DoubleArray) = d.joinToString(",")
    fun parseCsv(s: String): DoubleArray = if (s.isBlank()) DoubleArray(0) else s.split(',').map { it.trim().toDouble() }.toDoubleArray()

    fun measurementToJson(m: MeasurementEntity) = JSONObject().apply {
        put("id", m.id); put("sampleId", m.sampleId); put("parameter", m.parameterKey); put("value", m.value); put("unit", m.unit)
        put("provenance", m.provenance); put("uncertainty", m.uncertainty ?: JSONObject.NULL); put("method", m.method)
        put("calibrated", m.calibrated); put("temperatureC", m.temperatureC ?: JSONObject.NULL); put("instrument", m.instrument)
        put("approved", m.approved); put("note", m.note); put("timestampMs", m.timestampMs)
    }
}
