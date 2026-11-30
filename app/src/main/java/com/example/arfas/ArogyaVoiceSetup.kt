package com.example.arfas

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * 30 Nov 2026: offline English and Hindi voices for read-aloud (all features). Only installed voices that need no network
 * are used: Voice.isNetworkConnectionRequired == false and no KEY_FEATURE_NOT_INSTALLED. en-IN / hi-IN first, then the same
 * language in another region. A voice counts as ready only after a test sentence was rendered with it.
 */
object ArogyaVoices {
    private const val PREFS = "arogya_voices"

    fun offlineVoices(tts: TextToSpeech, lang: String): List<Voice> =
        runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { it.locale.language == lang && !it.isNetworkConnectionRequired && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareBy<Voice>({ it.locale.country != "IN" }, { -it.quality }))

    /** The saved verified voice if still installed, else the best offline one; null = no offline voice for [lang]. */
    fun pick(context: Context, tts: TextToSpeech, lang: String): Voice? {
        val all = offlineVoices(tts, lang)
        val saved = prefs(context).getString("voice_$lang", null)
        return all.firstOrNull { it.name == saved } ?: all.firstOrNull()
    }

    /** Selects an offline voice for [lang] on [tts]; false (nothing selected) when the phone has none. Never a network voice. */
    fun useOffline(context: Context, tts: TextToSpeech, lang: String): Boolean {
        val v = pick(context, tts, lang) ?: return false
        return runCatching { tts.voice = v; true }.getOrDefault(false)
    }

    /** Speak params that forbid network synthesis. */
    fun offlineParams(): Bundle = Bundle().apply { putString(TextToSpeech.Engine.KEY_FEATURE_NETWORK_SYNTHESIS, "false") }

    fun ready(context: Context, lang: String): Boolean = prefs(context).getBoolean("ok_$lang", false)

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Renders a short sentence with the offline voice to a file; ready only if real audio came out. */
    suspend fun verify(context: Context, tts: TextToSpeech, lang: String): Boolean = withContext(Dispatchers.IO) {
        val v = pick(context, tts, lang)
        val ok = if (v == null) false else runCatching {
            val f = File(context.cacheDir, "voice_check_$lang.wav"); f.delete()
            tts.voice = v
            val text = if (lang == "hi") "आरोग्यदूत तैयार है।" else "ArogyaDoot is ready."
            if (tts.synthesizeToFile(text, offlineParams(), f, "voice-check-$lang") != TextToSpeech.SUCCESS) return@runCatching false
            var size = 0L
            repeat(40) { if (size <= 2000) { delay(200); size = f.length() } }
            f.delete(); size > 2000
        }.getOrDefault(false)
        prefs(context).edit().putBoolean("ok_$lang", ok).apply { if (ok && v != null) putString("voice_$lang", v.name) }.apply()
        Log.i("ArogyaVoices", "VOICE_CHECK lang=$lang voice=${v?.name} ok=$ok")
        ok
    }

    /** The engine's own "install voice data" screen, else Android's text-to-speech settings, else Settings. */
    fun openDownload(context: Context, engine: String?) {
        val tries = listOf(
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA).apply { if (!engine.isNullOrBlank()) setPackage(engine) },
            Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA),
            Intent("com.android.settings.TTS_SETTINGS"),
            Intent(Settings.ACTION_SETTINGS))
        for (i in tries) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true }.getOrDefault(false)) return
    }
}

/** Setup card: finds, selects and tests the offline English and Hindi voices; one download button when one is missing. */
@Composable
fun VoiceSetupCard(hindi: Boolean) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var engineOk by remember { mutableStateOf<Boolean?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var en by remember { mutableStateOf(ArogyaVoices.ready(context, "en")) }
    var hi by remember { mutableStateOf(ArogyaVoices.ready(context, "hi")) }
    var checking by remember { mutableStateOf(false) }
    var skipped by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf("") }
    val tts = remember { TextToSpeech(context.applicationContext) { st -> engineOk = st == TextToSpeech.SUCCESS; refresh++ } }
    DisposableEffect(tts) {
        val owner = context as? LifecycleOwner
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) refresh++ }
        owner?.lifecycle?.addObserver(obs)
        onDispose { owner?.lifecycle?.removeObserver(obs); runCatching { tts.stop(); tts.shutdown() } }
    }
    fun check() {
        if (engineOk != true || checking) return
        checking = true
        scope.launch {
            en = ArogyaVoices.verify(context, tts, "en"); hi = ArogyaVoices.verify(context, tts, "hi")
            checking = false
            msg = if (en && hi) tr("Both voices work offline.", "दोनों आवाज़ें बिना इंटरनेट चलती हैं।") else ""
        }
    }
    androidx.compose.runtime.LaunchedEffect(refresh, engineOk) { if (engineOk == true && !(en && hi)) check() }
    if (en && hi && msg.isBlank()) {   // nothing to set up
        Text("✓ " + tr("Read-aloud voices ready (English, Hindi, offline)", "बोलकर सुनाने की आवाज़ें तैयार (अंग्रेज़ी, हिंदी, ऑफ़लाइन)"),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        return
    }
    if (skipped) return
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Read-aloud voices", "बोलकर सुनाने की आवाज़ें"), fontWeight = FontWeight.Bold)
            when (engineOk) {
                null -> Text(tr("Checking the phone's speech engine…", "फ़ोन का बोलने वाला इंजन जाँच रहे हैं…"), style = MaterialTheme.typography.bodySmall)
                false -> Text(tr("This phone has no working speech engine. Install one (for example Speech Services by Google) from the Play Store; everything else works without it.",
                    "इस फ़ोन में बोलने वाला इंजन नहीं चल रहा। Play Store से एक इंजन (जैसे Google की Speech Services) इंस्टॉल करें; बाकी सब इसके बिना भी चलता है।"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                true -> {
                    for ((ok, name) in listOf(en to tr("English", "अंग्रेज़ी"), hi to tr("Hindi", "हिंदी")))
                        Text((if (ok) "✓ " else "○ ") + name + ": " + (if (checking) tr("checking…", "जाँच रहे हैं…") else if (ok) tr("offline voice ready", "ऑफ़लाइन आवाज़ तैयार")
                            else tr("no offline voice installed", "ऑफ़लाइन आवाज़ इंस्टॉल नहीं")), style = MaterialTheme.typography.bodySmall)
                    if (!en || !hi) {
                        Button(onClick = { ArogyaVoices.openDownload(context, runCatching { tts.defaultEngine }.getOrNull()) }, enabled = !checking) {
                            Text(tr("Download missing voices", "बाकी आवाज़ें डाउनलोड करें"))
                        }
                        Text(tr("In the screen that opens, download English (India) and Hindi, then come back: the app checks again by itself. Needs internet once.",
                            "जो स्क्रीन खुलेगी उसमें English (India) और हिंदी डाउनलोड करें, फिर वापस आएँ: ऐप खुद फिर से जाँचेगा। एक बार इंटरनेट चाहिए।"),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((lang, label, text) in listOf(Triple("en", tr("Test English", "अंग्रेज़ी सुनें"), "ArogyaDoot is ready."), Triple("hi", tr("Test Hindi", "हिंदी सुनें"), "आरोग्यदूत तैयार है।")))
                            OutlinedButton(onClick = {
                                msg = if (ArogyaVoices.useOffline(context, tts, lang) && tts.speak(text, TextToSpeech.QUEUE_FLUSH, ArogyaVoices.offlineParams(), "voice-test-$lang") == TextToSpeech.SUCCESS) ""
                                else tr("No offline voice for this language yet.", "इस भाषा की ऑफ़लाइन आवाज़ अभी नहीं है।")
                            }, enabled = !checking) { Text(label) }
                    }
                }
            }
            if (msg.isNotBlank()) Text(msg, style = MaterialTheme.typography.bodySmall)
            Text(tr("Without an offline voice, answers are not read aloud (online voices are never used for patient details).",
                "ऑफ़लाइन आवाज़ के बिना जवाब बोलकर नहीं सुनाए जाते (मरीज़ की जानकारी के लिए ऑनलाइन आवाज़ कभी नहीं)।"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { refresh++ }, enabled = !checking) { Text(tr("Check again", "फिर जाँचें")) }
                TextButton(onClick = { skipped = true }) { Text(tr("Skip for now", "अभी छोड़ें")) }
            }
        }
    }
}
