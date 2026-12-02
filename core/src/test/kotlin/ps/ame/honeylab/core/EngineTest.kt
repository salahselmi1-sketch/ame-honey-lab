package ps.ame.honeylab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ps.ame.honeylab.core.common.Issue
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.common.blocking
import ps.ame.honeylab.core.inference.DefaultRules
import ps.ame.honeylab.core.inference.InferenceContext
import ps.ame.honeylab.core.inference.InferenceEngine
import ps.ame.honeylab.core.inference.ReferencePopulation
import ps.ame.honeylab.core.inference.TestKind
import ps.ame.honeylab.core.ml.ModelRegistry
import ps.ame.honeylab.core.ml.ModelStatus
import ps.ame.honeylab.core.ml.ModelVersion
import ps.ame.honeylab.core.ml.NearestCentroidClassifier
import ps.ame.honeylab.core.ml.SampleReview
import ps.ame.honeylab.core.ml.TrainingSample
import ps.ame.honeylab.core.quality.QualityScorer
import ps.ame.honeylab.core.quality.SuspicionClass
import ps.ame.honeylab.core.session.InspectionSession
import ps.ame.honeylab.core.session.SessionState
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.StandardsSeed

private fun m(p: Parameter, v: Double, prov: Provenance = Provenance.ENTERED, unc: Double? = null, method: String = "x") =
    Measurement(p, v, p.defaultUnit, prov, unc, method)

class EngineTest {
    private val engine = InferenceEngine()
    private fun ctx(ms: List<Measurement>, scopes: Set<HoneyScope> = setOf(HoneyScope.BLOSSOM), refs: List<ReferencePopulation> = emptyList()) =
        InferenceContext(ms, scopes, StandardsSeed.limits, DefaultRules.rules, refs)

    @Test fun mostSpecificLimit() {
        val citrus = StandardsSeed.applicable(StandardsSeed.limits, setOf(HoneyScope.BLOSSOM, HoneyScope.SUCROSE_EXCEPTION_10), Parameter.SUCROSE)
        assertEquals(10.0, citrus.single().value, 1e-9)
        val general = StandardsSeed.applicable(StandardsSeed.limits, setOf(HoneyScope.BLOSSOM), Parameter.SUCROSE)
        assertEquals(5.0, general.single().value, 1e-9)
        assertTrue(StandardsSeed.limits.none { it.verified }) // shipped unverified on purpose
    }

    @Test fun moistureAboveLimitAlerts() {
        val r = engine.run(ctx(listOf(m(Parameter.MOISTURE, 21.0))))
        assertTrue(r.findings.any { it.ruleId == "moisture_limit_fail" })
        assertTrue(r.findings.any { it.ruleId == "moisture_fermentation_risk" })
        val ok = engine.run(ctx(listOf(m(Parameter.MOISTURE, 17.0))))
        assertTrue(ok.findings.none { it.ruleId == "moisture_limit_fail" })
    }

    @Test fun estimatedValuesNeverTriggerThresholdRules() {
        val r = engine.run(ctx(listOf(m(Parameter.MOISTURE_ESTIMATED, 22.0, Provenance.ESTIMATED))))
        assertTrue(r.findings.none { it.ruleId == "moisture_limit_fail" })
        assertTrue(r.findings.any { it.ruleId == "moisture_only_estimated" })
        assertEquals(TestKind.MOISTURE_REFRACTOMETER, r.findings.first { it.ruleId == "moisture_only_estimated" }.suggestTest)
    }

    @Test fun disabledRuleIsIgnored() {
        val rules = DefaultRules.rules.map { if (it.id == "moisture_limit_fail") it.copy(enabled = false) else it }
        val r = engine.run(InferenceContext(listOf(m(Parameter.MOISTURE, 21.0)), setOf(HoneyScope.BLOSSOM), StandardsSeed.limits, rules))
        assertTrue(r.findings.none { it.ruleId == "moisture_limit_fail" })
    }

    @Test fun contradictionDetected() {
        val r = engine.run(ctx(listOf(
            m(Parameter.MOISTURE, 17.0, Provenance.ENTERED, 0.2, "refractometer"),
            m(Parameter.MOISTURE, 19.0, Provenance.MEASURED, 0.4, "camera_scale"),
        )))
        assertTrue(r.findings.any { it.ruleId.startsWith("builtin_contradiction") })
    }

    @Test fun anomalyAgainstDocumentedSamples() {
        val refs = listOf(ReferencePopulation(Parameter.DENSITY, doubleArrayOf(1.420, 1.422, 1.418, 1.421, 1.419, 1.420)))
        val r = engine.run(ctx(listOf(m(Parameter.DENSITY, 1.380, Provenance.MEASURED)), refs = refs))
        assertTrue(r.findings.any { it.ruleId == "builtin_anomaly_density" })
        // fewer than 5 references → no anomaly claim
        val r2 = engine.run(ctx(listOf(m(Parameter.DENSITY, 1.380, Provenance.MEASURED)), refs = listOf(ReferencePopulation(Parameter.DENSITY, doubleArrayOf(1.42, 1.42)))))
        assertTrue(r2.findings.none { it.ruleId.startsWith("builtin_anomaly") })
    }

    @Test fun missingTestsAndNextSuggestion() {
        val r = engine.run(ctx(emptyList()))
        assertEquals(TestKind.entries.size, r.missing.size)
        assertFalse(r.sufficient)
        // Moisture unlocks the most rules and is required for a conclusion → highest information value per cost
        assertEquals(TestKind.MOISTURE_REFRACTOMETER, r.nextTest)
        assertEquals(TestKind.entries.size, r.recommendations.size)
    }

    @Test fun qualityDoesNotTreatMissingAsPass() {
        val ms = listOf(m(Parameter.MOISTURE, 17.0))
        val rep = engine.run(ctx(ms))
        val q = QualityScorer.score(ms, rep)
        assertNull(q.internalIndex) // completeness too low
        assertNull(q.axes.first { it.axis == ps.ame.honeylab.core.inference.QualityAxis.CHEMISTRY }.score)
        assertEquals(100, q.axes.first { it.axis == ps.ame.honeylab.core.inference.QualityAxis.MOISTURE }.score)
        assertEquals(SuspicionClass.INSUFFICIENT_DATA, q.suspicion)
        assertFalse(q.authenticityProven)
    }

    @Test fun suspicionClasses() {
        val base = listOf(m(Parameter.MOISTURE, 17.0), m(Parameter.DENSITY, 1.42, Provenance.MEASURED, method = "pycnometer"))
        assertEquals(SuspicionClass.NO_UNUSUAL_INDICATORS, QualityScorer.score(base, engine.run(ctx(base))).suspicion)
        val sucrose = base + m(Parameter.SUCROSE, 8.0)
        assertEquals(SuspicionClass.LAB_TEST_RECOMMENDED, QualityScorer.score(sucrose, engine.run(ctx(sucrose))).suspicion)
        val lab = base + m(Parameter.SUGAR_ADULTERATION_TEST, 0.0)
        val q = QualityScorer.score(lab, engine.run(ctx(lab)))
        assertEquals(SuspicionClass.LAB_DOCUMENTED, q.suspicion)
        assertTrue(q.authenticityProven)
    }

    @Test fun sessionPauseResumeContinuesFromSavedStage() {
        val s = InspectionSession.new("s1", 1, listOf("prepare", "reference", "sample", "analyze"))
        s.start()
        s.completeStage("ok"); s.completeStage("ref.jpg")
        assertEquals("sample", s.currentStage)
        s.reportIssue(blocking("too_dark"))
        assertEquals(SessionState.ERROR, s.snapshot.state)
        assertFalse(s.resume { listOf(blocking("too_dark")) }) // not fixed
        assertEquals(SessionState.ERROR, s.snapshot.state)
        assertTrue(s.resume { emptyList<Issue>() })
        assertEquals("sample", s.currentStage) // did not restart
        assertEquals(2, s.snapshot.stageResults.size)
        s.completeStage("s.jpg"); s.completeStage("result")
        assertEquals(SessionState.AWAITING_APPROVAL, s.snapshot.state)
        s.redo("sample")
        assertEquals("sample", s.currentStage); assertEquals(2, s.snapshot.stageResults.size)
        s.completeStage("s2.jpg"); s.completeStage("result2")
        s.manualEdit("moisture", "17.2", "re-read refractometer")
        s.approve()
        assertEquals(SessionState.APPROVED, s.snapshot.state)
        assertTrue(s.snapshot.log.any { it.event == "manual_edit" })
    }

    @Test fun localTrainingUsesOnlyApprovedSamples() {
        val samples = ArrayList<TrainingSample>()
        var id = 0L
        repeat(6) { samples += TrainingSample(id++, doubleArrayOf(1.0 + it * 0.01, 5.0), "A", SampleReview.APPROVED) }
        repeat(6) { samples += TrainingSample(id++, doubleArrayOf(3.0 + it * 0.01, 1.0), "B", SampleReview.APPROVED) }
        repeat(20) { samples += TrainingSample(id++, doubleArrayOf(1.0, 5.0), "B", SampleReview.PENDING) } // poison, must be ignored
        val m = (NearestCentroidClassifier.train(samples) as LabResult.Ok).value
        assertEquals("A", m.predict(doubleArrayOf(1.02, 5.0)).first)
        val ev = (NearestCentroidClassifier.crossValidate(samples) as LabResult.Ok).value
        assertEquals(1.0, ev.accuracy, 1e-9)
        assertFalse(NearestCentroidClassifier.train(samples.take(3)).isOk)
    }

    @Test fun modelRegistryRequiresTestAndSupportsRollback() {
        val reg = ModelRegistry(emptyList())
        reg.register(ModelVersion("m1", "pollen", 1, "imported:a.tflite", "h1", ModelStatus.IMPORTED))
        try { reg.approve("m1"); throw AssertionError("should require test") } catch (e: IllegalStateException) { }
        reg.recordTest("m1", 0.9, 50, 0.8); reg.approve("m1")
        reg.register(ModelVersion("m2", "pollen", 2, "imported:b.tflite", "h2", ModelStatus.IMPORTED))
        reg.recordTest("m2", 0.95, 50, 0.8); reg.approve("m2")
        assertEquals("m2", reg.active("pollen")!!.id)
        assertTrue(reg.rollback("pollen"))
        assertEquals("m1", reg.active("pollen")!!.id)
        reg.register(ModelVersion("m3", "pollen", 3, "imported:c.tflite", "h3", ModelStatus.IMPORTED))
        reg.recordTest("m3", 0.5, 50, 0.8)
        assertEquals(ModelStatus.FAILED_TEST, reg.all.first { it.id == "m3" }.status)
    }
}
