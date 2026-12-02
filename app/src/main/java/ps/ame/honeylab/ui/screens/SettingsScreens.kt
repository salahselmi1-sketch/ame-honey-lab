package ps.ame.honeylab.ui.screens

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.usb.UsbManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ps.ame.honeylab.HoneyLabApp
import ps.ame.honeylab.LocalPrefs
import ps.ame.honeylab.LocalRepo
import ps.ame.honeylab.R
import ps.ame.honeylab.ui.components.ChipsRow
import ps.ame.honeylab.ui.components.KeyValue
import ps.ame.honeylab.ui.components.LabScaffold
import ps.ame.honeylab.ui.components.Note
import ps.ame.honeylab.ui.components.NumberField
import ps.ame.honeylab.ui.components.SectionCard
import ps.ame.honeylab.ui.components.TextInput
import ps.ame.honeylab.ui.components.toast
import ps.ame.honeylab.ui.theme.AlertRed
import ps.ame.honeylab.ui.theme.OkGreen
import ps.ame.honeylab.util.AppLanguage
import ps.ame.honeylab.util.Backup
import ps.ame.honeylab.util.Files
import ps.ame.honeylab.util.Num
import java.io.File

@Composable
fun SettingsScreen(onBack: () -> Unit, onThemeChanged: (String) -> Unit) {
    val ctx = LocalContext.current
    val prefs = LocalPrefs.current
    val repo = LocalRepo.current
    val scope = rememberCoroutineScope()
    var theme by remember { mutableStateOf(prefs.theme) }
    var examiner by remember { mutableStateOf(prefs.examinerName) }
    var apiary by remember { mutableStateOf(prefs.apiaryName) }
    var voice by remember { mutableStateOf(prefs.voiceGuidance) }
    var calDays by remember { mutableStateOf(prefs.calibrationValidityDays.toString()) }
    var pin by remember { mutableStateOf("") }
    var logo by remember { mutableStateOf(prefs.logoPath) }

    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val f = Files.copyUriTo(ctx, uri, File(repo.mediaDir(), "logo_${System.currentTimeMillis()}.img"))
        prefs.logoPath = f.absolutePath; logo = f.absolutePath
    }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Backup.backup(ctx, uri) }.isSuccess }
            toast(ctx, ctx.getString(if (ok) R.string.backup_done else R.string.operation_failed))
        }
    }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { Backup.restore(ctx, uri) }.getOrDefault(false) }
            if (ok) { (ctx.applicationContext as HoneyLabApp).reloadRepository(); (ctx as? Activity)?.recreate() }
            toast(ctx, ctx.getString(if (ok) R.string.restore_done else R.string.operation_failed))
        }
    }
    val exportJson = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val json = repo.exportAllJson().toString(2)
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
        }
    }

    LabScaffold(stringResource(R.string.sec_settings), onBack) {
        SectionCard(stringResource(R.string.language)) {
            ChipsRow {
                FilterChip(selected = AppLanguage.current() == AppLanguage.AR, onClick = { AppLanguage.apply(AppLanguage.AR) }, label = { Text("العربية") })
                FilterChip(selected = AppLanguage.current() == AppLanguage.EN, onClick = { AppLanguage.apply(AppLanguage.EN) }, label = { Text("English") })
            }
            Note(stringResource(R.string.language_note))
        }
        SectionCard(stringResource(R.string.theme)) {
            ChipsRow {
                for ((k, l) in listOf("system" to R.string.theme_system, "light" to R.string.theme_light, "dark" to R.string.theme_dark))
                    FilterChip(selected = theme == k, onClick = { theme = k; onThemeChanged(k) }, label = { Text(stringResource(l)) })
            }
        }
        SectionCard(stringResource(R.string.report_identity)) {
            TextInput(stringResource(R.string.examiner_name), examiner, { examiner = it; prefs.examinerName = it })
            TextInput(stringResource(R.string.apiary_name), apiary, { apiary = it; prefs.apiaryName = it })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { pickLogo.launch("image/*") }) { Text(stringResource(R.string.pick_logo)) }
                Text(if (logo != null) "✓" else "—")
            }
        }
        SectionCard(stringResource(R.string.measurement_settings)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.voice_guidance), modifier = Modifier.weight(1f))
                Switch(checked = voice, onCheckedChange = { voice = it; prefs.voiceGuidance = it })
            }
            NumberField(stringResource(R.string.calibration_validity_days), calDays, {
                calDays = it; Num.parse(it)?.toInt()?.takeIf { d -> d in 1..365 }?.let { d -> prefs.calibrationValidityDays = d }
            })
        }
        SectionCard(stringResource(R.string.admin)) {
            Note(stringResource(R.string.admin_note))
            TextInput(stringResource(R.string.admin_pin), pin, { pin = it.filter(Char::isDigit).take(8) })
            ChipsRow {
                Button(enabled = pin.length >= 4, onClick = { prefs.setAdminPin(pin); pin = ""; toast(ctx, ctx.getString(R.string.saved)) }) { Text(stringResource(R.string.set_pin)) }
                OutlinedButton(enabled = prefs.adminPinSet, onClick = { if (prefs.checkAdminPin(pin)) { prefs.setAdminPin(null); toast(ctx, ctx.getString(R.string.saved)) } else toast(ctx, ctx.getString(R.string.wrong_pin)) }) { Text(stringResource(R.string.clear_pin)) }
            }
        }
        SectionCard(stringResource(R.string.data_backup)) {
            Note(stringResource(R.string.backup_note))
            ChipsRow {
                Button(onClick = { backupLauncher.launch("ame-honey-lab-backup-${System.currentTimeMillis()}.zip") }) { Text(stringResource(R.string.backup)) }
                OutlinedButton(onClick = { restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream")) }) { Text(stringResource(R.string.restore)) }
                OutlinedButton(onClick = { exportJson.launch("ame-honey-lab-data.json") }) { Text(stringResource(R.string.export_json)) }
            }
        }
    }
}

/** Section 2: automatic discovery of the phone's real capabilities. */
@Composable
fun SensorsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val info = remember { DeviceCapabilities.discover(ctx) }
    LabScaffold(stringResource(R.string.sec_sensors), onBack) {
        Note(stringResource(R.string.sensors_intro))
        for (c in info) SectionCard(stringResource(c.title)) {
            KeyValue(stringResource(R.string.status), stringResource(if (c.available) R.string.available else R.string.not_available), if (c.available) OkGreen else AlertRed)
            if (c.detail.isNotBlank()) Note(c.detail)
            Text(stringResource(c.use), style = MaterialTheme.typography.bodySmall)
        }
        SectionCard(stringResource(R.string.no_honey_temperature_title)) { Note(stringResource(R.string.no_honey_temperature)) }
    }
}

data class Capability(val title: Int, val available: Boolean, val detail: String, val use: Int)

object DeviceCapabilities {
    fun discover(ctx: Context): List<Capability> {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val pm = ctx.packageManager
        fun sensor(type: Int) = sm.getDefaultSensor(type)
        fun sDetail(type: Int) = sensor(type)?.let { "${it.name} · ${it.vendor} · range ${it.maximumRange} · res ${it.resolution}" } ?: ""
        val out = ArrayList<Capability>()
        // Cameras
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        var back = false; var front = false; var flash = false; var slowMo = ""; var manual = false
        val camDetails = StringBuilder()
        runCatching {
            for (id in cm.cameraIdList) {
                val ch = cm.getCameraCharacteristics(id)
                val facing = ch.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraMetadata.LENS_FACING_BACK) back = true
                if (facing == CameraMetadata.LENS_FACING_FRONT) front = true
                if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) flash = true
                val caps = ch.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toList().orEmpty()
                if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps) manual = true
                if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO in caps) {
                    val map = ch.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val mx = map?.highSpeedVideoFpsRanges?.maxOfOrNull { r -> r.upper as Int } ?: 0
                    if (mx > 0) slowMo = "$mx fps"
                }
                camDetails.append("#$id facing=$facing; ")
            }
        }
        out += Capability(R.string.cap_back_camera, back, camDetails.toString(), R.string.use_back_camera)
        out += Capability(R.string.cap_front_camera, front, "", R.string.use_front_camera)
        out += Capability(R.string.cap_flash, flash, "", R.string.use_flash)
        out += Capability(R.string.cap_slowmo, slowMo.isNotEmpty(), slowMo, R.string.use_slowmo)
        out += Capability(R.string.cap_manual_sensor, manual, "", R.string.use_manual_sensor)
        out += Capability(R.string.cap_light, sensor(Sensor.TYPE_LIGHT) != null, sDetail(Sensor.TYPE_LIGHT), R.string.use_light)
        out += Capability(R.string.cap_gyro, sensor(Sensor.TYPE_GYROSCOPE) != null, sDetail(Sensor.TYPE_GYROSCOPE), R.string.use_gyro)
        out += Capability(R.string.cap_accel, sensor(Sensor.TYPE_ACCELEROMETER) != null, sDetail(Sensor.TYPE_ACCELEROMETER), R.string.use_accel)
        out += Capability(R.string.cap_gravity, sensor(Sensor.TYPE_GRAVITY) != null, sDetail(Sensor.TYPE_GRAVITY), R.string.use_gravity)
        out += Capability(R.string.cap_ambient_temp, sensor(Sensor.TYPE_AMBIENT_TEMPERATURE) != null, sDetail(Sensor.TYPE_AMBIENT_TEMPERATURE), R.string.use_ambient_temp)
        out += Capability(R.string.cap_microphone, pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE), "", R.string.use_microphone)
        val bt = (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        out += Capability(R.string.cap_bluetooth, bt != null, if (pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)) "BLE" else "", R.string.use_bluetooth)
        val usb = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
        out += Capability(R.string.cap_usb_otg, pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST),
            usb?.deviceList?.values?.joinToString { "${it.productName ?: it.deviceName} (${it.vendorId}:${it.productId})" } ?: "", R.string.use_usb)
        val rt = Runtime.getRuntime()
        out += Capability(R.string.cap_local_ai, true, "CPU cores: ${rt.availableProcessors()} · max heap: ${rt.maxMemory() / 1048576} MB · LiteRT", R.string.use_local_ai)
        return out
    }
}
