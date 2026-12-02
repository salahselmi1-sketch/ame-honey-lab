package ps.ame.honeylab.util

import android.content.Context
import android.content.res.Resources
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.security.MessageDigest

class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("ame_honey_lab", Context.MODE_PRIVATE)

    var firstRunDone: Boolean
        get() = sp.getBoolean("first_run_done", false)
        set(v) = sp.edit().putBoolean("first_run_done", v).apply()

    /** "system" | "light" | "dark" */
    var theme: String
        get() = sp.getString("theme", "system") ?: "system"
        set(v) = sp.edit().putString("theme", v).apply()

    var examinerName: String
        get() = sp.getString("examiner", "") ?: ""
        set(v) = sp.edit().putString("examiner", v).apply()

    var apiaryName: String
        get() = sp.getString("apiary", "منحل المدينة – غزة") ?: ""
        set(v) = sp.edit().putString("apiary", v).apply()

    var logoPath: String?
        get() = sp.getString("logo", null)
        set(v) = sp.edit().putString("logo", v).apply()

    var voiceGuidance: Boolean
        get() = sp.getBoolean("voice", true)
        set(v) = sp.edit().putBoolean("voice", v).apply()

    var calibrationValidityDays: Int
        get() = sp.getInt("cal_days", 30)
        set(v) = sp.edit().putInt("cal_days", v).apply()

    /** Mean tilt offset (deg) recorded on a reference level surface (angle calibration). */
    var tiltOffsetDeg: Float
        get() = sp.getFloat("tilt_offset", 0f)
        set(v) = sp.edit().putFloat("tilt_offset", v).apply()

    val adminPinSet: Boolean get() = sp.getString("admin_pin", null) != null

    fun setAdminPin(pin: String?) = sp.edit().putString("admin_pin", pin?.let { hash(it) }).apply()
    fun checkAdminPin(pin: String) = !adminPinSet || sp.getString("admin_pin", null) == hash(pin)

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(("ame-honey:" + s).toByteArray()).joinToString("") { "%02x".format(it) }
}

/** Per-app language: Arabic or English. Applied through AppCompat (works on Android 8+ and the Android 13 system picker). */
object AppLanguage {
    const val AR = "ar"
    const val EN = "en"

    /** The device language, mapped to the two supported languages. */
    fun deviceDefault(): String {
        val sys = Resources.getSystem().configuration.locales[0]
        return if (sys.language == AR) AR else EN
    }

    fun current(): String {
        val l = AppCompatDelegate.getApplicationLocales()
        return if (!l.isEmpty) (l[0]?.language ?: deviceDefault()).let { if (it == AR) AR else EN } else deviceDefault()
    }

    fun apply(tag: String) {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
    }
}
