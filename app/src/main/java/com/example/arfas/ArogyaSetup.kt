package com.example.arfas

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Evaluator-proof first run: find the Gemma model, Whisper model and guide DB in
 * Downloads (or the bundled asset) and install them with progress, then load the
 * sample village. Completion is one flag in its own prefs file; clearing only that
 * flag replays the wizard without touching app data.
 */
object ArogyaSetup {
    private const val PREFS = "arogya_setup"
    private const val TAG = "ArogyaDemo"

    enum class Step { GEMMA, WHISPER, GUIDE, SAMPLE }

    data class Scan(
        val gemmaReady: Boolean, val whisperReady: Boolean,
        val guideReady: Boolean, val guideV2: Boolean, val sampleLoaded: Boolean,
        val found: Map<ArogyaSetupMatch.Kind, Pair<Uri, String>>
    )

    fun isDone(c: Context): Boolean = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("done", false)
    fun markDone(c: Context) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("done", true).apply() }

    /** Setup wizard status: models (Gemma installed), guide, Groq key. Call off the main thread. */
    fun status(c: Context, guideReady: Boolean): ArogyaSetupPlan.Status =
        ArogyaSetupPlan.Status(if (ArogyaFlags.googleHybrid) nanoReady() else gemmaInstalled(c), guideReady, (ArogyaFlags.googleHybrid && ArogyaFirebaseHybrid.isReady()) || runCatching { GroqKeyStore(c.applicationContext).groqKey().isNotBlank() }.getOrDefault(false))

    /** BuildHybridAI build: Gemini Nano is downloaded and usable on this phone (preview, else stable). Off the main thread. */
    fun nanoReady(): Boolean = ArogyaFirebaseHybrid.isReady() && runCatching {
        kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(8_000L) { ArogyaFirebaseHybrid.pickNanoOption() } } == "AVAILABLE"
    }.getOrDefault(false)

    /** The Gemma 3n bundle in filesDir/models (the offline engine). Call off the main thread. */
    fun gemmaInstalled(c: Context): Boolean = runCatching { ModelFileManager(c.applicationContext).isModelInstalled(ModelFileManager.ModelType.GEMMA_E2B) }.getOrDefault(false)

    /** Copy a Gemma .litertlm bundle from [uri] into filesDir/models and select it. */
    suspend fun installGemma(c: Context, uri: Uri, name: String, onProgress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (!ArogyaSetupPlan.gemmaFileNameOk(name)) error("not a .litertlm model bundle")
            val dir = File(c.filesDir, "models").also { it.mkdirs() }
            // 12 Nov 2026 (BB): stored under its own name (so a Gemma 4 bundle can replace Gemma 3n and the engine
            // reloads because the selected file name changed), copied to a temporary file first so a half-copied
            // bundle is never the selected model.
            val target = File(dir, ArogyaSetupPlan.bundleStoreName(name))
            val tmp = File(dir, target.name + ".part")
            val total = c.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            if (total > 0 && dir.usableSpace < total + 200_000_000L) error("not enough free space: need ${total / 1_000_000} MB")
            c.contentResolver.openInputStream(uri)?.use { inp ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20); var done = 0L; var n = inp.read(buf)
                    while (n > 0) { out.write(buf, 0, n); done += n; if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100)); n = inp.read(buf) }
                }
            } ?: error("cannot open $name")
            if (total > 0 && tmp.length() < total) error("copy incomplete (${tmp.length()} of $total bytes)")
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) error("could not place the bundle")
            onProgress(100)
            ModelFileManager(c.applicationContext).saveModelFileName(ModelFileManager.ModelType.GEMMA_E2B, target.name)
            Log.i(TAG, "AROGYA_SETUP installed gemma ${target.name} ${target.length()} bytes")
            gemmaInstalled(c)
        }.getOrElse { Log.w(TAG, "AROGYA_SETUP gemma failed ${it.message?.take(160)}"); false }
    }

    @Deprecated("Llama is retired; the offline engine is Gemma 3n.", ReplaceWith("gemmaInstalled(c)"))
    fun llamaInstalled(c: Context): Boolean {
        val meta = File(File(c.filesDir, "models"), "meta")
        if (meta.listFiles()?.any { it.isFile && it.name.endsWith(".gguf", true) && it.length() > 0 } == true) return true
        return File(c.filesDir, "models").listFiles()?.any { it.isFile && it.name.startsWith("LLAMA3B_", true) && it.name.endsWith(".gguf", true) } == true
    }

    /** Offline speech-to-text is usable when Whisper model files are on the phone (or bundled). */
    fun whisperInstalled(c: Context): Boolean {
        if (File(c.filesDir, "whisper").listFiles()?.any { it.isFile && it.length() > 0 } == true) return true
        return runCatching { c.assets.open("voice/stt/whisper/model.bin").close(); true }.getOrDefault(false)
    }

    suspend fun scan(c: Context, guideReady: Boolean, guideV2: Boolean, sampleLoaded: Boolean): Scan = withContext(Dispatchers.IO) {
        Scan(gemmaInstalled(c), whisperInstalled(c), guideReady, guideV2, sampleLoaded, findInDownloads(c))
    }

    /** Downloads files the wizard can install, by kind (same MediaStore pattern as the guide update). */
    fun findInDownloads(c: Context): Map<ArogyaSetupMatch.Kind, Pair<Uri, String>> = runCatching {
        val out = LinkedHashMap<ArogyaSetupMatch.Kind, Pair<Uri, String>>()
        c.contentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { cur ->
            val idCol = cur.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            val nameCol = cur.getColumnIndexOrThrow(MediaStore.Downloads.DISPLAY_NAME)
            while (cur.moveToNext()) {
                val name = cur.getString(nameCol) ?: continue
                val kind = ArogyaSetupMatch.classify(name) ?: continue
                if (!out.containsKey(kind)) out[kind] = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cur.getLong(idCol)) to name
            }
        }
        out
    }.getOrDefault(emptyMap())

    @Deprecated("Llama is retired; the offline engine is Gemma 3n.", ReplaceWith("installGemma(c, uri, name, onProgress)"))
    suspend fun installLlama(c: Context, uri: Uri, name: String, onProgress: (Int) -> Unit): Boolean =
        ModelFileManager(c.applicationContext).installFromUri(uri, ModelFileManager.ModelType.LLAMA3B, name, onProgress)

    /** Whisper models copy straight into filesDir/whisper with progress. */
    suspend fun installWhisper(c: Context, uri: Uri, name: String, onProgress: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(c.filesDir, "whisper").also { it.mkdirs() }
            val target = File(dir, name.replace(Regex("[^A-Za-z0-9._-]"), "_"))
            val total = c.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: -1L
            c.contentResolver.openInputStream(uri)?.use { inp ->
                target.outputStream().use { out ->
                    val buf = ByteArray(1 shl 20); var done = 0L; var n = inp.read(buf)
                    while (n > 0) { out.write(buf, 0, n); done += n; if (total > 0) onProgress(((done * 100) / total).toInt().coerceIn(0, 100)); n = inp.read(buf) }
                }
            } ?: error("cannot open $name")
            onProgress(100)
            Log.i(TAG, "AROGYA_SETUP installed whisper ${target.name} ${target.length()} bytes")
            true
        }.getOrElse { Log.w(TAG, "AROGYA_SETUP whisper failed ${it.message?.take(160)}"); false }
    }

    /**
     * Bundled guide v2 fallback: copy the asset into the app's own Downloads entry,
     * then install through the normal path. Returns the uri to install, or null.
     */
    suspend fun bundledGuideV2Uri(c: Context): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val dest = ArogyaDownloads.create(c, ArogyaSetupMatch.GUIDE_V2_NAME, "application/octet-stream")
            c.assets.open(ArogyaSetupMatch.ASSET_GUIDE_V2).use { inp ->
                c.contentResolver.openOutputStream(dest, "w")?.use { inp.copyTo(it) } ?: error("cannot write")
            }
            Log.i(TAG, "AROGYA_SETUP bundled guide v2 copied to Downloads")
            dest
        }.getOrNull()
    }
}
