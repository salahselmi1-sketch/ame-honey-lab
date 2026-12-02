package ps.ame.honeylab.util

import android.content.Context
import android.net.Uri
import ps.ame.honeylab.data.LabDatabase
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Local backup / restore: a single .zip with the database and the media folder. Nothing is uploaded anywhere. */
object Backup {
    private const val DB_PREFIX = "db/"
    private const val MEDIA_PREFIX = "media/"

    fun backup(context: Context, out: Uri) {
        val db = LabDatabase.get(context)
        db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { it.moveToFirst() }
        val dbFile = context.getDatabasePath(LabDatabase.NAME)
        val files = listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).filter { it.exists() }
        context.contentResolver.openOutputStream(out)!!.use { os ->
            ZipOutputStream(os).use { z ->
                for (f in files) { z.putNextEntry(ZipEntry(DB_PREFIX + f.name)); f.inputStream().use { it.copyTo(z) }; z.closeEntry() }
                val media = File(context.filesDir, "media")
                media.walkTopDown().filter { it.isFile }.forEach { f ->
                    z.putNextEntry(ZipEntry(MEDIA_PREFIX + f.relativeTo(media).path)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
                }
            }
        }
    }

    /** Restores and returns true. The caller must restart the activity afterwards. */
    fun restore(context: Context, input: Uri): Boolean {
        val tmp = File(context.cacheDir, "restore").apply { deleteRecursively(); mkdirs() }
        var hasDb = false
        context.contentResolver.openInputStream(input)!!.use { ins ->
            ZipInputStream(ins).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    val target = File(tmp, e.name).canonicalFile
                    require(target.path.startsWith(tmp.canonicalPath)) { "invalid entry" } // zip-slip protection
                    if (e.isDirectory) { target.mkdirs(); continue }
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { z.copyTo(it) }
                    if (e.name.startsWith(DB_PREFIX + LabDatabase.NAME)) hasDb = true
                }
            }
        }
        if (!hasDb) return false
        LabDatabase.closeInstance()
        val dbFile = context.getDatabasePath(LabDatabase.NAME)
        listOf(dbFile, File(dbFile.path + "-wal"), File(dbFile.path + "-shm")).forEach { it.delete() }
        File(tmp, DB_PREFIX).listFiles()?.forEach { it.copyTo(File(dbFile.parentFile, it.name), overwrite = true) }
        val media = File(context.filesDir, "media")
        File(tmp, MEDIA_PREFIX).takeIf { it.exists() }?.copyRecursively(media, overwrite = true)
        tmp.deleteRecursively()
        return true
    }
}
