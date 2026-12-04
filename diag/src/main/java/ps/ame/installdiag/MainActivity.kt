package ps.ame.installdiag

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.security.MessageDigest

class MainActivity : Activity() {
    private lateinit var out: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        out = TextView(this).apply { setTextIsSelectable(true); textSize = 15f; setPadding(32, 32, 32, 32) }
        val pick = Button(this).apply { text = "اختر ملف APK وثبّته / Pick APK and install"; setOnClickListener { choose() } }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; addView(pick); addView(out) }
        setContentView(ScrollView(this).apply { addView(root) })
        log("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ABIs ${Build.SUPPORTED_ABIS.joinToString()}")
        intent?.getStringExtra("status")?.let { log(it) }
    }

    private fun log(s: String) { out.append(s + "\n\n") }

    private fun choose() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1)
    }

    @Deprecated("simple helper")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        Thread { install(uri) }.start()
    }

    private fun install(uri: Uri) {
        try {
            var name = "?"; var size = -1L
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) { name = c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)); size = c.getLong(c.getColumnIndexOrThrow(OpenableColumns.SIZE)) }
            }
            val bytes = contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            runOnUiThread { log("File: $name · ${bytes.size} bytes (reported $size)\nSHA-256: $sha") }
            if (!packageManager.canRequestPackageInstalls()) {
                runOnUiThread { log("Allow 'Install unknown apps' for this app, then try again. / اسمح لهذا التطبيق بتثبيت التطبيقات ثم أعد المحاولة.") }
                startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                return
            }
            val pi = packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val id = pi.createSession(params)
            pi.openSession(id).use { s ->
                s.openWrite("base.apk", 0, bytes.size.toLong()).use { it.write(bytes); s.fsync(it) }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pIntent = PendingIntent.getBroadcast(this, id, Intent(this, ResultReceiver::class.java), flags)
                s.commit(pIntent.intentSender)
            }
            runOnUiThread { log("Session committed, waiting for the system… / بانتظار النظام…") }
        } catch (e: Exception) {
            runOnUiThread { log("ERROR: $e") }
        }
    }
}

class ResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { context.startActivity(it) }
            return
        }
        val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        val text = "RESULT status=$status\nMESSAGE: $msg\n(" + (if (status == PackageInstaller.STATUS_SUCCESS) "تم التثبيت بنجاح / installed OK" else "أرسل لقطة شاشة لهذا النص / send a screenshot of this") + ")"
        context.startActivity(Intent(context, MainActivity::class.java).putExtra("status", text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
}
