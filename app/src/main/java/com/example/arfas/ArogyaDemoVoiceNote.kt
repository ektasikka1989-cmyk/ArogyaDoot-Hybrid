package com.example.arfas

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Demo voice note (21 Nov 2026, owner choice "option B"): when no real recording is bundled, the note is spoken by a
 * computer voice that is clearly different from the narrator, played aloud, and the SAME audio goes into the real
 * speech-to-text. The screen labels it "sample computer voice", so nobody takes it for a recorded ASHA.
 *  - English: the app's own offline voice (bundled VITS model), not the phone voice that narrates.
 *  - Hindi: the phone's Hindi voice in a separate engine with a higher pitch and slower pace (the bundled voice is English-only).
 * Everything stays on the phone.
 */
object ArogyaDemoVoiceNote {
    private const val TAG = "ArogyaDemoVoice"
    private const val RATE = ArogyaWav.TARGET_RATE

    /** 16 kHz mono samples of the spoken note and which voice made them; null when no voice is available. */
    suspend fun make(context: Context, text: String, hindi: Boolean, avoidVoice: String? = null): Pair<FloatArray, String>? = withContext(Dispatchers.Default) {
        // 24 Nov 2026: back to the order that worked (app's offline voice first for English). The 23 Nov "phone's best
        // voice first" change made the note sound distorted and speech-to-text misheard it on the phone.
        if (!hindi) appVoice(context, text)?.let { return@withContext it to "app's offline voice" }
        phoneVoice(context, text, hindi, avoidVoice)?.let { it to (if (hindi) "phone's Hindi voice" else "phone voice") }
    }

    /**
     * 23 Nov 2026 (demo recording): the most natural installed voice for [lang]: Indian accent first, then the highest
     * quality, then the lowest latency; an online voice only when the internet is on; [avoid] (the narrator) last.
     */
    fun bestVoice(voices: Collection<Voice>?, lang: String, online: Boolean, avoid: String? = null): Voice? =
        voices.orEmpty().filter { v -> v.locale?.language == lang && (online || !v.isNetworkConnectionRequired) &&
            v.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) != true }
            .sortedWith(compareBy<Voice>({ if (it.name == avoid) 1 else 0 }, { if (it.locale?.country.equals("IN", true)) 0 else 1 },
                { -it.quality }, { it.latency }, { it.name }))
            .firstOrNull()

    private fun appVoice(context: Context, text: String): FloatArray? {
        val tts = AndroOfflineTts(context.applicationContext)
        return try {
            val samples = tts.synthesize(text, 1.0f) ?: return null
            resample(samples, tts.sampleRate).takeIf { it.size > RATE }
        } catch (e: Exception) { Log.w(TAG, "app voice failed", e); null }
        finally { runCatching { tts.release() } }
    }

    private suspend fun phoneVoice(context: Context, text: String, hindi: Boolean, avoid: String? = null): FloatArray? {
        val file = File(context.cacheDir, "demo_voice_note.wav")
        var engine: TextToSpeech? = null
        return try {
            val ok = withTimeoutOrNull(10_000) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    engine = TextToSpeech(context.applicationContext) { status -> if (cont.isActive) cont.resume(status == TextToSpeech.SUCCESS) }
                }
            } == true
            val t = engine ?: return null
            if (!ok) return null
            val lang = if (hindi) Locale("hi", "IN") else Locale("en", "IN")
            if (t.setLanguage(lang) < TextToSpeech.LANG_AVAILABLE) return null
            // 30 Nov 2026: an installed offline voice only (never network synthesis); without one the written note is used.
            if (!ArogyaVoices.useOffline(context, t, if (hindi) "hi" else "en")) return null
            t.setPitch(1.3f); t.setSpeechRate(0.95f)        // a different-sounding speaker from the narrator (restored 24 Nov 2026)
            runCatching { file.delete() }
            val done = withTimeoutOrNull(60_000) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) { if (cont.isActive) cont.resume(true) }
                        @Deprecated("Deprecated in Java") override fun onError(id: String?) { if (cont.isActive) cont.resume(false) }
                        override fun onError(id: String?, code: Int) { if (cont.isActive) cont.resume(false) }
                    })
                    if (t.synthesizeToFile(text, ArogyaVoices.offlineParams(), file, "demo-note") != TextToSpeech.SUCCESS && cont.isActive) cont.resume(false)
                }
            } == true
            if (!done) null else ArogyaWav.decode(file.readBytes())?.takeIf { it.size > RATE }
        } catch (e: Exception) { Log.w(TAG, "phone voice failed", e); null }
        finally { runCatching { engine?.shutdown() }; runCatching { file.delete() } }
    }

    /** Plays 16 kHz mono samples; stops as soon as the caller is cancelled. */
    suspend fun play(samples: FloatArray) = withContext(Dispatchers.IO) {
        val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(min, RATE * 4 / 2)).setTransferMode(AudioTrack.MODE_STREAM).build()
        try {
            track.play()
            var i = 0
            while (i < samples.size && isActive) {
                val n = minOf(RATE / 10, samples.size - i)
                track.write(samples, i, n, AudioTrack.WRITE_BLOCKING); i += n
            }
            if (isActive) Thread.sleep(300)    // let the last buffer finish
        } finally { withContext(NonCancellable) { runCatching { track.stop() }; runCatching { track.release() } } }
    }

    /**
     * 24 Nov 2026: speech-to-text clearly misheard a sample computer voice: most numbers lost, or the same word repeated
     * over and over (seen on the phone: "New, New, New, ..."). The demo then shows her written note, labelled.
     */
    fun misheard(script: String, heard: String): Boolean {
        val words = heard.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotBlank() }
        if (words.size < 3) return true
        var run = 1; var worst = 1
        for (i in 1 until words.size) { run = if (words[i] == words[i - 1]) run + 1 else 1; worst = maxOf(worst, run) }
        val distinct = words.toSet().size.toDouble() / words.size
        return numbersKept(script, heard) < 0.7 || worst >= 4 || (words.size >= 20 && distinct < 0.35)
    }

    /** Numbers of the written note that speech-to-text kept, as a share (1.0 when the note has none). */
    fun numbersKept(script: String, heard: String): Double {
        val want = Regex("\\d+(?:\\.\\d+)?").findAll(script).map { it.value }.toList()
        if (want.isEmpty()) return 1.0
        val got = Regex("\\d+(?:\\.\\d+)?").findAll(heard).map { it.value }.toMutableList()
        var kept = 0
        for (w in want) { val k = got.indexOf(w); if (k >= 0) { kept++; got.removeAt(k) } }
        return kept.toDouble() / want.size
    }

    private fun resample(x: FloatArray, rate: Int): FloatArray {
        if (rate == RATE || x.isEmpty()) return x
        val out = ((x.size.toLong() * RATE) / rate).toInt()
        return FloatArray(out) { i ->
            val pos = i.toDouble() * x.size / out; val lo = pos.toInt().coerceIn(0, x.size - 1); val hi = (lo + 1).coerceIn(0, x.size - 1)
            (x[lo] + (x[hi] - x[lo]) * (pos - lo).toFloat()).coerceIn(-1f, 1f)
        }
    }
}
