package com.example.arfas

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 24 Nov 2026 (gap E6): this app's own recent log, saved as a text file and opened in the share sheet, so a problem
 * seen on a phone (a demo step that showed nothing, a slow reading) can be sent for checking. Only this app's own
 * lines are read (Android allows an app to read its own log). The file stays in the app's private Download folder.
 */
object ArogyaAppLog {
    private const val LINES = 5000

    /** null when the share sheet opened; otherwise why it could not. */
    suspend fun share(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching {
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", LINES.toString(), "--pid=${android.os.Process.myPid()}"))
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            if (text.isBlank()) return@runCatching "The app log is empty."
            val dir = File(context.filesDir, "Download").apply { mkdirs() }
            val f = File(dir, "arogyadoot_app_log.txt")
            f.writeText("ArogyaDoot app log · " + java.time.LocalDateTime.now().withNano(0) +
                "\nTechnical messages from this app only; no photos. Read it before sending.\n\n" + text)
            val uri = FileProvider.getUriForFile(context, ArogyaCameraFiles.authority(context), f)
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, uri)
                .putExtra(Intent.EXTRA_SUBJECT, "ArogyaDoot app log").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            withContext(Dispatchers.Main) {
                context.startActivity(Intent.createChooser(send, "Share app log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
            null
        }.getOrElse { "Could not read the app log: " + (it.message ?: it.javaClass.simpleName) }
    }
}
