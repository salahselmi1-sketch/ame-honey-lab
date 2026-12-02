package ps.ame.honeylab.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ps.ame.honeylab.core.ai.Fusion
import ps.ame.honeylab.core.ai.GaussianNaiveBayes
import ps.ame.honeylab.core.ai.HoneyAssistant
import ps.ame.honeylab.core.ai.HoneyKnowledge
import ps.ame.honeylab.core.ai.InputDist
import ps.ame.honeylab.core.ai.KalmanTilt
import ps.ame.honeylab.core.ai.MonteCarlo
import ps.ame.honeylab.core.ai.MultivariateAnomaly
import ps.ame.honeylab.core.ai.ReplyKind
import ps.ame.honeylab.core.ai.SampleFacts
import ps.ame.honeylab.core.ai.SmartVision
import ps.ame.honeylab.core.ai.TextNorm
import ps.ame.honeylab.core.common.LabResult
import ps.ame.honeylab.core.common.Measurement
import ps.ame.honeylab.core.common.Parameter
import ps.ame.honeylab.core.common.Provenance
import ps.ame.honeylab.core.common.Units
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.inference.DefaultRules
import ps.ame.honeylab.core.inference.InferenceContext
import ps.ame.honeylab.core.inference.InferenceEngine
import ps.ame.honeylab.core.ml.SampleReview
import ps.ame.honeylab.core.ml.TrainingSample
import ps.ame.honeylab.core.quality.QualityScorer
import ps.ame.honeylab.core.standards.HoneyScope
import ps.ame.honeylab.core.standards.StandardsSeed
import ps.ame.honeylab.core.stats.Distributions
import ps.ame.honeylab.core.viscosity.FallingBall
import kotlin.math.abs
import kotlin.random.Random

class AiTest {

    @Test fun chiSquareAndGamma() {
        assertEquals(0.95, Distributions.chiSquareCdf(3.841459, 1), 1e-5)
        assertEquals(0.95, Distributions.chiSquareCdf(5.991465, 2), 1e-5)
        assertEquals(0.05, Distributions.chiSquareSf(11.0705, 5), 1e-4)
        assertEquals(Math.log(24.0), Distributions.lnGamma(5.0), 1e-9)
    }

    private fun samples(seed: Int, nPer: Int = 15): List<TrainingSample> {
        val rnd = Random(seed); var id = 0L
        val out = ArrayList<TrainingSample>()
        // two well-separated honey types (L*, density)
        repeat(nPer) { out += TrainingSample(id++, doubleArrayOf(80 + Distributions.gaussian(rnd), 1.41 + 0.004 * Distributions.gaussian(rnd)), "citrus", SampleReview.APPROVED) }
        repeat(nPer) { out += TrainingSample(id++, doubleArrayOf(45 + Distributions.gaussian(rnd), 1.43 + 0.004 * Distributions.gaussian(rnd)), "thyme", SampleReview.APPROVED) }
        return out
    }

    @Test fun naiveBayesPredictsWithProbabilitiesAndAbstains() {
        val m = (GaussianNaiveBayes.train(samples(1)) as LabResult.Ok).value
        val p = m.predict(doubleArrayOf(79.5, 1.411))
        assertEquals("citrus", p.label)
        assertTrue(p.probabilities[0].second > 0.99)
        assertEquals(1.0, p.probabilities.sumOf { it.second }, 1e-9)
        // halfway between classes → low confidence → abstain
        val mid = m.predict(doubleArrayOf(62.5, 1.42))
        assertTrue(mid.abstained)
        // unlike anything seen → out of distribution → abstain
        val ood = m.predict(doubleArrayOf(20.0, 1.30))
        assertTrue(ood.abstained); assertEquals("out_of_distribution", ood.abstainReason)
        // unapproved samples ignored, too few per class refused
        assertFalse(GaussianNaiveBayes.train(samples(1).map { it.copy(review = SampleReview.PENDING) }).isOk)
        assertFalse(GaussianNaiveBayes.train(samples(1, nPer = 3)).isOk)
    }

    @Test fun naiveBayesValidation() {
        val v = (GaussianNaiveBayes.validate(samples(2)) as LabResult.Ok).value
        assertEquals(30, v.n)
        assertTrue(v.selectiveAccuracy >= 0.99)
        assertTrue(v.coverage > 0.8)
        assertTrue(v.brier < 0.05)
    }

    @Test fun mahalanobisAnomaly() {
        val rnd = Random(3)
        val rows = List(40) { doubleArrayOf(17.5 + 0.5 * Distributions.gaussian(rnd), 1.42 + 0.004 * Distributions.gaussian(rnd)) }
        val a = (MultivariateAnomaly.fit(rows) as LabResult.Ok).value
        assertFalse(a.score(doubleArrayOf(17.6, 1.421)).anomalous)
        val s = a.score(doubleArrayOf(21.0, 1.395))
        assertTrue(s.anomalous)
        assertEquals(0, s.contributions.first().first) // moisture contributes most
        assertFalse(MultivariateAnomaly.fit(rows.take(5)).isOk)
    }

    @Test fun monteCarloMatchesAnalyticValue() {
        val eta = 10.0; val d = 3.0; val rs = 7.8; val rf = 1.42; val tube = 30.0
        val vInf = (rs - rf) * 1000 * Units.G * Math.pow(d / 1000, 2.0) / (18 * eta) * 1000
        val v = vInf * FallingBall.faxen(d / tube)
        val r = (MonteCarlo.fallingBall(InputDist("d", d, 0.005), InputDist("rs", rs, 0.01), InputDist("rf", rf, 0.005), InputDist("D", tube, 0.05), InputDist("v", v, v * 0.01)) as LabResult.Ok).value
        assertEquals(eta, r.mean, 0.05)
        assertTrue(r.sd > 0.05 && r.sd < 0.3) // ≈1 % velocity + 0.33 % diameter²
        assertTrue(r.p025 < eta && r.p975 > eta)
        val dens = (MonteCarlo.density(InputDist("e", 50.0, 0.01), InputDist("f", 192.0, 0.01), InputDist("v", 100.0, 0.05)) as LabResult.Ok).value
        assertEquals(1.42, dens.mean, 0.001)
    }

    @Test fun inverseVarianceFusion() {
        val f = (Fusion.inverseVariance(doubleArrayOf(17.0, 17.4), doubleArrayOf(0.1, 0.2)) as LabResult.Ok).value
        assertEquals(17.08, f.value, 1e-9)
        assertTrue(f.consistent)
        val bad = (Fusion.inverseVariance(doubleArrayOf(17.0, 19.0), doubleArrayOf(0.1, 0.1)) as LabResult.Ok).value
        assertFalse(bad.consistent)
    }

    @Test fun kalmanTiltRejectsNoiseAndBias() {
        val k = KalmanTilt(); val rnd = Random(5)
        var est = 0.0
        val truth = 30.0
        for (i in 0 until 2000) {
            val gyro = 0.5 + 0.05 * Distributions.gaussian(rnd) // pure bias, no real motion
            val acc = truth + 1.5 * Distributions.gaussian(rnd)
            est = k.update(gyro, acc, 0.01)
        }
        assertEquals(truth, est, 0.5)
        assertEquals(0.5, k.bias, 0.2)
    }

    @Test fun smartVisionFindsHoneyAndCard() {
        val w = 400; val h = 400
        val px = IntArray(w * h) { 0xFF404040.toInt() }                     // dark grey background
        for (y in 20 until 80) for (x in 150 until 250) px[y * w + x] = 0xFFF2F2F0.toInt()  // white card
        for (y in 150 until 350) for (x in 120 until 280) px[y * w + x] = 0xFFC88C28.toInt() // amber honey
        val d = SmartVision.detect(ArgbImage(w, h, px))
        assertNotNull(d.honey); assertNotNull(d.whiteCard)
        val hr = d.honey!!.roi
        assertTrue(hr.x >= 120 && hr.x + hr.w <= 280 && hr.y >= 150 && hr.y + hr.h <= 350)
        assertTrue(d.honey!!.confidence > 0.5)
        val g = d.whiteBalanceGains!!
        assertTrue(abs(g[0] - 1) < 0.02 && abs(g[2] - 1) < 0.02)
        assertNull(SmartVision.detect(ArgbImage(w, h, IntArray(w * h) { 0xFF404040.toInt() })).honey)
    }

    @Test fun arabicNormalisation() {
        assertEquals("رطوب", TextNorm.tokens("الرطوبة").single())
        assertEquals(TextNorm.tokens("التبلُّر"), TextNorm.tokens("التبلر"))
        assertTrue(TextNorm.tokens("Why does honey crystallize?").contains("crystallize"))
    }

    private fun facts(): SampleFacts {
        val ms = listOf(Measurement(Parameter.MOISTURE, 21.0, "%", Provenance.ENTERED, 0.2, "refractometer_direct"),
            Measurement(Parameter.DENSITY, 1.41, "g/mL", Provenance.MEASURED, 0.004, "gravimetric_volumetric"))
        val rep = InferenceEngine().run(InferenceContext(ms, setOf(HoneyScope.BLOSSOM), StandardsSeed.limits, DefaultRules.rules))
        return SampleFacts("S-1", ms, rep, QualityScorer.score(ms, rep), { it.key }, { it.name })
    }

    @Test fun assistantAnswersFromSampleData() {
        val a = HoneyAssistant(HoneyKnowledge.entries)
        val r = a.answer("ما هي رطوبة العينة؟", "ar", facts())
        assertEquals(ReplyKind.SAMPLE_DATA, r.kind)
        assertTrue(r.text.contains("21.000")); assertTrue(r.text.contains("يتجاوز"))
        val n = a.answer("What should I test next?", "en", facts())
        assertTrue(n.text.startsWith("Suggested tests"))
        val s = a.answer("هل العسل مغشوش؟", "ar", facts())
        assertTrue(s.text.contains("لا يمكن إثبات"))
    }

    @Test fun assistantRetrievesKnowledgeAndAdmitsIgnorance() {
        val a = HoneyAssistant(HoneyKnowledge.entries)
        val r = a.answer("لماذا يتبلور العسل؟", "ar", null)
        assertEquals(ReplyKind.KNOWLEDGE, r.kind); assertTrue(r.text.startsWith("التبلور"))
        val e = a.answer("What is HMF?", "en", null)
        assertTrue(e.text.startsWith("HMF"))
        val f = a.answer("Who won the football match yesterday?", "en", null)
        assertEquals(ReplyKind.FALLBACK, f.kind)
    }
}
