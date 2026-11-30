package com.example.arfas

import android.content.Context
import android.os.Bundle
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * English read-aloud with the phone's own Android text-to-speech engine, as Hindi already uses (HindiSystemTts).
 * 30 Nov 2026 (acceptance review, licensing): replaces the bundled Piper en_US-lessac-medium voice (research-only training
 * data) and sherpa-onnx with its compiled-in GPL espeak-ng. Same API as before (ensureInitialized / synthesize / sampleRate /
 * release), so every caller (voice loop, answers read aloud, demo voice note, self-test) works unchanged. An installed
 * OFFLINE English voice is chosen when the phone has one (no network synthesis requested); speech is rendered to a WAV
 * file and returned as samples. Call from a worker thread: initialisation waits for the engine.
 */
class AndroOfflineTts(private val context: Context) {
    private var tts: TextToSpeech? = null
    private val textNormalization = TextNormalizationEngine()
    private val done = ConcurrentHashMap<String, CountDownLatch>()
    private val ok = ConcurrentHashMap<String, Boolean>()
    @Volatile private var rate = 22050

    val initialized: Boolean get() = tts != null
    val sampleRate: Int get() = rate

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (tts != null) return true
        if (Looper.myLooper() == Looper.getMainLooper()) { Log.w(TAG, "ensureInitialized on the main thread: not waiting"); return false }
        val latch = CountDownLatch(1); var status = TextToSpeech.ERROR
        val engine = TextToSpeech(context.applicationContext) { s -> status = s; latch.countDown() }
        if (!latch.await(INIT_TIMEOUT_S, TimeUnit.SECONDS) || status != TextToSpeech.SUCCESS || !chooseEnglish(engine)) {
            Log.w(TAG, "ENGLISH_TTS_INIT ok=false status=$status")
            runCatching { engine.shutdown() }
            return false
        }
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { finish(utteranceId, true) }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { finish(utteranceId, false) }
            override fun onError(utteranceId: String?, errorCode: Int) { finish(utteranceId, false) }
        })
        textNormalization.onSettingsChanged(FixSightVoiceSettings.load(context))
        tts = engine
        Log.i(TAG, "ENGLISH_TTS_INIT ok=true voice=${engine.voice?.name} offline=${engine.voice?.isNetworkConnectionRequired == false}")
        return true
    }

    /** English (India, then any English); an installed voice that needs no network is preferred. */
    private fun chooseEnglish(engine: TextToSpeech): Boolean {
        val locale = listOf(Locale("en", "IN"), Locale.US, Locale.UK, Locale.ENGLISH)
            .firstOrNull { engine.isLanguageAvailable(it) >= TextToSpeech.LANG_AVAILABLE } ?: return false
        engine.language = locale
        val voices = runCatching { engine.voices.orEmpty() }.getOrDefault(emptySet())
        voices.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareBy({ it.locale.country != locale.country }, { -it.quality }))
            .firstOrNull()?.let { engine.voice = it }
        return true
    }

    private fun finish(id: String?, success: Boolean) { if (id == null) return; ok[id] = success; done[id]?.countDown() }

    @Synchronized
    fun synthesize(text: String, speed: Float): FloatArray? {
        if (text.isBlank() || !ensureInitialized()) return null
        val engine = tts ?: return null
        val normalized = runCatching { textNormalization.normalize(text).text.trim() }.getOrDefault(text.trim())
        if (normalized.isBlank()) return null
        val id = UUID.randomUUID().toString()
        val out = File(context.cacheDir, "tts_$id.wav")
        val latch = CountDownLatch(1); done[id] = latch
        return try {
            engine.setSpeechRate(speed.coerceIn(0.5f, 2.0f))
            val params = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "false") }
            if (engine.synthesizeToFile(normalized, params, out, id) != TextToSpeech.SUCCESS) return null
            if (!latch.await(10L + normalized.length / 8L, TimeUnit.SECONDS) || ok[id] != true) { Log.w(TAG, "ENGLISH_TTS_SYNTH_FAILED"); return null }
            readWav(out)
        } catch (e: Exception) { Log.e(TAG, "ENGLISH_TTS_SYNTH_FAILED", e); null }
        finally { done.remove(id); ok.remove(id); out.delete() }
    }

    /** 16-bit PCM WAV (what Android engines write) to float samples; sets [sampleRate]. */
    private fun readWav(f: File): FloatArray? {
        val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        if (b.capacity() < 44) return null
        var pos = 12; var channels = 1; var bits = 16
        while (pos + 8 <= b.capacity()) {
            val id = String(ByteArray(4) { b.get(pos + it) }, Charsets.US_ASCII); val size = b.getInt(pos + 4)
            if (id == "fmt ") { channels = b.getShort(pos + 10).toInt(); rate = b.getInt(pos + 12); bits = b.getShort(pos + 22).toInt() }
            if (id == "data") {
                if (bits != 16) return null
                val n = minOf(size, b.capacity() - pos - 8) / 2 / maxOf(1, channels)
                return FloatArray(n) { i -> b.getShort(pos + 8 + i * 2 * channels) / 32768f }.takeIf { it.isNotEmpty() }
            }
            pos += 8 + size + (size and 1)
        }
        return null
    }

    @Synchronized
    fun release() {
        runCatching { tts?.stop(); tts?.shutdown() }
        tts = null
    }

    companion object {
        private const val TAG = "AndroOfflineTts"
        private const val INIT_TIMEOUT_S = 8L
    }
}
