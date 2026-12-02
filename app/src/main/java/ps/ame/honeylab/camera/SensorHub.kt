package ps.ame.honeylab.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import ps.ame.honeylab.core.motion.Inclination
import kotlin.math.sqrt

/** Live gravity / gyroscope / light readings. Missing sensors simply stay null (never faked). */
class SensorHub(context: Context, private val tiltOffsetDeg: Double = 0.0) : SensorEventListener {
    private val sm = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val _tilt = MutableStateFlow<Double?>(null)
    private val _gyro = MutableStateFlow<Double?>(null)
    private val _lux = MutableStateFlow<Double?>(null)
    val tilt: StateFlow<Double?> = _tilt
    val gyro: StateFlow<Double?> = _gyro
    val lux: StateFlow<Double?> = _lux
    private val history = ArrayDeque<Double>()

    val hasGravity get() = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) != null || sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null

    fun start() {
        val g = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        g?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_UI) }
        sm.getDefaultSensor(Sensor.TYPE_LIGHT)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() = sm.unregisterListener(this)

    /** Recent tilt samples for stability checks. */
    fun tiltSamples(): DoubleArray = synchronized(history) { history.toDoubleArray() }

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                val x = e.values[0].toDouble(); val y = e.values[1].toDouble(); val z = e.values[2].toDouble()
                if (x * x + y * y + z * z < 1e-6) return
                val t = Inclination.fromGravity(x, y, z).tiltFromHorizontalDeg - tiltOffsetDeg
                _tilt.value = t
                synchronized(history) { history.addLast(t); while (history.size > 30) history.removeFirst() }
            }
            Sensor.TYPE_GYROSCOPE -> {
                val x = e.values[0]; val y = e.values[1]; val z = e.values[2]
                _gyro.value = sqrt((x * x + y * y + z * z).toDouble())
            }
            Sensor.TYPE_LIGHT -> _lux.value = e.values[0].toDouble()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}

@Composable
fun rememberSensorHub(tiltOffsetDeg: Double = 0.0): SensorHub {
    val ctx = LocalContext.current
    val hub = remember { SensorHub(ctx.applicationContext, tiltOffsetDeg) }
    DisposableEffect(hub) { hub.start(); onDispose { hub.stop() } }
    return hub
}
