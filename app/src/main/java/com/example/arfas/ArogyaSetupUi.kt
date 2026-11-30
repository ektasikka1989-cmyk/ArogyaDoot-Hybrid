package com.example.arfas

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** First [n] bytes of a stream (archive sniffing without reading a 3 GB file). */
private fun headBytes(inp: java.io.InputStream, n: Int = 512): ByteArray {
    val buf = ByteArray(n)
    var off = 0
    while (off < n) {
        val r = inp.read(buf, off, n - off)
        if (r <= 0) break
        off += r
    }
    return buf.copyOf(off)
}

/** Peak microphone level over ~1.5 s (0–32767), or null when the mic cannot be opened. */
private fun micPeak(): Int? = runCatching {
    val sr = 16000
    val minBuf = AudioRecord.getMinBufferSize(sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    if (minBuf <= 0) error("no mic buffer")
    val rec = AudioRecord(MediaRecorder.AudioSource.MIC, sr, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 2)
    try {
        if (rec.state != AudioRecord.STATE_INITIALIZED) error("mic init failed")
        rec.startRecording()
        val buf = ShortArray((minBuf / 2).coerceAtLeast(1024))
        var peak = 0
        val end = SystemClock.uptimeMillis() + 1500
        while (SystemClock.uptimeMillis() < end) {
            val n = rec.read(buf, 0, buf.size)
            if (n > 0) for (i in 0 until n) peak = maxOf(peak, kotlin.math.abs(buf[i].toInt()))
        }
        runCatching { rec.stop() }
        peak
    } finally {
        runCatching { rec.release() }
    }
}.getOrNull()

/**
 * After the models are installed: microphone permission (Android runtime flow), offline Whisper files,
 * online voice configuration, a short mic level test and an Android TextToSpeech speaker test.
 * (Android has no speaker permission; none is requested.) Text input always keeps working.
 */
@Composable
private fun VoiceCheckCard(hindi: Boolean) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var micGranted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val micAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { micGranted = it }
    var micBusy by remember { mutableStateOf(false) }
    var micResult by remember { mutableStateOf("") }
    var ttsResult by remember { mutableStateOf("") }
    var ttsOk by remember { mutableStateOf<Boolean?>(null) }
    val tts = remember { TextToSpeech(context.applicationContext) { st -> ttsOk = (st == TextToSpeech.SUCCESS) } }
    DisposableEffect(tts) { onDispose { runCatching { tts.stop(); tts.shutdown() } } }
    val whisperReady = remember { ArogyaSetup.whisperInstalled(context) }
    val whisperMb = remember {
        runCatching { File(context.filesDir, "whisper").listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L }.getOrDefault(0L) / 1_000_000
    }
    // Online voice (Muse Voice) retired: voice notes use on-phone Whisper (above).
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Mic and speaker check", "माइक और स्पीकर जाँच"), fontWeight = FontWeight.Bold)
            Text((if (micGranted) "✓ " else "○ ") + tr("Microphone permission: ", "माइक की अनुमति: ") + (if (micGranted) tr("allowed", "मिली हुई") else tr("not allowed", "नहीं मिली")),
                style = MaterialTheme.typography.bodySmall)
            if (!micGranted) OutlinedButton(onClick = { runCatching { micAsk.launch(Manifest.permission.RECORD_AUDIO) } }) {
                Text(tr("Allow microphone", "माइक की अनुमति दें"))
            }
            Text((if (whisperReady) "✓ " else "○ ") + tr("Offline voice typing (Whisper): ", "ऑफ़लाइन आवाज़ से लिखना (Whisper): ") +
                (if (whisperReady) tr("ready", "तैयार") + (if (whisperMb > 0) " ($whisperMb MB)" else "") else tr("model files not found", "मॉडल फ़ाइलें नहीं मिलीं")),
                style = MaterialTheme.typography.bodySmall)
            Text("○ " + tr("Online voice: ", "ऑनलाइन आवाज़: ") +
                tr("not needed — voice notes run on Whisper (above)", "ज़रूरी नहीं — वॉइस नोट ऊपर Whisper से चलते हैं"),
                style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    if (!micGranted) { runCatching { micAsk.launch(Manifest.permission.RECORD_AUDIO) }; return@OutlinedButton }
                    if (micBusy) return@OutlinedButton
                    micBusy = true; micResult = ""
                    scope.launch(Dispatchers.IO) {
                        val peak = micPeak()
                        withContext(Dispatchers.Main) {
                            micBusy = false
                            micResult = when {
                                peak == null -> tr("Mic test failed — the mic may be in use by another app.", "माइक जाँच नहीं हुई — शायद दूसरी ऐप इस्तेमाल कर रही है।")
                                peak > 200 -> tr("Mic heard sound (level $peak).", "माइक ने आवाज़ सुनी (स्तर $peak)।")
                                else -> tr("Mic works but heard silence (level $peak) — speak louder and retry.", "माइक चला पर आवाज़ नहीं आई (स्तर $peak) — ज़ोर से बोलकर फिर कोशिश करें।")
                            }
                        }
                    }
                }, enabled = !micBusy) { Text(if (micBusy) tr("Listening…", "सुन रहे हैं…") else tr("Test microphone", "माइक जाँचें")) }
                OutlinedButton(onClick = {
                    if (ttsOk != true) {
                        ttsResult = tr("Speech engine unavailable — install an Android voice, then retry.", "बोलने वाला इंजन नहीं है — Android आवाज़ इंस्टॉल करके फिर कोशिश करें।")
                        return@OutlinedButton
                    }
                    val rc = runCatching {
                        tts.speak(if (hindi) "ArogyaDoot तैयार है। स्पीकर चल रहा है।" else "ArogyaDoot is ready. The speaker is working.",
                            TextToSpeech.QUEUE_FLUSH, null, "pramaan-voice-check")
                    }.getOrDefault(TextToSpeech.ERROR)
                    ttsResult = if (rc == TextToSpeech.SUCCESS) tr("Playing a test sentence…", "जाँच वाक्य बजा रहे हैं…")
                    else tr("Speaker test failed — speech engine unavailable.", "स्पीकर जाँच नहीं हुई — बोलने वाला इंजन नहीं है।")
                    Log.i("ArogyaDemo", "AROGYA_SETUP voice_check tts=$rc")
                }) { Text(tr("Test speaker", "स्पीकर जाँचें")) }
            }
            if (micResult.isNotBlank()) Text(micResult, style = MaterialTheme.typography.bodySmall)
            if (ttsResult.isNotBlank()) Text(ttsResult, style = MaterialTheme.typography.bodySmall)
            if (ttsOk == false) Text(tr("Reading aloud needs an Android voice on the phone.", "बोलकर सुनाने के लिए फ़ोन में Android आवाज़ चाहिए।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            Text(tr("Without the microphone, typing still works.", "माइक न हो तब भी टाइप करके काम चलता है।"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val SetupGreen = Color(0xFF1B8E3E)

/**
 * First-run setup wizard (and from the Home banner / More → Setup), in the style of mobile games' "download
 * resources" screens and phone setup: Welcome → 1 Offline AI model → 2 Health guide → 3 Groq key → All set.
 * Every step can be skipped; the last screen says in plain words what works with what is installed.
 * [startAt] opens the wizard on a given step (the Home banner opens the first unfinished one).
 */
@Composable
fun ArogyaSetupWizard(
    hindi: Boolean, ai: ArogyaVisitAi?, knowledgeReady: Boolean, sampleLoaded: Boolean,
    onImportKnowledge: (Uri) -> Unit, onLoadSample: () -> Unit, onRefreshKnowledge: () -> Unit,
    onDone: () -> Unit, startAt: ArogyaSetupPlan.Step? = null
) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val kbReady by rememberUpdatedState(knowledgeReady)
    // 0 welcome · 1 models · 2 guide · 3 key · 4 all set
    var page by remember { mutableStateOf(when (startAt) { ArogyaSetupPlan.Step.MODELS -> 1; ArogyaSetupPlan.Step.GUIDE -> 2; ArogyaSetupPlan.Step.KEY -> 3; null -> 0 }) }
    var status by remember { mutableStateOf(ArogyaSetupPlan.Status(false, false, false)) }
    suspend fun refresh() {
        val g = withContext(Dispatchers.IO) { (ai?.guideVersion() ?: -1) >= 1 } || kbReady
        status = withContext(Dispatchers.IO) { ArogyaSetup.status(context, g) }
    }
    LaunchedEffect(page, kbReady) { refresh() }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp)) {
                // Header: step bars (like phone setup), title.
                if (page in 1..3) {
                    Text(tr("Step $page of 3", "कदम $page / 3"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        (1..3).forEach { i -> Box(Modifier.weight(1f).height(5.dp).background(
                            if (i <= page) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(3.dp))) }
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (page) {
                        0 -> WelcomePage(hindi)
                        1 -> if (ArogyaFlags.googleHybrid) GeminiPage(hindi, cloud = false) else ModelsPage(hindi, status.models) { scope.launch { refresh() } }
                        2 -> GuidePage(hindi, ai, status.guide, onImportKnowledge, onRefreshKnowledge) { scope.launch { refresh() } }
                        3 -> if (ArogyaFlags.googleHybrid) GeminiPage(hindi, cloud = true) else KeyPage(hindi, status.key) { scope.launch { refresh() } }
                        else -> DonePage(hindi, status)
                    }
                }
                Spacer(Modifier.height(10.dp))
                // Footer: Skip (always allowed) and the main button.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    when (page) {
                        0 -> {
                            TextButton(onClick = { ArogyaSetup.markDone(context); if (!sampleLoaded) runCatching { onLoadSample() }; onDone() }) { Text(tr("Skip for now", "अभी छोड़ें")) }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { page = 1 }) { Text(tr("Start setup", "सेटअप शुरू करें")) }
                        }
                        in 1..3 -> {
                            val done = when (page) { 1 -> status.models; 2 -> status.guide; else -> status.key }
                            if (!done) TextButton(onClick = { page++ }) { Text(tr("Skip", "छोड़ें")) }
                            Spacer(Modifier.weight(1f))
                            Button(onClick = { page++ }, enabled = true) { Text(if (page == 3) tr("Finish →", "पूरा करें →") else tr("Next →", "आगे →")) }
                        }
                        else -> Button(onClick = {
                            ArogyaSetup.markDone(context)
                            if (!sampleLoaded) runCatching { onLoadSample() }
                            onRefreshKnowledge()
                            Log.i("ArogyaDemo", "AROGYA_SETUP done models=${status.models} guide=${status.guide} key=${status.key}")
                            onDone()
                        }, modifier = Modifier.fillMaxWidth()) { Text(tr("Open ArogyaDoot", "ArogyaDoot खोलें")) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepIcon(emoji: String) {
    Box(Modifier.size(72.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) { Text(emoji, fontSize = 34.sp) }
}

@Composable
private fun DoneBadge(text: String) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE6F4EA)), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(30.dp).background(SetupGreen, CircleShape), contentAlignment = Alignment.Center) { Text("✓", color = Color.White, fontWeight = FontWeight.Bold) }
            Spacer(Modifier.width(10.dp)); Text(text, color = Color(0xFF0D5C26), fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WelcomePage(hindi: Boolean) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    Spacer(Modifier.height(24.dp))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Image(painterResource(R.drawable.pramaan_avatar), contentDescription = "ArogyaDoot", modifier = Modifier.size(132.dp))
        Text("ArogyaDoot", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(tr("Set up in 3 quick steps", "3 आसान कदमों में तैयार करें"), style = MaterialTheme.typography.titleMedium)
        Text(tr("Each step can be skipped. Registers, visit forms and danger checks work from the start, even with no internet.",
            "हर कदम छोड़ा जा सकता है। रजिस्टर, विज़िट फ़ॉर्म और खतरे की जाँच शुरू से, बिना इंटरनेट भी चलते हैं।"),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.height(8.dp))
    (if (ArogyaFlags.googleHybrid) listOf(
        Triple("📱", tr("Gemini Nano on this phone", "इस फ़ोन पर Gemini Nano"), tr("Offline AI through Firebase AI Logic · managed by Android (AICore)", "Firebase AI Logic से ऑफ़लाइन AI · Android (AICore) संभालता है")),
        Triple("📚", tr("Health guide", "स्वास्थ्य गाइड"), tr("Official ASHA guides · comes with the app", "आधिकारिक आशा गाइड · ऐप के साथ आती है")),
        Triple("☁", tr("Gemini in the cloud", "क्लाउड में Gemini"), tr("Used when there is internet · no key needed", "इंटरनेट होने पर · किसी key की ज़रूरत नहीं")))
    else listOf(Triple("📦", tr("Offline AI model", "ऑफ़लाइन AI मॉडल"), tr("Gemini Nano · ${ArogyaSetupPlan.gb(ArogyaSetupPlan.GEMMA_BYTES)} · AI on the phone, no internet needed", "Gemini Nano · ${ArogyaSetupPlan.gb(ArogyaSetupPlan.GEMMA_BYTES)} · बिना इंटरनेट फ़ोन पर AI")),
        Triple("📚", tr("Health guide", "स्वास्थ्य गाइड"), tr("Official ASHA guides · comes with the app", "आधिकारिक आशा गाइड · ऐप के साथ आती है")),
        Triple("🔑", tr("Gemini AI key (optional)", "Gemini AI key (वैकल्पिक)"), tr("Better answers online with Gemini (cloud)", "Gemini (cloud) से बेहतर ऑनलाइन जवाब"))))
        .forEachIndexed { i, (e, t, d) ->
            Card(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(e, fontSize = 26.sp); Spacer(Modifier.width(12.dp))
                    Column { Text("${i + 1}. $t", fontWeight = FontWeight.Bold); Text(d, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
}

@Composable
private fun ModelsPage(hindi: Boolean, installed: Boolean, onChanged: () -> Unit) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = ArogyaSetupPlan.GEMMA_FILE
    var wifiOnly by remember { mutableStateOf(true) }
    var dl by remember { mutableStateOf(ArogyaSetupDownload.query(context, name)) }
    var speed by remember { mutableStateOf(0L) }
    var installing by remember { mutableStateOf(false) }
    var installMsg by remember { mutableStateOf("") }
    var installPct by remember { mutableStateOf(0) }
    var autoInstalledId by remember { mutableStateOf(-1L) }
    var notice by remember { mutableStateOf("") }
    // Fresh values for the download-following loop below (LaunchedEffect(Unit) would hold stale ones).
    val installingNow by rememberUpdatedState(installing)
    val installedNow by rememberUpdatedState(installed)
    val wifiOnlyNow by rememberUpdatedState(wifiOnly)
    var error by remember { mutableStateOf("") }
    val free = remember { (context.getExternalFilesDir(null) ?: context.filesDir).usableSpace }
    fun install(uri: Uri, fromDownload: Boolean) {
        if (installing) return
        installing = true; error = ""; installMsg = tr("Installing the Gemini Nano model…", "Gemini Nano मॉडल इंस्टॉल हो रहा है…")
        scope.launch {
            try {
                if (fromDownload) {
                    val bytes = withContext(Dispatchers.IO) { ArogyaSetupDownload.file(context, name).length() }
                    Log.i("ArogyaDemo", "AROGYA_SETUP_DOWNLOAD complete name=$name bytes=$bytes")
                    if (!ArogyaSetupPlan.gemmaDownloadComplete(bytes)) {
                        error = tr("The download looks incomplete, so it was not installed. Start the download again.",
                            "डाउनलोड अधूरा लगता है, इसलिए इंस्टॉल नहीं किया। डाउनलोड फिर से शुरू करें।")
                        Log.w("ArogyaDemo", "AROGYA_SETUP_DOWNLOAD incomplete name=$name bytes=$bytes expected=${ArogyaSetupPlan.GEMMA_BYTES}")
                        return@launch
                    }
                }
                // Verify the bundle before install: the exact Gemma file name and the full ~2 GB size.
                val pickedName = if (fromDownload) name else withContext(Dispatchers.IO) {
                    runCatching { context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cur -> if (cur.moveToFirst()) cur.getString(0) else null } }.getOrNull() ?: name
                }
                if (!ArogyaSetupPlan.gemmaFileNameOk(pickedName)) {
                    Log.w("ArogyaDemo", "AROGYA_SETUP_DOWNLOAD not_gemma name=$pickedName")
                    if (fromDownload) { ArogyaSetupDownload.finish(context, name); dl = null }
                    error = tr("This file is not a .litertlm model bundle, so it was not installed.", "यह फ़ाइल .litertlm मॉडल बंडल नहीं है, इसलिए इंस्टॉल नहीं की।")
                    return@launch
                }
                if (!fromDownload) {
                    val pickedBytes = withContext(Dispatchers.IO) { runCatching { context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } }.getOrNull() ?: -1L }
                    if (pickedBytes < ArogyaSetupPlan.bundleMinBytes(pickedName)) {
                        Log.w("ArogyaDemo", "AROGYA_SETUP_DOWNLOAD incomplete name=$pickedName bytes=$pickedBytes expected=${ArogyaSetupPlan.bundleMinBytes(pickedName)}")
                        error = tr("This file looks incomplete (smaller than a model bundle should be), so it was not installed.", "यह फ़ाइल अधूरी लगती है (मॉडल बंडल से छोटी), इसलिए इंस्टॉल नहीं की।")
                        return@launch
                    }
                }
                // An HTML error page must never be installed as the bundle.
                val head: ByteArray? = withContext(Dispatchers.IO) {
                    runCatching {
                        if (fromDownload) ArogyaSetupDownload.file(context, name).inputStream().use { headBytes(it) }
                        else context.contentResolver.openInputStream(uri)?.use { headBytes(it) }
                    }.getOrNull()
                }
                if (head != null && ArogyaSetupPlan.looksLikeHtml(head)) {
                    val html = head != null && ArogyaSetupPlan.looksLikeHtml(head)
                    Log.w("ArogyaDemo", "AROGYA_SETUP_DOWNLOAD not_a_zip name=$name html=$html")
                    if (fromDownload) { ArogyaSetupDownload.finish(context, name); dl = null }
                    error = if (html) tr("The download was an error page, not the Gemini Nano bundle. Start the download again.",
                        "डाउनलोड Gemini Nano बंडल नहीं, एक error पेज था। डाउनलोड फिर से शुरू करें।")
                    else tr("This file is not the Gemini Nano bundle, so it was not installed.",
                        "यह फ़ाइल Gemini Nano बंडल नहीं है, इसलिए इंस्टॉल नहीं की।")
                    return@launch
                }
                installMsg = tr("Installing the Gemini Nano model…", "Gemini Nano मॉडल इंस्टॉल हो रहा है…"); ArogyaSetup.installGemma(context, uri, pickedName) { installPct = it }
                val ok = withContext(Dispatchers.IO) { ArogyaSetup.gemmaInstalled(context) }
                Log.i("ArogyaDemo", "AROGYA_SETUP models_install ok=$ok")
                if (ok) { if (fromDownload) ArogyaSetupDownload.finish(context, name); dl = null }
                else error = tr("The Gemini Nano model did not install. Check free space and try again.", "Gemini Nano मॉडल इंस्टॉल नहीं हुआ। खाली जगह जाँचकर फिर कोशिश करें।")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                error = tr("Install stopped: ", "इंस्टॉल रुका: ") + (e.message ?: "").take(160)
            } finally { installing = false; onChanged() }
        }
    }
    // Follow the download; when it finishes, install straight away (like a game's resource download).
    LaunchedEffect(Unit) {
        var lastBytes = -1L; var lastT = 0L
        while (true) {
            val s = withContext(Dispatchers.IO) { ArogyaSetupDownload.query(context, name) }
            dl = s
            if (s != null && s.running && ArogyaSetupDownload.source(context, name) == 0) notice = ""
            if (s != null) {
                val now = System.currentTimeMillis()
                if (lastBytes >= 0 && now > lastT && s.done >= lastBytes) speed = ((s.done - lastBytes) * 1000 / (now - lastT)).let { if (speed == 0L) it else (speed * 3 + it) / 4 }
                lastBytes = s.done; lastT = now
                if (s.ok && !installingNow && !installedNow) {
                    // One auto-install per finished download (content link first, like the guide page):
                    // without the id guard a failed install would re-copy the 2 GB bundle every 800 ms.
                    val id = ArogyaSetupDownload.savedId(context, name)
                    if (id != autoInstalledId) { autoInstalledId = id; install(ArogyaSetupDownload.contentUri(context, name) ?: Uri.fromFile(ArogyaSetupDownload.file(context, name)), true) }
                }
                if (s.failed && !installingNow && !installedNow) {
                    // Gemma has one source. (The retired Meta models zip and its standby link are gone.)
                    notice = ""
                    error = tr("Download failed: ", "डाउनलोड नहीं हुआ: ") + s.reason +
                        tr(". Check the connection and try again, or choose the file below if you already have it.", "। कनेक्शन जाँचकर फिर कोशिश करें, या फ़ाइल पहले से हो तो नीचे से चुनें।")
                }
            }
            delay(800)
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) install(u, false) }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StepIcon("📦")
        Text(tr("Offline AI model", "ऑफ़लाइन AI मॉडल"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(tr("Gemini Nano on the phone, so it can answer, read photos and fill forms with no internet.",
            "फ़ोन पर Gemini Nano, ताकि यह बिना इंटरनेट जवाब दे, फ़ोटो पढ़े और फ़ॉर्म भरे।"), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
    VoiceSetupCard(hindi)
    if (installed) {
        DoneBadge(tr("Done — offline AI models are installed", "हो गया — ऑफ़लाइन AI मॉडल इंस्टॉल हैं"))
        VoiceCheckCard(hindi)
        return
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row { Text(tr("Download size", "डाउनलोड"), Modifier.weight(1f)); Text(ArogyaSetupPlan.gb(ArogyaSetupPlan.GEMMA_BYTES), fontWeight = FontWeight.Bold) }
            val enough = free >= ArogyaSetupPlan.gemmaFreeNeeded()
            Row { Text(tr("Free space on phone", "फ़ोन में खाली जगह"), Modifier.weight(1f))
                Text(ArogyaSetupPlan.gb(free) + if (enough) " ✓" else " ✗", fontWeight = FontWeight.Bold, color = if (enough) SetupGreen else MaterialTheme.colorScheme.error) }
            if (!enough) Text(tr("Needs about ${ArogyaSetupPlan.gb(ArogyaSetupPlan.gemmaFreeNeeded())} free while installing (the download is deleted afterwards). Free some space, or skip this step.",
                "इंस्टॉल के समय लगभग ${ArogyaSetupPlan.gb(ArogyaSetupPlan.gemmaFreeNeeded())} खाली जगह चाहिए (बाद में डाउनलोड हट जाता है)। जगह खाली करें या यह कदम छोड़ें।"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            val s = dl
            when {
                installing -> {
                    Text(installMsg.ifBlank { tr("Installing…", "इंस्टॉल हो रहा है…") }, style = MaterialTheme.typography.bodySmall)
                    if (installPct in 1..99) LinearProgressIndicator(progress = { installPct / 100f }, modifier = Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(tr("Keep the app open until this finishes.", "पूरा होने तक ऐप खुला रखें।"), style = MaterialTheme.typography.labelSmall)
                }
                s != null && s.running -> {
                    val total = if (s.total > 0) s.total else ArogyaSetupPlan.GEMMA_BYTES
                    LinearProgressIndicator(progress = { (s.done.toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp))
                    Text("${(s.done * 100 / total).coerceIn(0, 100)}% · " + ArogyaSetupPlan.progressLine(s.done, total, speed, hindi), style = MaterialTheme.typography.bodySmall)
                    if (s.reason.isNotBlank()) Text(if (s.waitingForWifi) tr("Waiting for Wi-Fi — connect to Wi-Fi, or untick \"Wi-Fi only\" and start again.", "Wi-Fi का इंतज़ार — Wi-Fi जोड़ें, या \"सिर्फ़ Wi-Fi\" हटाकर फिर शुरू करें।") else s.reason,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                    Text(tr("You can leave this screen — the download continues in the background and shows a notification.", "आप यह स्क्रीन छोड़ सकती हैं — डाउनलोड पीछे चलता रहेगा और सूचना दिखेगी।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { ArogyaSetupDownload.cancel(context, name); dl = null; speed = 0 }) { Text(tr("Cancel download", "डाउनलोड रोकें")) }
                }
                else -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(wifiOnly, { wifiOnly = it }); Text(tr("Download on Wi-Fi only (recommended)", "सिर्फ़ Wi-Fi पर डाउनलोड करें (सुझाव)"), style = MaterialTheme.typography.bodyMedium)
                    }
                    Button(onClick = {
                        error = ""
                        runCatching { ArogyaSetupDownload.start(context, ArogyaSetupPlan.GEMMA_URL_PRIMARY, ArogyaSetupPlan.GEMMA_FILE, tr("ArogyaDoot — Gemini Nano model", "ArogyaDoot — Gemini Nano मॉडल"), wifiOnly) }
                            .onFailure { error = tr("Could not start the download: ", "डाउनलोड शुरू नहीं हुआ: ") + it.message }
                        speed = 0
                    }, enabled = enough, modifier = Modifier.fillMaxWidth()) { Text(tr("⬇ Download and install", "⬇ डाउनलोड और इंस्टॉल करें")) }
                }
            }
            if (notice.isNotBlank()) Text(notice, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Already have the file?", "फ़ाइल पहले से है?"), fontWeight = FontWeight.Bold)
            Text(tr("Choose a .litertlm model file from the phone (${ArogyaSetupPlan.GEMMA_FILE}, or another such as gemma-4-E2B-it.litertlm). It replaces the current phone model.", "फ़ोन से .litertlm मॉडल फ़ाइल चुनें (${ArogyaSetupPlan.GEMMA_FILE}, या gemma-4-E2B-it.litertlm जैसी दूसरी)। यह मौजूदा फ़ोन मॉडल की जगह लेगी।"), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { runCatching { pick.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) } }, enabled = !installing) { Text(tr("📂 Choose file", "📂 फ़ाइल चुनें")) }
        }
    }
}

@Composable
private fun GuidePage(hindi: Boolean, ai: ArogyaVisitAi?, installed: Boolean, onImportKnowledge: (Uri) -> Unit, onRefreshKnowledge: () -> Unit, onChanged: () -> Unit) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val name = ArogyaSetupPlan.GUIDE_FILE
    var phase by remember { mutableStateOf("") }      // "", "bundled", "download", "importing", "failed"
    var dl by remember { mutableStateOf<ArogyaSetupDownload.State?>(null) }
    var error by remember { mutableStateOf("") }
    val nowInstalled by rememberUpdatedState(installed)
    suspend fun waitForGuide(seconds: Int): Boolean {
        repeat(seconds) {
            if (nowInstalled || withContext(Dispatchers.IO) { (ai?.guideVersion() ?: -1) >= 1 }) { onRefreshKnowledge(); onChanged(); return true }
            delay(1000)
        }
        return false
    }
    // 1st choice: the guide that comes inside the app. Online only if that does not install.
    LaunchedEffect(Unit) {
        if (installed || phase.isNotBlank()) return@LaunchedEffect
        phase = "bundled"
        val uri = ArogyaSetup.bundledGuideV2Uri(context)
        if (uri != null) { onImportKnowledge(uri); if (waitForGuide(90)) { phase = ""; return@LaunchedEffect } }
        Log.w("ArogyaDemo", "AROGYA_SETUP guide bundled install did not finish — offering download")
        phase = "failed"
    }
    // Follow an online download of the guide, then install it.
    LaunchedEffect(phase) {
        if (phase != "download") return@LaunchedEffect
        while (true) {
            val s = withContext(Dispatchers.IO) { ArogyaSetupDownload.query(context, name) }; dl = s
            if (s?.ok == true) {
                phase = "importing"
                val u = ArogyaSetupDownload.contentUri(context, name) ?: Uri.fromFile(ArogyaSetupDownload.file(context, name))
                onImportKnowledge(u)
                if (waitForGuide(90)) { phase = ""; ArogyaSetupDownload.finish(context, name) } else { phase = "failed"; error = tr("The downloaded guide did not install.", "डाउनलोड हुई गाइड इंस्टॉल नहीं हुई।") }
                return@LaunchedEffect
            }
            if (s == null || s.failed) { phase = "failed"; error = tr("Download failed", "डाउनलोड नहीं हुआ") + (s?.reason?.let { ": $it" } ?: ""); return@LaunchedEffect }
            delay(700)
        }
    }

    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StepIcon("📚")
        Text(tr("Health guide", "स्वास्थ्य गाइड"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(tr("The official ASHA guides ArogyaDoot answers from, with the source page for every answer.", "आधिकारिक आशा गाइड जिनसे ArogyaDoot जवाब देता है, हर जवाब के स्रोत पेज के साथ।"),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = true, onCheckedChange = null)
            Column(Modifier.weight(1f)) {
                Text(tr("ASHA Health Guide (English + Hindi)", "आशा स्वास्थ्य गाइड (अंग्रेज़ी + हिंदी)"), fontWeight = FontWeight.Bold)
                Text(tr("Official MoHFW / NHM guides · ${ArogyaSetupPlan.mb(ArogyaSetupPlan.GUIDE_BYTES)} · comes with the app", "आधिकारिक MoHFW / NHM गाइड · ${ArogyaSetupPlan.mb(ArogyaSetupPlan.GUIDE_BYTES)} · ऐप के साथ"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(if (installed) "✓" else "", color = SetupGreen, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        }
    }
    when {
        installed -> DoneBadge(tr("Done — the health guide is installed", "हो गया — स्वास्थ्य गाइड इंस्टॉल है"))
        phase == "bundled" || phase == "importing" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (phase == "bundled") tr("Installing the guide that comes with the app…", "ऐप के साथ आई गाइड इंस्टॉल हो रही है…") else tr("Installing the downloaded guide…", "डाउनलोड हुई गाइड इंस्टॉल हो रही है…"))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        phase == "download" -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val s = dl; val total = s?.total?.takeIf { it > 0 } ?: ArogyaSetupPlan.GUIDE_BYTES
            Text(tr("Downloading the guide…", "गाइड डाउनलोड हो रही है…"))
            LinearProgressIndicator(progress = { ((s?.done ?: 0L).toFloat() / total).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text(ArogyaSetupPlan.progressLine(s?.done ?: 0, total, 0, hindi) + (s?.reason?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
        }
        else -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("The built-in guide did not install. Download it from the internet instead (${ArogyaSetupPlan.mb(ArogyaSetupPlan.GUIDE_BYTES)}).",
                    "ऐप वाली गाइड इंस्टॉल नहीं हुई। इंटरनेट से डाउनलोड करें (${ArogyaSetupPlan.mb(ArogyaSetupPlan.GUIDE_BYTES)})।"))
                if (error.isNotBlank()) Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Button(onClick = {
                    error = ""
                    runCatching { ArogyaSetupDownload.start(context, ArogyaSetupPlan.GUIDE_URL, name, tr("ArogyaDoot — health guide", "ArogyaDoot — स्वास्थ्य गाइड"), false) }
                        .onSuccess { phase = "download" }.onFailure { error = it.message.orEmpty() }
                }, modifier = Modifier.fillMaxWidth()) { Text(tr("⬇ Download the guide", "⬇ गाइड डाउनलोड करें")) }
                OutlinedButton(onClick = { scope.launch { phase = "bundled"; ArogyaSetup.bundledGuideV2Uri(context)?.let { onImportKnowledge(it) }
                    phase = if (waitForGuide(90)) "" else "failed" } }, modifier = Modifier.fillMaxWidth()) { Text(tr("Try the built-in guide again", "ऐप वाली गाइड फिर आज़माएँ")) }
            }
        }
    }
}

@Composable
private fun KeyPage(hindi: Boolean, saved: Boolean, onChanged: () -> Unit) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var offerSaveAnyway by remember { mutableStateOf(false) }
    /** True when the key was stored and reads back (secure-storage failures no longer crash the app). */
    fun save(k: String): Boolean {
        val stored = FixSightRuntimeGraph.get(context).updateGroqKey(k)   // encrypted Groq key + the answer engine updated at once
        onChanged()
        return stored
    }
    val saveFailed = tr("The key works, but this phone could not store it securely. Try again; if it keeps failing, restart the phone.",
        "Key चल रही है, पर यह फ़ोन उसे सुरक्षित सेव नहीं कर पाया। फिर कोशिश करें; बार-बार हो तो फ़ोन रीस्टार्ट करें।")
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StepIcon("🔑")
        Text(tr("Gemini AI key (optional)", "Gemini AI key (वैकल्पिक)"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(tr("With a key, ArogyaDoot gives better answers online with Qwen on Groq, plus photo reading. Without it, everything runs on the phone.",
            "Key से ArogyaDoot ऑनलाइन Gemini पर Gemini (cloud) से बेहतर जवाब देता है, साथ में फ़ोटो पढ़ना। इसके बिना सब फ़ोन पर चलता है।"),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
    if (saved && result.isBlank()) DoneBadge(tr("Done — a Groq key is saved", "हो गया — Groq key सेव है"))
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("1. No key yet? Create one free on Groq's site, then copy it.", "1. Key नहीं है? Groq की साइट पर मुफ़्त बनाएँ, फिर कॉपी करें।"), fontWeight = FontWeight.Bold)
            OutlinedButton(onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(ArogyaSetupPlan.KEY_PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                modifier = Modifier.fillMaxWidth()) { Text(tr("🔗 Create a free key at console.groq.com", "🔗 console.groq.com पर मुफ़्त key बनाएँ")) }
            Text(tr("2. Paste the key here and test it.", "2. Key यहाँ चिपकाएँ और जाँचें।"), fontWeight = FontWeight.Bold)
            OutlinedTextField(key, { key = it.trim(); result = ""; ok = false; offerSaveAnyway = false }, label = { Text(if (saved) tr("Replace saved key", "सेव key बदलें") else tr("Gemini API key", "Gemini API key")) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) tr("Hide", "छिपाएँ") else tr("Show", "दिखाएँ")) } })
            Button(onClick = {
                val problem = ArogyaSetupPlan.keyProblem(key, hindi)
                if (problem != null) { result = problem; ok = false; return@Button }
                testing = true; result = ""; offerSaveAnyway = false
                scope.launch {
                    val k = key
                    val outcome: Pair<Boolean, String> = withContext(Dispatchers.IO) {
                        if (!MetaOnline.hasInternet(context)) return@withContext false to "offline"
                        try {
                            val groqEp = ArogyaModelEndpoints.byId("groq") ?: error("no Gemini endpoint"); val client = OpenAiCompatibleClient(groqEp, { k }, 25_000)
                            val reply = withTimeoutOrNull(25_000) { client.completeStream("Reply with one word.", "Say OK.", 10) {} }
                            if (reply == null) false to "timeout" else if (reply.isBlank()) false to "empty reply" else true to reply.take(20)
                        } catch (e: CancellationException) { throw e } catch (e: OpenAiCompatibleClient.HttpError) {
                            false to (if (e.code == 401 || e.code == 403) "rejected" else "http ${e.code}")
                        } catch (e: Exception) { false to "error ${e.message?.take(80)}" }
                    }
                    testing = false
                    when {
                        outcome.first -> if (save(k)) { ok = true; key = ""; result = tr("✓ The key works — Gemini (cloud) answered. Saved.", "✓ Key चल रही है — Gemini (cloud) ने जवाब दिया। सेव हो गई।") }
                            else { ok = false; result = saveFailed }
                        outcome.second == "offline" -> { result = tr("No internet right now, so the key cannot be tested.", "अभी इंटरनेट नहीं, इसलिए key जाँची नहीं जा सकती।"); offerSaveAnyway = true }
                        outcome.second == "rejected" -> result = tr("Gemini rejected this key. Copy it again from console.groq.com and paste.", "Gemini ने यह key नहीं मानी। console.groq.com से फिर कॉपी करके चिपकाएँ।")
                        outcome.second == "timeout" -> { result = tr("Gemini did not reply in 25 s (weak signal?).", "Gemini ने 25 सेकंड में जवाब नहीं दिया (कमज़ोर सिग्नल?)।"); offerSaveAnyway = true }
                        else -> { result = tr("The test did not work: ", "जाँच नहीं हुई: ") + outcome.second; offerSaveAnyway = true }
                    }
                    Log.i("ArogyaDemo", "AROGYA_SETUP key_test ok=${outcome.first} why=${if (outcome.first) "ok" else outcome.second.take(30)}")
                }
            }, enabled = !testing && key.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text(if (testing) tr("Testing…", "जाँच रहे हैं…") else tr("Test and save key", "जाँचें और सेव करें")) }
            if (result.isNotBlank()) Text(result, color = if (ok) SetupGreen else MaterialTheme.colorScheme.error, fontWeight = if (ok) FontWeight.Bold else FontWeight.Normal)
            if (offerSaveAnyway) OutlinedButton(onClick = {
                if (save(key)) { key = ""; offerSaveAnyway = false; ok = true; result = tr("Saved. It will be used when there is internet.", "सेव हो गई। इंटरनेट होने पर इस्तेमाल होगी।") }
                else { ok = false; result = tr("This phone could not store the key securely. Try again; if it keeps failing, restart the phone.", "यह फ़ोन key सुरक्षित सेव नहीं कर पाया। फिर कोशिश करें; बार-बार हो तो फ़ोन रीस्टार्ट करें।") }
            }) {
                Text(tr("Save without testing", "बिना जाँचे सेव करें")) }
            Text(tr("🔒 Stored encrypted on this phone only. Before text is sent online, the visit's names and any phone or Aadhaar numbers are removed. Card, register and patient photos never leave the phone.",
                "🔒 सिर्फ़ इसी फ़ोन पर सुरक्षित (एन्क्रिप्टेड)। ऑनलाइन भेजने से पहले विज़िट के नाम और फ़ोन/आधार नंबर हटाए जाते हैं। कार्ड, रजिस्टर और मरीज़ की फ़ोटो फ़ोन से बाहर नहीं जाती।"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DonePage(hindi: Boolean, s: ArogyaSetupPlan.Status) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val sum = ArogyaSetupPlan.summary(s, hindi)
    Spacer(Modifier.height(16.dp))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(84.dp).background(if (s.complete) SetupGreen else MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
            Text(if (s.complete) "✓" else "${s.doneCount}/3", color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
        }
        Text(sum.headline, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(s.models to tr("Offline AI model (Gemini Nano)", "ऑफ़लाइन AI मॉडल (Gemini Nano)"),
                s.guide to tr("ASHA Health Guide", "आशा स्वास्थ्य गाइड"),
                s.key to tr("Gemini AI key (Gemini (cloud))", "Gemini AI key (Gemini (cloud))")).forEach { (done, label) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(24.dp).background(if (done) SetupGreen else MaterialTheme.colorScheme.surfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                        Text(if (done) "✓" else "–", color = if (done) Color.White else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.width(10.dp))
                    Text(label + if (done) "" else tr(" — skipped", " — छोड़ा"), color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    Text(sum.offline, style = MaterialTheme.typography.bodyMedium)
    Text(sum.online, style = MaterialTheme.typography.bodyMedium)
    if (sum.tip.isNotBlank()) Text(sum.tip, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}


/**
 * BuildHybridAI 2026 (competition copy): setup step for Firebase AI Logic. [cloud] = false: Gemini Nano on this phone
 * (status, download, warm-up, a test answer offline); true: Gemini in the cloud (a test answer online).
 */
@Composable
private fun GeminiPage(hindi: Boolean, cloud: Boolean) {
    fun tr(en: String, hi: String) = if (hindi) hi else en
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nano by remember { mutableStateOf("…") }
    var modelName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf(listOf<String>()) }
    val ready = ArogyaFirebaseHybrid.isReady() || ArogyaFirebaseHybrid.init(context)
    LaunchedEffect(cloud) { if (ready && !cloud) { nano = ArogyaFirebaseHybrid.pickNanoOption(); modelName = ArogyaFirebaseHybrid.nanoModelName() } }
    Spacer(Modifier.height(12.dp))
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StepIcon(if (cloud) "☁" else "📱")
        Text(if (cloud) tr("Gemini in the cloud", "क्लाउड में Gemini") else tr("Gemini Nano on this phone", "इस फ़ोन पर Gemini Nano"),
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(if (cloud) tr("When there is internet, Firebase AI Logic can use Gemini (${ArogyaFirebaseHybrid.cloudModel()}). Patient details from photos, cards and attachments never go to the cloud.",
                "इंटरनेट होने पर Firebase AI Logic Gemini (${ArogyaFirebaseHybrid.cloudModel()}) का उपयोग कर सकता है। फ़ोटो, कार्ड और अटैचमेंट की मरीज़ जानकारी कभी क्लाउड पर नहीं जाती।")
            else tr("Answers, card reading and forms work with no internet. Android manages the model (AICore); it is shared with other apps.",
                "बिना इंटरनेट जवाब, कार्ड पढ़ना और फ़ॉर्म। मॉडल Android (AICore) संभालता है; दूसरे ऐप्स के साथ साझा।"),
            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
    }
    if (!ready) { Text(tr("Firebase is not set up in this build: ", "इस बिल्ड में Firebase सेट नहीं है: ") + ArogyaFirebaseHybrid.lastError, color = MaterialTheme.colorScheme.error); return }
    if (!cloud) {
        Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(14.dp)) {
            Text(tr("Status: ", "स्थिति: ") + when (nano) {
                "AVAILABLE" -> tr("ready on this phone ✓", "इस फ़ोन पर तैयार ✓")
                "DOWNLOADABLE" -> tr("can be downloaded", "डाउनलोड किया जा सकता है")
                "DOWNLOADING" -> tr("downloading…", "डाउनलोड हो रहा है…")
                "UNAVAILABLE" -> tr("not supported on this phone (cloud Gemini will be used when online)", "इस फ़ोन पर उपलब्ध नहीं (इंटरनेट पर क्लाउड Gemini)")
                else -> nano
            }, fontWeight = FontWeight.Bold)
            if (modelName.isNotBlank()) Text(tr("Model: ", "मॉडल: ") + modelName, style = MaterialTheme.typography.bodySmall)
        } }
        if (nano == "DOWNLOADABLE" || nano == "DOWNLOADING") Button(enabled = !busy, onClick = { scope.launch {
            busy = true
            runCatching { ArogyaFirebaseHybrid.downloadNano { ev -> lines = (lines + ev).takeLast(4) } }
                .onFailure { lines = lines + (tr("Download failed: ", "डाउनलोड नहीं हुआ: ") + it.message) }
            nano = ArogyaFirebaseHybrid.nanoStatus(); busy = false
        } }, modifier = Modifier.fillMaxWidth()) { Text(tr("Download Gemini Nano", "Gemini Nano डाउनलोड करें")) }
    }
    OutlinedButton(enabled = !busy, onClick = { scope.launch {
        busy = true; lines = listOf(tr("Asking Gemini…", "Gemini से पूछ रहे हैं…"))
        val q = tr("In 3 short numbered steps, what should an ASHA worker do for a newborn baby who is cold to touch?",
            "3 छोटे बिंदुओं में बताइए: नवजात शिशु का शरीर ठंडा हो तो आशा कार्यकर्ता क्या करे?")
        if (!cloud) ArogyaFirebaseHybrid.warmUp()
        val r = runCatching { withContext(Dispatchers.IO) {
            ArogyaFirebaseHybrid.generate(q, if (cloud) ArogyaHybridPolicy.Mode.ONLY_IN_CLOUD else ArogyaHybridPolicy.Mode.ONLY_ON_DEVICE, 512)
        } }
        lines = r.fold({ listOf(it.label + " · " + (it.ms / 100) / 10.0 + " s", it.text.trim()) },
            { listOf(tr("Did not answer: ", "जवाब नहीं मिला: ") + (it.message ?: it.javaClass.simpleName).take(200)) })
        busy = false
    } }, modifier = Modifier.fillMaxWidth()) { Text(if (cloud) tr("Test cloud Gemini", "क्लाउड Gemini जाँचें") else tr("Test Gemini Nano (works offline)", "Gemini Nano जाँचें (बिना इंटरनेट)")) }
    lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
}
