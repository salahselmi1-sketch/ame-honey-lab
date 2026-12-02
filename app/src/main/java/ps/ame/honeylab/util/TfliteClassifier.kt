package ps.ame.honeylab.util

import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import ps.ame.honeylab.core.image.ArgbImage
import ps.ame.honeylab.core.microscopy.PollenClassifier
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Runs an image-classification model imported by the user (LiteRT / .tflite).
 * Expected: input [1, H, W, 3] (float32 in 0..1 or uint8 0..255), output [1, N] scores; labels supplied with the model.
 */
class TfliteClassifier(file: File, private val labels: List<String>, override val modelId: String) : PollenClassifier, AutoCloseable {
    private val interpreter = Interpreter(file, Interpreter.Options().setNumThreads(2))

    override fun classify(crop: ArgbImage): List<Pair<String, Float>> {
        val inT = interpreter.getInputTensor(0)
        val shape = inT.shape()
        require(shape.size == 4 && shape[3] == 3) { "unsupported input shape" }
        val h = shape[1]; val w = shape[2]
        val isFloat = inT.dataType() == DataType.FLOAT32
        val buf = ByteBuffer.allocateDirect(h * w * 3 * if (isFloat) 4 else 1).order(ByteOrder.nativeOrder())
        for (y in 0 until h) for (x in 0 until w) {
            val sx = (x * crop.width / w).coerceAtMost(crop.width - 1); val sy = (y * crop.height / h).coerceAtMost(crop.height - 1)
            val p = crop.pixels[sy * crop.width + sx]
            val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
            if (isFloat) { buf.putFloat(r / 255f); buf.putFloat(g / 255f); buf.putFloat(b / 255f) }
            else { buf.put(r.toByte()); buf.put(g.toByte()); buf.put(b.toByte()) }
        }
        buf.rewind()
        val outT = interpreter.getOutputTensor(0)
        val n = outT.shape().last()
        val scores = FloatArray(n)
        if (outT.dataType() == DataType.FLOAT32) {
            val out = Array(1) { FloatArray(n) }
            interpreter.run(buf, out); System.arraycopy(out[0], 0, scores, 0, n)
        } else {
            val out = Array(1) { ByteArray(n) }
            interpreter.run(buf, out); for (i in 0 until n) scores[i] = (out[0][i].toInt() and 0xFF) / 255f
        }
        return scores.mapIndexed { i, s -> (labels.getOrNull(i) ?: "class_$i") to s }.sortedByDescending { it.second }
    }

    override fun close() = interpreter.close()
}
