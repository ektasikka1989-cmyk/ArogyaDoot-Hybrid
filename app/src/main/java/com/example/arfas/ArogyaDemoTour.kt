package com.example.arfas

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * Part B: the presenter-controlled walkthrough. No timers, no auto-advance: the live
 * step runs once when a scene opens, narration reads every sentence to the end, and
 * the presenter moves with Back / Replay / Next. It drives the REAL features on the
 * sample village (fictional people). The script data lives in ArogyaDemoScript.kt
 * (pure, host-tested). Nothing is sent to anyone: calls and WhatsApp show a
 * "Demo: not sent" note instead of placing anything.
 */

/**
 * Demo narration over Android TTS: one sentence at a time (per-sentence queue with
 * UtteranceProgressListener), rate 0.9, offline voices preferred. When no offline
 * voice exists for the language it falls back to any voice, labelled online; when no
 * voice exists at all the captions still show and speakAll returns false.
 */
class ArogyaDemoSpeech(private val tts: TextToSpeech?) {
    private var gen = 0
    private val main = Handler(Looper.getMainLooper())
    var voiceLabel = "Android voice"
        private set
    var voiceCloud = false
        private set
    /** The narrator's voice, so Sunita's voice note can use a different one. */
    var voiceName: String? = null
        private set

    fun stop() { gen++; runCatching { tts?.stop() } }

    /** Offline-voice check for Hindi and English: matching locale, no network needed. */
    fun offlineVoices(): Pair<Boolean, Boolean> {
        val vs = runCatching { tts?.voices.orEmpty().toList() }.getOrDefault(emptyList())
        return vs.any { it.locale?.language == "hi" && !it.isNetworkConnectionRequired } to
            vs.any { it.locale?.language == "en" && !it.isNetworkConnectionRequired }
    }

    fun speakAll(context: Context, sentences: List<String>, hindi: Boolean,
                 onSentence: (Int) -> Unit, onDone: () -> Unit): Boolean {
        stop()
        val t = tts ?: return false
        val lang = if (hindi) "hi" else "en"
        val vs = runCatching { t.voices.orEmpty().toList() }.getOrDefault(emptyList())
            .filter { it.locale?.language == lang }
        if (vs.isEmpty()) { Log.w("ArogyaDemo", "AROGYA_DEMO_TTS lang=$lang voices=none"); return false }
        // 23 Nov 2026 (demo recording): the most natural voice (Indian accent, highest quality), not the first by name.
        // 30 Nov 2026: installed offline voices only (ArogyaVoices); the narration never uses network synthesis.
        val pick = ArogyaVoices.pick(context, t, lang) ?: run { Log.w("ArogyaDemo", "AROGYA_DEMO_TTS lang=$lang offline_voice=none"); return false }
        voiceName = pick.name
        voiceCloud = pick.isNetworkConnectionRequired
        voiceLabel = "Android voice (${if (voiceCloud) "online" else "offline"})"
        val g = gen
        Log.i("ArogyaDemo", "AROGYA_DEMO_TTS lang=$lang voice=${pick.name} offline=${!voiceCloud} sentences=${sentences.size}")
        runCatching { t.voice = pick; t.setSpeechRate(0.95f); t.setPitch(1.0f) }
        fun say(i: Int) {
            if (g != gen || i >= sentences.size) return
            main.post { if (g == gen) onSentence(i) }
            runCatching { t.speak(sentences[i], TextToSpeech.QUEUE_FLUSH, ArogyaVoices.offlineParams(), "demo-$g-$i") }
        }
        t.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) {}
            override fun onDone(id: String) {
                val i = id.substringAfterLast("-").toIntOrNull() ?: return
                if (id != "demo-$g-$i") return
                if (i + 1 >= sentences.size) main.post { if (g == gen) onDone() } else say(i + 1)
            }
            override fun onError(id: String) { onDone(id) }
        })
        say(0)
        return true
    }
}

/** Sunita's voice note, made and transcribed by the phone's speech-to-text before the voice screen opens (23 Nov 2026). */
private class DemoPreparedNote(val wf: Int, val hindi: Boolean, val pcm: FloatArray, val sampleVoice: String,
                               val heard: Pair<String, String>?, val sttMs: Long)

@Composable
fun ArogyaDemoTour(ai: ArogyaVisitAi?, queue: ArogyaVisitQueue, visits: List<ArogyaVisit>, hindi: Boolean, tts: TextToSpeech?,
                   onLoadSample: () -> Unit, onClose: () -> Unit, onDeepLink: ((String) -> Unit)? = null) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val speech = remember(tts) { ArogyaDemoSpeech(tts) }
    DisposableEffect(speech) {
        // 24 Nov 2026: leaving a screen, opening a page or the app going to the background stops every voice.
        ArogyaSpeakers.register(speech) { speech.stop() }
        onDispose { ArogyaSpeakers.unregister(speech); speech.stop() }
    }
    var started by remember { mutableStateOf(false) }
    var demoHindi by remember(hindi) { mutableStateOf(hindi) }
    fun tr(en: String, hi: String) = if (demoHindi) hi else en
    val store = remember { ArogyaRegistryStore.get(context) }
    val data by store.state.collectAsState()
    // Three complete workflows; the presenter picks one on the demo home screen.
    var wf by remember { mutableStateOf(2) }
    val scenes = remember(wf) { ArogyaDemoScript.flow(wf) }
    val n = scenes.size
    var scene by remember { mutableStateOf(0) }
    var ready by remember { mutableStateOf(false) }
    var narrate by remember { mutableStateOf(true) }
    var caption by remember { mutableStateOf(-1) }
    var narrDone by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var exitAsk by remember { mutableStateOf(false) }
    var libraryOpen by remember { mutableStateOf(false) }
    var aiWorkOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    // 23 Nov 2026 (demo recording): engine names, timings and the Phone/Cloud switch are hidden unless the presenter asks.
    var techDetails by remember { mutableStateOf(false) }
    // 23 Nov 2026 (project owner, demo recording): the story is told automatically when a screen opens, but every action
    // (playing the note, checking danger signs, asking the guidelines, ...) runs only when the presenter taps its button.
    val manualSteps = remember { setOf("voice", "danger", "anm", "sops", "practice", "refill") }
    var actTick by remember { mutableStateOf(-1) }
    var sopAskText by remember { mutableStateOf("") }
    var sopFollowAsked by remember { mutableStateOf(false) }
    DisposableEffect(techDetails) { ArogyaDemoTech.show = techDetails; onDispose { ArogyaDemoTech.show = true } }
    var liveExpanded by remember { mutableStateOf(false) }
    var tickMark by remember { mutableStateOf(0) }
    var manualJob by remember { mutableStateOf<Job?>(null) }
    var ran by remember { mutableStateOf(setOf<Int>()) }
    var replayTick by remember { mutableStateOf(0) }
    // Results of each scene (real outputs).
    var hero by remember { mutableStateOf<Beneficiary?>(null) }
    var spec by remember { mutableStateOf<FormSpec?>(null) }
    var column by remember { mutableStateOf(0) }
    var filled by remember { mutableStateOf<Map<String, FilledValue>>(emptyMap()) }
    var formModel by remember { mutableStateOf("") }
    var formMs by remember { mutableStateOf(0L) }
    var formConfirmed by remember { mutableStateOf(false) }
    var transcript by remember { mutableStateOf("") }
    var transcriptEngine by remember { mutableStateOf("") }
    var transcriptLive by remember { mutableStateOf(false) }
    // Demo voice note (option B): played aloud in a different voice before the narrator explains the screen.
    var notePlaying by remember { mutableStateOf(false) }
    var noteDone by remember { mutableStateOf(false) }
    var noteFlow by remember { mutableStateOf("") }
    var noteJob by remember { mutableStateOf<Job?>(null) }
    // The voice note being played aloud stops too (it is not text-to-speech).
    DisposableEffect(Unit) { val k = Any(); ArogyaSpeakers.register(k) { noteJob?.cancel() }; onDispose { ArogyaSpeakers.unregister(k) } }
    var dangers by remember { mutableStateOf<List<String>>(emptyList()) }
    var dangersRan by remember { mutableStateOf(false) }
    var sop by remember { mutableStateOf<ArogyaAiResult?>(null) }
    var sopNavDemo by remember { mutableStateOf<SopNavResults?>(null) }
    var sopNavPlan by remember { mutableStateOf<SopNavPlan?>(null) }
    var sopDemoClarification by remember { mutableStateOf("") }
    var selectedSopSource by remember { mutableStateOf<SopNavSource?>(null) }
    var sopFollow by remember { mutableStateOf<ArogyaAiResult?>(null) }
    var sopOnline by remember { mutableStateOf<ArogyaAiResult?>(null) }
    var sopOnlineSkip by remember { mutableStateOf(false) }
    var sopGold by remember { mutableStateOf<ArogyaAiResult?>(null) }
    var anm by remember { mutableStateOf("") }
    var anmModel by remember { mutableStateOf("") }
    var demoMsg by remember { mutableStateOf("") }
    var familyText by remember { mutableStateOf("") }
    var familyModel by remember { mutableStateOf("") }
    // 24 Nov 2026 review: the passage's source (for "open the page") and its Hindi version (made only on tap).
    var familySrc by remember { mutableStateOf<SopNavSource?>(null) }
    var familyHi by remember { mutableStateOf("") }
    var personPreview by remember { mutableStateOf<Beneficiary?>(null) }
    var personMsg by remember { mutableStateOf("") }
    var personAgreed by remember { mutableStateOf(false) }
    var personSaved by remember { mutableStateOf(false) }
    var personDue by remember { mutableStateOf("") }
    var savedSummary by remember { mutableStateOf("") }
    var cardDoc by remember { mutableStateOf<ArogyaDocRender.FilledDoc?>(null) }
    var cardShareBusy by remember { mutableStateOf(false) }
    var guideDocs by remember { mutableStateOf<List<GuideDoc>?>(null) }
    var card by remember { mutableStateOf<ArogyaCardReading?>(null) }
    var cardModel by remember { mutableStateOf("") }
    var cardChecked by remember { mutableStateOf(setOf<Int>()) }
    var cardApplied by remember { mutableStateOf(false) }
    var vaccinesAdded by remember { mutableStateOf<List<String>>(emptyList()) }
    var weightAdded by remember { mutableStateOf("") }
    var medScan by remember { mutableStateOf<MedScan?>(null) }
    var medEngine by remember { mutableStateOf("") }
    var medMs by remember { mutableStateOf(0L) }
    var medOcrLen by remember { mutableStateOf(0) }
    var medMatched by remember { mutableStateOf("") }
    var medSaved by remember { mutableStateOf(false) }
    var samBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var samMsg by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf(false) }
    var savedVisit by remember { mutableStateOf<ArogyaVisit?>(null) }
    var savedReferral by remember { mutableStateOf("") }
    var shareMsg by remember { mutableStateOf("") }
    var quizItems by remember { mutableStateOf<List<ArogyaQuizItem>>(emptyList()) }
    var quizChoice by remember { mutableStateOf<Map<Int, Int>>(emptyMap()) }
    var quizModel by remember { mutableStateOf("") }
    var quizMs by remember { mutableStateOf(0L) }
    var openSource by remember { mutableStateOf<ArogyaSource?>(null) }
    var sourceErr by remember { mutableStateOf("") }
    var photoFor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    var shotUri by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<Uri?>(null) }
    val ticks = remember { mutableStateListOf<ArogyaAiTick>() }
    // What this run changed: shown on the save and "Everything updated" screens (real values from the store).
    var updates by remember { mutableStateOf<List<String>>(emptyList()) }
    var stockBefore by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var stockDelta by remember { mutableStateOf<List<String>>(emptyList()) }
    var refillText by remember { mutableStateOf("") }
    // "Open to check": per screen, the records this run wrote, each opened in the real document viewer.
    var opensBy by remember { mutableStateOf<Map<String, List<Pair<String, String>>>>(emptyMap()) }
    var viewDoc by remember { mutableStateOf<Pair<String, ArogyaDocRender.FilledDoc>?>(null) }
    var formNote by remember { mutableStateOf("") }
    var personEngine by remember { mutableStateOf("") }
    // The photo just read, kept so the ASHA can have it read again online when the phone's reading was incomplete.
    var personFields by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var personOcr by remember { mutableStateOf("") }
    var personPhoto by remember { mutableStateOf<Pair<Bitmap, List<ArogyaTableOcr.Line>>?>(null) }
    var medPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var onlineBusy by remember { mutableStateOf(false) }
    var onlineNote by remember { mutableStateOf("") }
    fun secs(ms: Long) = if (ms < 1000) tr("<1 s", "<1 से.") else tr("${ms / 1000} s", "${ms / 1000} से.")
    val online = MetaOnline.hasInternet(context)
    fun lines(): List<String> = if (scene >= n) listOf(tr("The demo is complete. Thank you.", "डेमो पूरा हुआ। धन्यवाद।"))
        else if (demoHindi) scenes[scene].narrationHi else scenes[scene].narration

    // Navigation: stop narration and any running work cleanly, then move.
    // Demo UI pass: Local | Cloud toggle on AI scenes (the same setting as Home's Offline | Online).
    var cloudMode by remember { mutableStateOf(ArogyaCloud.cloudFirst(context)) }
    // Item 7 + 9: Neha's card as it was when this demo run started (Start rebuilds the sample
    // village, so every run begins from the same card); the demo view highlights what changed.
    var cardBeforeHtml by remember { mutableStateOf("") }
    var cardChanged by remember { mutableStateOf(-1) }
    val aiScenes = remember { setOf("addperson", "voice", "anm", "explain", "sops", "card", "medscan", "practice") }
    fun balances(): Map<String, Int> = store.state.value.stock.groupBy { it.item }.mapValues { (_, l) -> l.sumOf { it.qty } }
    fun addOpens(screen: String, vararg o: Pair<String, String>) { opensBy = opensBy + (screen to (opensBy[screen].orEmpty() + o).distinctBy { it.second }) }
    /** Opens one record in the document viewer: "card:<id>", "form:<formId>:<id>:<col>", "village:<id>", "anc:<id>", "imm:<id>", "stock". */
    fun openDoc(key: String) {
        ArogyaSpeakers.stopAll()
        val reg = store.state.value; val today = LocalDate.now(); val parts = key.split(":")
        fun regDoc(title: String, table: RegTable, pid: String?, mark: Set<String> = emptySet()): ArogyaDocRender.FilledDoc {
            fun hit(r: RegRow): Boolean = (pid != null && r.beneficiaryId == pid) || mark.contains(r.cells.firstOrNull().orEmpty())
            val rows = table.rows.sortedBy { if (hit(it)) 0 else 1 }
                .map { r -> if (hit(r)) r.copy(cells = r.cells.mapIndexed { i, c -> if (i == 0) "★ $c" else c }) else r }
            return store.tableDoc(ArogyaRegisterTables.toFormTable(title, tr("★ = updated today · ArogyaDoot register · ", "★ = आज अपडेट · ArogyaDoot रजिस्टर · ") + today, RegTable(table.headers, rows), sample = true))
        }
        runCatching {
            when (parts[0]) {
                "card" -> {
                    val pp = reg.beneficiaries.firstOrNull { it.id == parts.getOrNull(1) } ?: error(tr("person not found", "व्यक्ति नहीं मिला"))
                    val d = store.mcpDoc(pp, reg.beneficiaries, today)
                    val html = if (pp.id == hero?.id && cardBeforeHtml.isNotBlank()) ArogyaDocRender.demoMark(cardBeforeHtml, d.html, demoHindi).first else d.html
                    viewDoc = (tr("MCP card — ", "MCP कार्ड — ") + pp.name) to d.copy(html = html)
                }
                "form" -> {
                    val fs = ArogyaOfficialForms.byId(parts.getOrNull(1).orEmpty()) ?: error("form")
                    val pp = reg.beneficiaries.firstOrNull { it.id == parts.getOrNull(2) } ?: error(tr("person not found", "व्यक्ति नहीं मिला"))
                    viewDoc = (fs.title + " — " + pp.name) to store.tableDoc(ArogyaOfficialForms.table(fs, pp, reg.forms), parts.getOrNull(3)?.toIntOrNull())
                }
                "village" -> viewDoc = tr("Village register", "गाँव रजिस्टर") to regDoc(tr("Village register", "गाँव रजिस्टर"), ArogyaRegisterTables.villageTable(reg.beneficiaries, today, demoHindi), parts.getOrNull(1))
                "anc" -> viewDoc = tr("Pregnant women (ANC) register", "गर्भवती (ANC) रजिस्टर") to regDoc(tr("Pregnant women (ANC) register", "गर्भवती (ANC) रजिस्टर"), ArogyaRegisterTables.ancTable(reg.beneficiaries, today, demoHindi), parts.getOrNull(1))
                "imm" -> viewDoc = tr("Immunization register", "टीकाकरण रजिस्टर") to regDoc(tr("Immunization register", "टीकाकरण रजिस्टर"), ArogyaRegisterTables.immunizationTable(reg.beneficiaries, java.time.YearMonth.from(today), today, demoHindi), parts.getOrNull(1))
                "summary" -> {
                    // The saved visit record (what the monthly report, due list and referral use), as a table.
                    val v = queue.state.value.visits.firstOrNull { it.id == parts.drop(1).joinToString(":") } ?: error(tr("visit not saved yet", "विज़िट अभी सेव नहीं"))
                    val rows = listOf(tr("Date", "तारीख") to v.date, tr("Person", "व्यक्ति") to v.name, tr("Recorded", "दर्ज") to v.notes.substringBefore("\nVisit note:"),
                        tr("Referral", "रेफ़रल") to (if (v.referral == ArogyaReferral.NEEDED) v.referralNote else tr("Not needed", "ज़रूरत नहीं")),
                        tr("Next due", "अगली तारीख़") to listOf(v.nextReason, v.nextDate).filter { it.isNotBlank() }.joinToString(" · "),
                        tr("Visit note", "विज़िट नोट") to v.notes.substringAfter("\nVisit note:", "").trim())
                        .filter { it.second.isNotBlank() }.map { RegRow(listOf(it.first, it.second)) }
                    viewDoc = (tr("Visit summary — ", "विज़िट सारांश — ") + v.name) to store.tableDoc(ArogyaRegisterTables.toFormTable(tr("Visit summary", "विज़िट सारांश"),
                        "ArogyaDoot · " + today, RegTable(listOf(tr("Item", "विषय"), tr("Value", "मान")), rows), sample = true))
                }
                "stock" -> viewDoc = tr("Drug-kit stock register", "दवा किट स्टॉक रजिस्टर") to regDoc(tr("Drug-kit stock register", "दवा किट स्टॉक रजिस्टर"),
                    ArogyaRegistryLogic.stockRegister(reg.stock, reg.stockItems, java.time.YearMonth.from(today), today, demoHindi), null, stockDelta.map { it.substringBefore(":") }.toSet())
            }
            Unit
        }.onFailure { status = tr("Could not open: ", "नहीं खुला: ") + (it.message ?: "") }
    }
    /** A fresh run of the chosen workflow: every result of the previous run is cleared. */
    fun resetRun() {
        ran = emptySet(); hero = null; spec = null; column = 0; filled = emptyMap(); formConfirmed = false; transcript = ""; transcriptEngine = ""; noteDone = false; notePlaying = false; noteFlow = ""
        dangers = emptyList(); dangersRan = false; sop = null; sopFollow = null; sopOnline = null; sopOnlineSkip = false; anm = ""; anmModel = ""; demoMsg = ""; sopNavDemo = null; sopNavPlan = null
        familyText = ""; personPreview = null; personMsg = ""; personAgreed = false; personSaved = false; personDue = ""; savedSummary = ""; cardDoc = null
        card = null; cardApplied = false; vaccinesAdded = emptyList(); weightAdded = ""; medScan = null; medSaved = false; samBitmap = null; samMsg = ""
        saved = false; savedVisit = null; savedReferral = ""; shareMsg = ""; quizItems = emptyList(); quizChoice = emptyMap()
        updates = emptyList(); stockBefore = emptyMap(); stockDelta = emptyList(); refillText = ""; ticks.clear(); tickMark = 0; status = ""
        opensBy = emptyMap(); viewDoc = null; formNote = ""; personEngine = ""
        // 24 Nov 2026 review: these survived a restart and showed the previous run's results.
        actTick = -1; sopFollowAsked = false; sopDemoClarification = ""; formModel = ""; formMs = 0L; cardChecked = emptySet(); cardModel = ""
        personFields = emptyMap(); personOcr = ""; personPhoto = null; medPhoto = null; medEngine = ""; medMatched = ""; quizModel = ""; onlineNote = ""
        familyModel = ""; cardChanged = -1; familySrc = null; familyHi = ""
    }
    fun go(i: Int) { ArogyaSpeakers.stopAll(); speech.stop(); actTick = -1; manualJob?.cancel(); if (scenes.getOrNull(i)?.id == "voice" && i !in ran) noteDone = false; status = ""; aiWorkOpen = false; liveExpanded = false; tickMark = ticks.size; scene = i.coerceIn(0, n) }
    fun replay() { speech.stop(); actTick = -1; manualJob?.cancel(); if (scenes.getOrNull(scene)?.id == "voice") noteDone = false
        if (scenes.getOrNull(scene)?.id == "danger") { dangers = emptyList(); dangersRan = false }; ran = ran - scene; status = ""; aiWorkOpen = false; liveExpanded = false; tickMark = ticks.size; replayTick++ }

    // Resume: the last scene is saved; the start screen offers it back.
    val demoPrefs = remember { context.getSharedPreferences("arogya_demo", 0) }
    // Item 11: the last measured time of each AI feature, online and offline, kept across runs
    // (flipping Local | Cloud in a scene measures the other mode). Only measured ticks count.
    var rememberedTimes by remember { mutableStateOf(ArogyaDemoTicks.timesDecode(demoPrefs.getString("times", "").orEmpty())) }
    LaunchedEffect(ticks.size) {
        if (ticks.isEmpty()) return@LaunchedEffect
        rememberedTimes = ticks.fold(rememberedTimes) { m, t -> ArogyaDemoTicks.timesRecord(m, t) }
        demoPrefs.edit().putString("times", ArogyaDemoTicks.timesEncode(rememberedTimes)).apply()
    }
    LaunchedEffect(scene, started) { if (started) demoPrefs.edit().putInt("last_scene_w$wf", scene).apply() }

    // Prepare after Start: fresh sample village, the hero baby, the guide counts, a warm model.
    LaunchedEffect(started) {
        if (!started || ready) return@LaunchedEffect
        busy = true; status = tr("Loading the sample village (fictional people)…", "नमूना गाँव लोड हो रहा है…")
        onLoadSample()
        // Suspend until the store holds the fresh sample (today's dates) — no fixed sleep.
        var b: Beneficiary? = null
        for (i in 0 until 150) {
            b = store.state.value.beneficiaries.firstOrNull { it.name.startsWith(ArogyaDemoScript.HERO_PREFIX) && it.demo }
            if (b != null) break
            delay(100)
        }
        if (b == null) { busy = false; status = tr("Sample village not found — load it from Home first.", "नमूना गाँव नहीं मिला — होम से लोड करें।"); return@LaunchedEffect }
        // Who this workflow is about: W1 a newly registered pregnant woman (until the slip photo adds her, the
        // slip's own details stand in, not yet saved), W2 Baby of Neha, W3 Child Rohan on the sick-child form.
        when (wf) {
            1 -> {
                b = Beneficiary(id = "demo-person-w1", name = ArogyaDemoScript.W1_NAME, relativeName = ArogyaDemoScript.W1_RELATIVE, age = ArogyaDemoScript.W1_AGE,
                    phone = ArogyaDemoScript.W1_PHONE, household = ArogyaDemoScript.W1_HOUSE, village = "Rampur", category = BenCategory.PREGNANT, sex = "F",
                    lmp = LocalDate.now().minusWeeks(ArogyaDemoScript.W1_WEEKS).toString(), demo = true)
                spec = ArogyaOfficialForms.MCP_ANC; column = 0
            }
            3 -> {
                val rohan: Beneficiary = store.state.value.beneficiaries.firstOrNull { it.name == ArogyaDemoScript.W3_NAME && it.demo } ?: b
                b = rohan
                spec = ArogyaOfficialForms.SICK; column = ArogyaOfficialForms.columnFor(rohan, "sick", store.state.value.forms)
            }
            else -> { val nb: Beneficiary = b; val (s0, c0) = ArogyaOfficialForms.formFor(nb, store.state.value.forms); spec = s0; column = c0 }
        }
        val hb: Beneficiary = b ?: return@LaunchedEffect
        hero = hb
        stockBefore = balances()
        val sp = spec ?: return@LaunchedEffect; val col = column
        cardBeforeHtml = runCatching { store.mcpDoc(hb, store.state.value.beneficiaries, LocalDate.now()).html }.getOrDefault("")
        cardChanged = -1
        Log.i("ArogyaDemo", "AROGYA_DEMO_HERO form=${sp.id} column=$col(${sp.columns.getOrElse(col) { "" }})")
        status = tr("Reading the guide library on this phone…", "फ़ोन की गाइड लाइब्रेरी पढ़ रहे हैं…")
        guideDocs = withContext(Dispatchers.IO) { runCatching { ai?.guideLibrary() }.getOrNull() }
        runCatching { ai?.warmUp() }
        busy = false; status = ""; ready = true
        Log.i("ArogyaDemo", "AROGYA_DEMO_START hero=${hero?.id} lang=${if (demoHindi) "hi" else "en"}")
    }

    // Narration for the open scene (or the end screen): every sentence to the end,
    // captions highlighting the sentence being read. Language switch restarts it.
    LaunchedEffect(scene, demoHindi, ready, narrate, replayTick, started) {
        if (!started || !ready) return@LaunchedEffect
        if (!narrate) { caption = -1; return@LaunchedEffect }
        // Voice scene: Sunita's voice note plays first; the narrator explains after it, never over it.
        // 23 Nov 2026: the story is told as soon as the screen opens; the voice note plays when the presenter taps Play.
        caption = 0; narrDone = false
        val ok = speech.speakAll(context, lines(), demoHindi, onSentence = { caption = it }, onDone = { narrDone = true })
        if (ok && ticks.none { it.feature == "reading aloud" })
            ticks += ArogyaAiTick("reading aloud", "सुनाना", speech.voiceLabel, 0, speech.voiceCloud)
    }

    // 23 Nov 2026 (demo recording): the voice note is made and run through the phone's own speech-to-text while the
    // screen before it is open, so on the voice screen her words appear in time with her voice instead of trailing it.
    var prepared by remember { mutableStateOf<DemoPreparedNote?>(null) }
    var prepJob by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(scene, ready, started, wf, demoHindi) {
        if (!started || !ready) return@LaunchedEffect
        val v = scenes.indexOfFirst { it.id == "voice" }
        if (v < 0 || scene !in (v - 1)..v || ArogyaCloud.cloudFirst(context)) return@LaunchedEffect
        val have = prepared
        if ((have != null && have.wf == wf && have.hindi == demoHindi) || prepJob?.isActive == true) return@LaunchedEffect
        val w = wf; val h = demoHindi
        prepJob = scope.launch {
            val voiceAsset = ArogyaDemoScript.voiceAsset(w, h)
            val recorded = withContext(Dispatchers.IO) {
                runCatching { context.assets.open(voiceAsset).use { ArogyaWav.decode(it.readBytes()) } }.getOrNull()?.takeIf { it.size > ArogyaWav.TARGET_RATE }
            }
            val note = recorded?.let { it to "" } ?: runCatching { ArogyaDemoVoiceNote.make(context, ArogyaDemoScript.note(w, h), h, speech.voiceName) }.getOrNull()
                ?: return@launch
            val t0 = System.currentTimeMillis()
            val heard = runCatching {
                val recognizer = AndroWhisperRecognizer(context.applicationContext)
                try {
                    withContext(Dispatchers.Default) {
                        if (!recognizer.ensureInitialized()) null else {
                            val lang = ArogyaLang.whisperLang(if (h) ArogyaLang.VOICE_HINDI else ArogyaLang.VOICE_ENGLISH)
                            val session = recognizer.newSession(language = lang, maxSeconds = 60, streaming = true)
                            var i = 0
                            while (i < note.first.size) { session.append(note.first.copyOfRange(i, minOf(i + 3200, note.first.size))); i += 3200 }
                            session.finishWithLanguage(lang).takeIf { it.isNotBlank() }?.let { it to "Whisper (on this phone, offline)" }
                        }
                    }
                } finally { withContext(NonCancellable + Dispatchers.IO) { recognizer.release() } }
            }.getOrNull()
            prepared = DemoPreparedNote(w, h, note.first, note.second, heard, System.currentTimeMillis() - t0)
        }
    }

    // The scene's live step runs once when the scene opens; its result stays until
    // Replay. Leaving the scene cancels this block, stopping the work cleanly.
    LaunchedEffect(scene, demoHindi, wf, started) {
        if (started && scene < n && scenes[scene].id == "sops" && scene !in ran) sopAskText = ArogyaDemoScript.question(wf, demoHindi)
    }
    LaunchedEffect(scene, ready, replayTick, actTick) {
        if (!started || !ready || scene >= n || scene in ran) return@LaunchedEffect
        if (scenes[scene].id in manualSteps && actTick != scene) return@LaunchedEffect   // waits for the presenter's tap
        ran = ran + scene
        val b = hero ?: return@LaunchedEffect
        val sp = spec ?: return@LaunchedEffect
        busy = true; status = ""
        try {
            when (scenes.getOrNull(scene)?.id) {
                "voice" -> {
                    val voiceAsset = ArogyaDemoScript.voiceAsset(wf, demoHindi)
                    val choice = if (demoHindi) ArogyaLang.VOICE_HINDI else ArogyaLang.VOICE_ENGLISH
                    // A recorded note is played when its file is in assets/demo; otherwise a sample computer voice (labelled).
                    noteDone = false; noteFlow = ""
                    val script = ArogyaDemoScript.note(wf, demoHindi)
                    val recorded = withContext(Dispatchers.IO) {
                        runCatching { context.assets.open(voiceAsset).use { ArogyaWav.decode(it.readBytes()) } }.getOrNull()
                            ?.takeIf { it.size > ArogyaWav.TARGET_RATE }
                    }
                    // Option B (21 Nov 2026): no recording -> the note is spoken by a sample computer voice (different from
                    // the narrator), played aloud, and the same audio goes into the real speech-to-text.
                    // Prepared on the screen before (DemoPreparedNote): wait for it rather than making it again.
                    if (prepJob?.isActive == true) { status = tr("Getting Sunita's voice note ready…", "सुनीता का वॉइस नोट तैयार हो रहा है…"); prepJob?.join() }
                    val prep = prepared?.takeIf { it.wf == wf && it.hindi == demoHindi }
                    var sampleVoice = prep?.sampleVoice ?: ""
                    val pcm = prep?.pcm ?: recorded ?: run {
                        status = tr("Preparing Sunita's voice note…", "सुनीता का वॉइस नोट तैयार हो रहा है…")
                        ArogyaDemoVoiceNote.make(context, script, demoHindi, speech.voiceName)?.let { (samples, voice) -> sampleVoice = voice; samples }
                    }
                    // Played aloud while speech-to-text listens (muted when the 🔊 narration switch is off).
                    val player = if (pcm != null && narrate) launch {
                        notePlaying = true
                        try { ArogyaDemoVoiceNote.play(pcm) } finally { notePlaying = false }
                    } else null
                    noteJob = player
                    if (player == null) noteDone = true else player.invokeOnCompletion { noteDone = true }
                    var voiceMsg = ""; var transcriptForForm = ""
                    if (pcm == null) {
                        noteDone = true
                        transcript = script
                        transcriptEngine = tr("typed note (no voice available on this phone)", "लिखा नोट (इस फ़ोन पर आवाज़ उपलब्ध नहीं)")
                        transcriptLive = false
                    } else {
                        transcriptLive = true; transcript = ""
                        val tstt = System.currentTimeMillis()
                        suspend fun cloud(): Pair<String, String>? {
                            status = tr("Transcribing on this phone…", "इसी फ़ोन पर लिख रहे हैं…")
                            val t = withContext(Dispatchers.IO) { ArogyaCloud.transcribe(context, pcm, ArogyaLang.metaLanguages(choice)) }?.takeIf { it.isNotBlank() } ?: return null
                            return t to "Online voice (retired)"
                        }
                        suspend fun phone(): Pair<String, String>? {
                            status = tr("Transcribing on this phone…", "इसी फ़ोन पर लिख रहे हैं…")
                            val recognizer = AndroWhisperRecognizer(context.applicationContext)
                            try {
                                if (!withContext(Dispatchers.IO) { recognizer.ensureInitialized() }) return null
                                val lang = ArogyaLang.whisperLang(choice)
                                val session = recognizer.newSession(language = lang, maxSeconds = 60, streaming = true)
                                var i = 0
                                while (i < pcm.size) {
                                    session.append(pcm.copyOfRange(i, minOf(i + 3200, pcm.size))); i += 3200
                                    // While the note is playing, feed it at speaking pace so the words appear as they are heard.
                                    if (player?.isActive == true) delay(200)
                                    if (i % 32000 == 0 || i >= pcm.size) { transcript = session.partial(); delay(60) }
                                }
                                val t = withContext(Dispatchers.Default) { session.finishWithLanguage(lang) }.takeIf { it.isNotBlank() } ?: return null
                                return t to "Whisper (on this phone, offline)"
                            } finally { withContext(NonCancellable + Dispatchers.IO) { recognizer.release() } }
                        }
                        val cloudFirstNow = ArogyaCloud.cloudFirst(context)
                        val early = prep?.heard?.takeIf { !cloudFirstNow }
                        if (early != null) {
                            status = ""
                            // Her words appear in time with her voice: the share of words shown follows the share of audio played.
                            val shown = if (sampleVoice.isNotBlank() && ArogyaDemoVoiceNote.misheard(script, early.first)) script else early.first
                            val words = shown.split(Regex("\\s+")).filter { it.isNotBlank() }
                            val durMs = (pcm.size * 1000L / ArogyaWav.TARGET_RATE).coerceAtLeast(1L)
                            val t0 = System.currentTimeMillis()
                            while (player?.isActive == true) {
                                val k = ((System.currentTimeMillis() - t0) * words.size / durMs).toInt().coerceIn(0, words.size)
                                transcript = words.take(k).joinToString(" ")
                                delay(120)
                            }
                        }
                        val heardCloud = if (cloudFirstNow && early == null) cloud() else null
                        // Cloud first but there is no online voice: the label says so (never a silent switch).
                        val heard = early ?: heardCloud ?: phone()?.let { ph ->
                            if (!cloudFirstNow) ph else {
                                val why = "online voice is not available"
                                ph.first to "Online voice • not used: $why · ${ph.second}"
                            } }
                        val sttMs = if (early != null) (prep?.sttMs ?: 0L) else System.currentTimeMillis() - tstt
                        if (heard == null) {
                            transcript = ArogyaDemoScript.note(wf, demoHindi)
                            transcriptEngine = tr("typed note (voice failed)", "लिखा नोट (आवाज़ नहीं चली)")
                            transcriptLive = false
                        } else {
                            transcript = heard.first
                            transcriptEngine = heard.second + (if (early != null) tr(" · run before this screen", " · पिछली स्क्रीन पर चला") else "") + (if (sampleVoice.isNotBlank()) tr(" · sample computer voice ($sampleVoice)", " · नमूना कंप्यूटर आवाज़") else "")
                            noteFlow = (if (demoHindi) "हिंदी में बोला" else tr("Spoken in English", "अंग्रेज़ी में बोला")) +
                                tr(" → written by speech-to-text on this phone → AI fills the form", " → फ़ोन पर बोल→लिख ने लिखा → AI फ़ॉर्म भरता है")
                            // A computer voice can be misheard: the screen then shows and uses her written note, and says so.
                            if (sampleVoice.isNotBlank() && ArogyaDemoVoiceNote.misheard(script, heard.first)) {
                                transcript = script
                                voiceMsg = tr("Speech-to-text did not hear this sample computer voice clearly, so her written note is shown and used. A real voice is heard much better.",
                                    "बोल→लिख इस नमूना कंप्यूटर आवाज़ को साफ़ नहीं सुन पाया, इसलिए उनका लिखा नोट दिखाया और इस्तेमाल किया गया। असली आवाज़ कहीं बेहतर सुनी जाती है।")
                                transcriptForForm = script
                            }
                            val isCloud = ArogyaAiUsed.online(heard.second)
                            ticks += ArogyaAiTick("speech-to-text", "बोल → लिख", heard.second, sttMs, isCloud)
                            Log.i("ArogyaDemo", "AROGYA_DEMO_STT engine=\"${heard.second}\" ms=$sttMs chars=${heard.first.length}")
                        }
                    }
                    status = tr("AI is filling the form…", "AI फ़ॉर्म भर रहा है…")
                    val engine = ai ?: error("AI is not ready")
                    val note = transcriptForForm.ifBlank { transcript.ifBlank { ArogyaDemoScript.note(wf, demoHindi) } }
                    val (v, ex) = engine.fillForm(b, sp, column, note)
                    filled = v; formModel = ex.modelLabel; formMs = ex.ms; formNote = listOf(voiceMsg, ex.note).filter { it.isNotBlank() }.joinToString(" ")
                    ticks += ArogyaAiTick("form filling + evidence check", "फ़ॉर्म + सबूत जाँच", ex.modelLabel, ex.ms, ex.cloudUsed)
                }
                "danger" -> {
                    // Fixed rules only: the danger-sign engine on her words + the form's own action rules.
                    val words = transcript.ifBlank { ArogyaDemoScript.note(wf, demoHindi) }
                    dangers = ArogyaDemoScript.dangerLines(words, sp, filled.mapValues { it.value.value },
                        ArogyaVisit(name = b.name, kind = if (sp.id == "annex9") ArogyaKind.NEWBORN else if (b.category == BenCategory.CHILD) ArogyaKind.CHILD else ArogyaKind.FOLLOW_UP,
                            date = LocalDate.now().toString(), birthDate = if (b.category == BenCategory.CHILD) b.dob else ""), demoHindi)
                    dangersRan = true
                    // 24 Nov 2026 (project owner): the narration only sets this up; the app says what the rules found.
                    if (narrate) speech.speakAll(context, listOf(ArogyaDemoScript.dangerResult(dangers, demoHindi)), demoHindi, {}, {})
                    Log.i("ArogyaDemo", "AROGYA_DEMO_DANGER wf=$wf found=${dangers.size}")
                }
                "anm" -> {
                    if (dangers.isEmpty() && !dangersRan) dangers = ArogyaDemoScript.dangerLines(transcript.ifBlank { ArogyaDemoScript.note(wf, demoHindi) }, sp,
                        filled.mapValues { it.value.value }, ArogyaVisit(name = b.name, kind = ArogyaKind.NEWBORN, date = LocalDate.now().toString(), birthDate = b.dob), false)
                    status = tr("AI is drafting the ANM message…", "AI ANM संदेश लिख रहा है…")
                    val facts = "${b.name}, ${sp.columns.getOrElse(column) { "" }}, Rampur. " + dangers.joinToString("; ") { it.removePrefix("⚠ ").removePrefix("• ") } + ". Referred to PHC Rampur today."
                    val tanm = System.currentTimeMillis()
                    val got = runCatching { ai?.anmMessageDetailed(facts, ArogyaVisit(name = "Baby of Neha", village = "Rampur")) }.getOrNull()
                    anm = got?.first.orEmpty().ifBlank { "URGENT: $facts Please advise. — ASHA Sunita (ArogyaDoot)" }
                    anmModel = got?.second.orEmpty()
                    if (got != null && got.first.isNotBlank()) {
                        val by = got.second
                        ticks += ArogyaAiTick("ANM message", "ANM संदेश", by, System.currentTimeMillis() - tanm, ArogyaAiUsed.online(by))
                    }
                }
                "explain" -> {
                    // Demo only: read the actual indexed passage to the family; do not generate advice.
                    status = tr("Opening the original guide passage…", "मूल गाइड अनुच्छेद खोल रहे हैं…")
                    val passage = sopNavDemo?.groups?.firstOrNull()?.passages?.firstOrNull()
                    familySrc = passage; familyHi = ""
                    familyText = passage?.passage.orEmpty().take(1_200)
                        .ifBlank { if (sopNavDemo == null) tr("Ask the guidelines on the previous screen first — the passage shown here comes from that answer.",
                            "पहले पिछली स्क्रीन पर गाइड से पूछें — यहाँ उसी जवाब का पाठ दिखता है।")
                            else tr("No source passage has been verified for this demo.", "इस डेमो के लिए मूल स्रोत अभी नहीं मिला।") }
                    familyModel = tr("Original KB text (no generated clinical advice)", "मूल KB पाठ (AI इलाज सलाह नहीं)")
                }
                "guides" -> { status = tr("Reading the guide library on this phone…", "फ़ोन की गाइड लाइब्रेरी पढ़ रहे हैं…")
                    if (guideDocs == null) guideDocs = withContext(Dispatchers.IO) { ai?.guideLibrary() } }
                "sops" -> {
                    status = tr("Understanding the request and locating guide pages…", "बात समझकर सरकारी पन्ने खोज रहे हैं…")
                    val engine = ai ?: error("Offline guide assistant is not ready")
                    val q = sopAskText.trim().ifBlank { ArogyaDemoScript.question(wf, demoHindi) }
                    val tnav = System.currentTimeMillis()
                    val parsed = engine.sopInterpret(q)
                    sopNavPlan = parsed
                    sopNavDemo = engine.sopNavigate(parsed)
                    // The tick names the model that really wrote the answer (Phone or Cloud chip); search and re-ranking
                    // always run on the phone.
                    val sopBy = sopNavDemo?.answeredBy.orEmpty().ifBlank { "On this phone (offline): Gemini Nano" }
                    ticks += ArogyaAiTick("SOP retrieval + cited summary", "SOP खोज + स्रोत सहित सार",
                        "E5 search + reranker (phone) · $sopBy",
                        System.currentTimeMillis() - tnav, ArogyaAiUsed.online(sopBy))
                }
                // The MCP scene opens Neha's official card, filled from the visit.
                "mcpcard" -> { status = tr("Opening the official card…", "आधिकारिक कार्ड खोल रहे हैं…")
                    runCatching {
                        val cur = store.state.value.beneficiaries.firstOrNull { it.id == b.id }
                        if (cur != null) {
                            val d = store.mcpDoc(cur, store.state.value.beneficiaries, LocalDate.now())
                            val (html, changed) = ArogyaDocRender.demoMark(cardBeforeHtml, d.html, demoHindi)
                            cardDoc = d.copy(html = html); cardChanged = changed
                        }
                    } }
                "saved" -> {
                    if (!saved && !formConfirmed) {
                        // AI output is a proposal: nothing is saved until Sunita confirms the values.
                        status = tr("Sunita confirms the values first — tap ✓ below.", "पहले सुनीता मान पक्के करें — नीचे ✓ दबाएँ।")
                        ran = ran - scene; busy = false; return@LaunchedEffect
                    }
                    if (!saved) {
                        // The whole note goes with the visit: medicines and danger signs in it are recorded by the save itself.
                        val vals = filled.mapValues { it.value.value } + (if (transcript.isNotBlank()) mapOf(ArogyaOfficialForms.NOTE_KEY to transcript) else emptyMap())
                        // Workflow 1 without the slip photo: the slip's details are registered now (labelled).
                        if (store.state.value.beneficiaries.none { it.id == b.id }) {
                            store.update { reg -> reg.copy(beneficiaries = reg.beneficiaries + b) }
                            updates = updates + tr("✓ Village + pregnancy register: ${b.name} added (typed from the slip, photo skipped)",
                                "✓ गाँव + गर्भवती रजिस्टर: ${b.name} जोड़ी गईं (पर्ची से लिखा, फ़ोटो नहीं)")
                        }
                        val cur = store.state.value.beneficiaries.first { it.id == b.id }
                        ArogyaOfficialForms.stockShortfalls(store.state.value, vals).forEach { (item, give, have) ->
                            updates = updates + tr("⚠ Drug kit: giving $give $item, kit had $have — record stock received", "⚠ दवा किट: $give $item दिए, किट में $have थे — मिला स्टॉक दर्ज करें") }
                        savedSummary = ArogyaVisitSave.save(store, queue, cur, sp, column, vals, filled.mapValues { it.value.source }, emptySet())
                        saved = true
                        val rec = queue.state.value.visits.firstOrNull { it.id == "official:${b.id}:${sp.id}:$column" }
                        savedVisit = rec
                        savedReferral = if (rec == null) tr("Visit record not found after save.", "सेव के बाद विज़िट नहीं मिला।")
                            else if (rec.referral == ArogyaReferral.NEEDED) tr("Referral recorded: NEEDED — ", "रेफ़रल दर्ज: ज़रूरी — ") + rec.referralNote
                            else tr("Referral recorded: none needed.", "रेफ़रल दर्ज: ज़रूरत नहीं।")
                        val after = balances()
                        stockDelta = (stockBefore.keys + after.keys).mapNotNull { k ->
                            val a = stockBefore[k] ?: 0; val z = after[k] ?: 0
                            if (a == z) null else "$k: $a → $z"
                        }
                        val mcpCol = if (sp.id == "annex9") ArogyaOfficialForms.mcpColumnForHbnc(column)?.let { ArogyaOfficialForms.MCP_BABY.columns[it] } else null
                        updates = updates + listOfNotNull(
                            "✓ " + sp.title.substringBefore(" (").substringBefore(" —") + " · " + sp.columns.getOrElse(column) { "" },
                            if (sp.id == "mcp_anc") tr("✓ MCP card p.3 identification + p.5 ANC visit ${column + 1}", "✓ MCP कार्ड पेज 3 पहचान + पेज 5 ANC विज़िट ${column + 1}") else null,
                            // Exactly what this visit wrote to her ANC page and card (only values that were filled).
                            if (sp.id == "mcp_anc") listOf("weight" to "kg", "height" to "cm", "pulse" to "/min", "bp" to "", "hb" to "g/dl", "urine_albumin" to "", "urine_sugar" to "", "blood_group" to "")
                                .mapNotNull { (k, u) -> vals[k]?.takeIf { it.isNotBlank() }?.let { v -> ArogyaOfficialForms.MCP_ANC.fields.firstOrNull { it.id == k }?.let { f -> (if (demoHindi) f.hi else f.label) + " " + v + (if (u.isNotBlank()) " $u" else "") } } }
                                .takeIf { it.isNotEmpty() }?.let { tr("✓ ANC page values: ", "✓ ANC पेज के मान: ") + it.joinToString(" · ") } else null,
                            vals["td"]?.takeIf { sp.id == "mcp_anc" && (it.startsWith("Td") || it == "Booster") }?.let { tr("✓ MCP card p.4 · $it injection recorded (${LocalDate.now()})", "✓ MCP कार्ड पेज 4 · $it इंजेक्शन दर्ज (${LocalDate.now()})") },
                            vals["ifa"]?.takeIf { sp.id == "mcp_anc" && it.isNotBlank() }?.let { tr("✓ MCP card · IFA tablets given: $it", "✓ MCP कार्ड · IFA गोलियाँ दीं: $it") },
                            if (sp.id == "mcp_anc") tr("✓ Pregnant women (ANC) register · ANC ${column + 1} on ${LocalDate.now()}", "✓ गर्भवती (ANC) रजिस्टर · ANC ${column + 1}, ${LocalDate.now()}") else null,
                            mcpCol?.let { tr("✓ MCP card p.7 · $it column (baby + mother)", "✓ MCP कार्ड पेज 7 · $it कॉलम (बच्चा + माँ)") },
                            vals["weight"]?.takeIf { it.isNotBlank() && sp.id != "mcp_anc" }?.let { tr("✓ Growth chart · $it kg", "✓ वज़न चार्ट · $it kg") },
                            savedVisit?.takeIf { it.referral == ArogyaReferral.NEEDED }?.let { tr("✓ Referral recorded · ", "✓ रेफ़रल दर्ज · ") + it.referralNote },
                            savedVisit?.nextDate?.takeIf { it.isNotBlank() }?.let { tr("✓ Next due: ", "✓ अगली तारीख़: ") + "${savedVisit?.nextReason.orEmpty()} ($it)" },
                            tr("✓ ASHA diary · home visit", "✓ आशा डायरी · गृह भ्रमण")) +
                            stockDelta.map { tr("✓ Stock register · ", "✓ स्टॉक रजिस्टर · ") + it }
                        addOpens("saved", (tr("Official form · ${sp.columns.getOrElse(column) { "" }} · ${vals.count { it.key != ArogyaOfficialForms.NOTE_KEY && it.value.isNotBlank() }} rows filled",
                                "सरकारी फ़ॉर्म · ${sp.columns.getOrElse(column) { "" }} · ${vals.count { it.key != ArogyaOfficialForms.NOTE_KEY && it.value.isNotBlank() }} पंक्तियाँ भरीं")) to "form:${sp.id}:${cur.id}:$column",
                            tr("MCP card · ${cur.name} · today's values highlighted", "MCP कार्ड · ${cur.name} · आज के मान पीले में") to "card:${cur.id}")
                        if (sp.id == "mcp_anc") addOpens("saved", tr("Pregnant women (ANC) register · ${cur.name} · ANC ${column + 1}", "गर्भवती (ANC) रजिस्टर · ${cur.name} · ANC ${column + 1}") to "anc:${cur.id}")
                        rec?.let { addOpens("saved", tr("Visit summary · referral, next due date, visit note", "विज़िट सारांश · रेफ़रल, अगली तारीख़, विज़िट नोट") to "summary:${it.id}") }
                        if (sp.id == "annex9") store.state.value.beneficiaries.firstOrNull { it.category == BenCategory.MOTHER && it.household == cur.household && cur.household.isNotBlank() }
                            ?.let { addOpens("saved", (tr("Mother's MCP card · ", "माँ का MCP कार्ड · ") + it.name) to "card:${it.id}") }
                        if (stockDelta.isNotEmpty()) addOpens("saved", tr("Drug-kit stock register · ", "दवा किट स्टॉक रजिस्टर · ") + stockDelta.joinToString(", ") to "stock")
                        if (filled.isEmpty()) updates = updates + tr("⚠ No values were filled — go back to the voice screen and check the note.", "⚠ कोई मान नहीं भरा — वॉइस स्क्रीन पर लौटकर नोट जाँचें।")
                        Log.i("ArogyaDemo", "AROGYA_DEMO_SAVED wf=$wf form=${sp.id} col=$column filled=${vals.size} dangers=${dangers.size} stock=${stockDelta.joinToString("; ")}")
                    }
                }
                "refill" -> {
                    // Fixed rule: kit items at or below their minimum, with exact balances, in the ANM template.
                    val reg = store.state.value
                    val low = ArogyaRegistryLogic.lowItems(reg.stock, reg.stockItems, LocalDate.now())
                    val prof = context.getSharedPreferences("arogya_profile", android.content.Context.MODE_PRIVATE)
                    val body = if (low.isEmpty()) tr("No kit item is below its minimum.", "किट की कोई दवा न्यूनतम से कम नहीं है।")
                        else ArogyaRegistryLogic.refillRequest(reg.stock, reg.stockItems, LocalDate.now(), demoHindi)
                    addOpens("refill", tr("Drug-kit stock register · items below minimum", "दवा किट स्टॉक रजिस्टर · न्यूनतम से कम दवाएँ") to "stock")
                    refillText = ArogyaAnmTemplate.refillMessage(prof.getString("name", "").orEmpty(), prof.getString("village", "").orEmpty(), "",
                        "", java.time.LocalDateTime.now().withNano(0).toString().replace('T', ' '), body, demoHindi)
                }
                "practice" -> { status = tr("Making 3 questions from the guides…", "गाइड से 3 सवाल बना रहे हैं…")
                    val got = (ai ?: error("AI is not ready")).refresherDetailed(3)
                    quizItems = got.first; quizModel = got.second; quizMs = got.third
                    ticks += ArogyaAiTick("daily practice", "रोज़ अभ्यास", got.second, got.third, ArogyaAiUsed.online(got.second)) }
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            status = tr("This step could not finish: ", "यह चरण पूरा नहीं हुआ: ") + (e.message ?: "")
            Log.w("ArogyaDemo", "AROGYA_DEMO_STEP_FAILED scene=$scene ${e.message}")
        } finally { busy = false }   // 24 Nov 2026 review: a cancelled step must never leave the buttons locked
        if (!status.startsWith(tr("This step", "यह चरण"))) status = ""
    }

    suspend fun decodePhoto(uri: Uri, maxDim: Int): Bitmap = withContext(Dispatchers.IO) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1; while (maxOf(opts.outWidth, opts.outHeight) / sample > 2000) sample *= 2
        val raw = (context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IllegalStateException("Could not open the photo")).let { ArogyaPhotoGuard.upright(context, uri, it) }
        val scale = maxDim.toFloat() / maxOf(raw.width, raw.height)
        if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true) else raw
    }

    // "Read online with Gemini": the phone's offline reading was incomplete, so the ASHA asks for the same photo
    // to be read online. Nothing is sent before she presses it. The steps (phone first, then cloud) stay visible in
    // the result's tag, so the demo shows exactly where each answer came from.
    fun readOnline(kind: String) {
        if (onlineBusy) return
        scope.launch {
            onlineBusy = true; onlineNote = ""
            try {
                val t0 = System.currentTimeMillis()
                if (kind == "person" || kind == "card") {
                    // Person and card photos never go online: Gemini Nano reads them again on the phone.
                    val lm = ai?.localModel()
                    if (!ArogyaLocalVision.ready(lm)) { onlineNote = tr("Gemini Nano's vision is not ready on this phone. Type the missing details.", "इस फ़ोन पर Gemini Nano की दृष्टि तैयार नहीं। बाकी जानकारी टाइप करें।"); return@launch }
                    if (kind == "person") {
                        val (bmp, _) = personPhoto ?: return@launch
                        val seen = ArogyaLocalVision.readPhoto(lm, bmp, ArogyaPhotoText.Kind.PERSON)?.let { ArogyaPhotoText.people(it).firstOrNull() }
                        if (seen == null) { onlineNote = tr("Gemini Nano found no person's details on this photo. Check the document, or type the details.", "Gemini Nano को इस फ़ोटो पर व्यक्ति की जानकारी नहीं मिली। दस्तावेज़ जाँचें, या जानकारी टाइप करें।"); return@launch }
                        personFields = personFields + seen
                        personPreview = ArogyaPersonCsv.toBeneficiary(personFields)
                        personEngine = listOf(personEngine, ArogyaLocalVision.LABEL).filter { it.isNotBlank() }.joinToString(" · ")
                        personAgreed = false
                        personMsg = tr("Read again by Gemini Nano on this phone — an AI reading. Check every value.", "Gemini Nano ने फ़ोन पर दोबारा पढ़ा — AI पाठ। हर मान जाँचें।")
                        ticks += ArogyaAiTick("add person from photo", "फ़ोटो से नया व्यक्ति", ArogyaLocalVision.LABEL, System.currentTimeMillis() - t0, false)
                    } else {
                        val got = (ai ?: error("AI is not ready")).readCardOnPhone()
                        if (got == null) { onlineNote = tr("Gemini Nano could not read more from this card.", "Gemini Nano इस कार्ड से और नहीं पढ़ पाया।"); return@launch }
                        card = got.first; cardModel = listOf(cardModel, got.second).filter { it.isNotBlank() }.joinToString(" · ")
                        cardChecked = got.first.fields.indices.filter { !got.first.fields[it].value.contains("not readable") }.toSet(); cardApplied = false
                        ticks += ArogyaAiTick("card text reading + extraction", "कार्ड पढ़ना", ArogyaLocalVision.LABEL, System.currentTimeMillis() - t0, false)
                    }
                    return@launch
                }
                val (net, key) = withContext(Dispatchers.IO) { MetaOnline.hasInternet(context) to (if (ArogyaFlags.googleHybrid) ArogyaFirebaseHybrid.isReady() else runCatching { ArogyaCloud.textChoice(context).let { it.first != null && it.second.isNotBlank() } }.getOrDefault(false)) }
                if (!net || !key) { onlineNote = if (!net) tr("No internet on the phone. Connect to Wi-Fi or mobile data, then press again.", "फ़ोन पर इंटरनेट नहीं। Wi-Fi या मोबाइल डेटा जोड़कर फिर दबाएँ।")
                    else if (ArogyaFlags.googleHybrid) tr("Gemini (cloud) is not ready yet. Open ✨ AI → Setup, run the cloud test, then press again.", "Gemini (cloud) अभी तैयार नहीं। ✨ AI → Setup खोलें, क्लाउड जाँच चलाएँ, फिर दबाएँ।")
                    else tr("No Groq key saved. Add it in ✨ AI → Cloud settings (a key starting gsk_), then press again.", "Groq key सेव नहीं। ✨ AI → Cloud सेटिंग में key डालें (gsk_ से शुरू), फिर दबाएँ।"); return@launch }
                val t = System.currentTimeMillis()
                when (kind) {
                    "person" -> {
                        val (bmp, ls) = personPhoto ?: return@launch
                        val seen = ArogyaPhotoVision.transcribe(context, bmp, ls, ArogyaPhotoText.Kind.PERSON)?.let { ArogyaPhotoText.people(it).firstOrNull() }
                        if (seen == null) { onlineNote = tr("Gemini (cloud) found no person's details on this photo. Check that it is the right document, or type the details.", "Gemini (cloud) को इस फ़ोटो पर किसी व्यक्ति की जानकारी नहीं मिली। सही कागज़ है, जाँचें या जानकारी लिखें।"); return@launch }
                        personFields = personFields + seen
                        personPreview = ArogyaPersonCsv.toBeneficiary(personFields)
                        personEngine = listOf(personEngine, ArogyaPhotoVision.LABEL).filter { it.isNotBlank() }.joinToString(" · ")
                        personAgreed = false
                        personMsg = tr("Read again online by Gemini (cloud). Aadhaar was blacked out on the phone before sending.", "Gemini (cloud) ने ऑनलाइन दोबारा पढ़ा। भेजने से पहले आधार फ़ोन पर काला किया गया।")
                        ticks += ArogyaAiTick("add person from photo (online)", "फ़ोटो से नया व्यक्ति (ऑनलाइन)", ArogyaPhotoVision.LABEL, System.currentTimeMillis() - t, true)
                    }
                    "med" -> {
                        val bmp = medPhoto ?: return@launch
                        val text = ArogyaPhotoVision.transcribe(context, bmp, emptyList(), ArogyaPhotoText.Kind.MEDICINE)
                        if (text == null) { onlineNote = tr("Gemini (cloud) could not read this label. Enter it on the stock screen.", "Gemini (cloud) लेबल नहीं पढ़ पाया। स्टॉक स्क्रीन पर लिखें।"); return@launch }
                        val (res, eng0, _) = withContext(Dispatchers.IO) { (ai ?: error("AI is not ready")).scanMedicine(text) }
                // 11 Nov 2026 (AN): a photo of something else (no batch, expiry or quantity, and no known medicine name) gives a
                // clear message instead of a form with the photo's first line as the medicine name.
                if (res.batch.isBlank() && res.expiry.isBlank() && res.qty == 0 && ArogyaMedScan.matchItem(res.name, ArogyaRegistryLogic.catalog(store.state.value.stockItems).map { it.name }).isBlank()) error(tr("No medicine name, batch or expiry was found on this photo. Check that it is a medicine strip, box or sachet and take the photo again in good light.", "इस फ़ोटो पर दवा का नाम, बैच या एक्सपायरी नहीं मिली। देखें कि यह दवा की पट्टी, डिब्बा या पाउच है और अच्छी रोशनी में दोबारा फ़ोटो लें।"))
                        medScan = res; medSaved = false; medMs = System.currentTimeMillis() - t
                        medEngine = listOf(medEngine, ArogyaPhotoVision.LABEL, eng0).filter { it.isNotBlank() }.joinToString(" · ")
                        medMatched = ArogyaMedScan.matchItem(res.name, ArogyaRegistryLogic.catalog(store.state.value.stockItems).map { it.name })
                        ticks += ArogyaAiTick("medicine scan (online)", "दवा स्कैन (ऑनलाइन)", ArogyaPhotoVision.LABEL, medMs, true)
                        Log.i("ArogyaDemo", "AROGYA_MEDSCAN online name=\"${res.name}\" batch=\"${res.batch}\" expiry=\"${res.expiry}\" qty=${res.qty}")
                    }
                    "card" -> {
                        // 8 Nov 2026: card photos never leave the phone (privacy, by design) – say so instead of
                        // "Gemini (cloud) could not read more", which looked like a failure.
                        val got = (ai ?: error("AI is not ready")).readCardOnline()
                        if (got == null) { onlineNote = tr("Card photos stay on this phone for privacy — they are never sent online. Gemini Nano on the phone reads them.", "कार्ड की फ़ोटो गोपनीयता के लिए फ़ोन पर ही रहती है — ऑनलाइन नहीं भेजी जाती। फ़ोन पर Gemini Nano उसे पढ़ता है।"); return@launch }
                        card = got.first; cardModel = listOf(cardModel, got.second).filter { it.isNotBlank() }.joinToString(" · ")
                        cardChecked = got.first.fields.indices.filter { !got.first.fields[it].value.contains("not readable") }.toSet(); cardApplied = false
                        ticks += ArogyaAiTick("card reading (online)", "कार्ड पढ़ना (ऑनलाइन)", ArogyaPhotoVision.LABEL, System.currentTimeMillis() - t, true)
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                onlineNote = (e.message ?: "").take(160)
            } finally { onlineBusy = false }
        }
    }

    // Manual photo steps (MCP card, medicine strip, drug-kit shelf): the presenter picks
    // the photo by hand; nothing is generated and nothing is searched for.
    fun handlePhoto(uri: Uri, temp: Boolean) {
        manualJob?.cancel()
        manualJob = scope.launch {
            busy = true; status = ""
            try {
                when (photoFor) {
                    "card" -> {
                        status = tr("AI is reading the card…", "AI कार्ड पढ़ रहा है…")
                        val t = System.currentTimeMillis()
                        val got = (ai ?: error("AI is not ready")).readCardDetailed(uri)
                        card = got.first; cardModel = got.second
                        // 29 Nov 2026: with "Cloud" chosen the card is still read on the phone (names and dates are personal):
                        // the screen says so instead of looking as if the cloud choice was ignored.
                        onlineNote = if (ArogyaCloud.cloudFirst(context) && !ArogyaAiUsed.online(got.second)) tr("Card photos stay on this phone for privacy — they are never sent online. Gemini Nano on the phone reads them.", "कार्ड की फ़ोटो गोपनीयता के लिए फ़ोन पर ही रहती है — ऑनलाइन नहीं भेजी जाती। फ़ोन पर Gemini Nano उसे पढ़ता है।") else ""
                        cardChecked = got.first.fields.indices.toSet(); cardApplied = false
                        val by = got.second
                        ticks += ArogyaAiTick("card text reading + extraction", "कार्ड पढ़ना",
                            "ML Kit text + $by", System.currentTimeMillis() - t, ArogyaAiUsed.online(by))
                    }
                    "med" -> {
                        status = tr("Reading the label…", "लेबल पढ़ रहे हैं…")
                        val t = System.currentTimeMillis()
                        val bmp = decodePhoto(uri, 1600)
                        val ocrProc = MLKitProcessor()
                        val ocr = try { withContext(Dispatchers.IO) { ocrProc.recognizeText(bmp) } }
                            finally { runCatching { ocrProc.close() } }
                        val phoneScan = ArogyaMedScan.parse(ocr)
                        medPhoto = bmp; onlineNote = ""
                        // Online (Cloud first, or the phone's reading is incomplete): Qwen reads the label like a person.
                        val seen = if (ArogyaPhotoVision.wanted(context, phoneScan.name.isNotBlank() && phoneScan.batch.isNotBlank() && phoneScan.expiry.isNotBlank())) {
                            status = tr("Gemini (cloud) is reading the label…", "Gemini (cloud) लेबल पढ़ रहा है…")
                            ArogyaPhotoVision.transcribe(context, bmp, emptyList(), ArogyaPhotoText.Kind.MEDICINE) } else null
                        val text = seen ?: ocr
                        if (text.isBlank()) error(tr("No readable text on this photo", "फ़ोटो में पढ़ने लायक अक्षर नहीं मिले"))
                        medOcrLen = text.length
                        val (res, eng0, _) = withContext(Dispatchers.IO) { (ai ?: error("AI is not ready")).scanMedicine(text) }
                // 11 Nov 2026 (AN): a photo of something else (no batch, expiry or quantity, and no known medicine name) gives a
                // clear message instead of a form with the photo's first line as the medicine name.
                if (res.batch.isBlank() && res.expiry.isBlank() && res.qty == 0 && ArogyaMedScan.matchItem(res.name, ArogyaRegistryLogic.catalog(store.state.value.stockItems).map { it.name }).isBlank()) error(tr("No medicine name, batch or expiry was found on this photo. Check that it is a medicine strip, box or sachet and take the photo again in good light.", "इस फ़ोटो पर दवा का नाम, बैच या एक्सपायरी नहीं मिली। देखें कि यह दवा की पट्टी, डिब्बा या पाउच है और अच्छी रोशनी में दोबारा फ़ोटो लें।"))
                        val eng = if (seen != null) ArogyaPhotoVision.LABEL + " · " + eng0 else eng0
                        medScan = res; medEngine = eng; medMs = System.currentTimeMillis() - t; medSaved = false
                        medMatched = ArogyaMedScan.matchItem(res.name,
                            ArogyaRegistryLogic.catalog(store.state.value.stockItems).map { it.name })
                        val cloud = !eng.contains("offline", ignoreCase = true)
                        ticks += ArogyaAiTick("medicine scan", "दवा स्कैन", "ML Kit text + $eng", medMs, cloud)
                        Log.i("ArogyaDemo", "AROGYA_MEDSCAN name=\"${res.name}\" batch=\"${res.batch}\" expiry=\"${res.expiry}\" qty=${res.qty} engine=$eng ms=$medMs")
                    }
                    "person" -> {
                        status = tr("Reading the photo…", "फ़ोटो पढ़ रहे हैं…")
                        val t = System.currentTimeMillis()
                        val bmp = decodePhoto(uri, 2000)
                        val ocrProc = MLKitProcessor()
                        val (ocr, lines) = try { withContext(Dispatchers.IO) { ocrProc.recognizeText(bmp) to runCatching { ocrProc.recognizeLines(bmp) }.getOrDefault(emptyList()) } }
                            finally { runCatching { ocrProc.close() } }
                        // Fixed rules first (table headings in any wording, "Label: value" lines); the phone AI then reads the
                        // page with its layout kept, only for details still missing. Rules win where both answer.
                        val rules = ArogyaTableOcr.readPerson(lines)
                        val missing = ArogyaTableOcr.CORE.filter { rules[it].isNullOrBlank() }
                        // 24 Nov 2026 (seen on the phone: nothing showed while the phone AI was still reading): what the phone
                        // read is shown at once, with the raw text; the phone AI then fills only the gaps.
                        val firstPreview = ArogyaPersonCsv.toBeneficiary(rules)
                        personPreview = firstPreview; personFields = rules; personPhoto = bmp to lines
                        personOcr = ArogyaTableOcr.rowText(lines).ifBlank { ocr }
                        personEngine = tr("On-phone rules (offline): ML Kit text", "फ़ोन पर नियम (ऑफ़लाइन): ML Kit अक्षर")
                        personAgreed = false; personSaved = false; personDue = ""
                        personMsg = if (missing.isEmpty()) "" else tr("Read ${ArogyaTableOcr.CORE.size - missing.size} of ${ArogyaTableOcr.CORE.size} details. The phone AI is reading the rest…",
                            "${ArogyaTableOcr.CORE.size} में से ${ArogyaTableOcr.CORE.size - missing.size} जानकारी पढ़ी। बाकी फ़ोन का AI पढ़ रहा है…")
                        // Online (Cloud first, or the phone's reading is incomplete): Qwen reads the photo like a
                        // person, Aadhaar blacked out first. Its values win; the phone's fill gaps (e.g. the Aadhaar).
                        val seen: Map<String, String>? = null   // person photos never go online (privacy); Gemma re-reads on request
                        val (fields, eng) = if (seen != null) (rules + seen) to ArogyaPhotoVision.LABEL
                            else if (missing.isEmpty()) rules to tr("On-phone rules (offline): every column read", "फ़ोन पर नियम (ऑफ़लाइन): हर कॉलम पढ़ा")
                            else { // The phone model may be slow, not loaded or find nothing: the review still opens.
                                val got = if (ocr.isBlank()) null else runCatching { ai?.extractPersonFields(ArogyaTableOcr.rowText(lines).ifBlank { ocr }) }
                                    .onFailure { if (it is CancellationException) throw it; Log.w("ArogyaDemo", "AROGYA_PERSON_READ phone_ai_failed ${it.message?.take(120)}") }.getOrNull()
                                ((got?.first ?: emptyMap()) + rules) to (if (got == null) tr("On-phone rules (offline): ML Kit text", "फ़ोन पर नियम (ऑफ़लाइन): ML Kit अक्षर")
                                    else if (rules.isEmpty()) got.second else tr("On-phone rules + ", "फ़ोन पर नियम + ") + got.second) }
                        Log.i("ArogyaDemo", "AROGYA_PERSON_READ rules=${rules.keys.joinToString(",")} ai_asked=${missing.isNotEmpty()} final=${fields.keys.joinToString(",")}")
                        // What the phone saw, without the values (for app_log.txt): rows, cells and the form of each cell.
                        Log.i("ArogyaDemo", "AROGYA_PERSON_OCR lines=${lines.size} ocr_chars=${ocr.length} rows=" + ArogyaTableOcr.rows(lines).joinToString("|") { r -> r.size.toString() } +
                            " headerless=${ArogyaTableOcr.headerlessRow(lines)?.keys?.joinToString(",") ?: "none"}")
                        // No name found: never a dead end. The review opens with what was captured, the missing details
                        // listed, and the "Read online with Gemini" button; Sunita can also type them.
                        val coreFound = ArogyaTableOcr.CORE.count { !fields[it].isNullOrBlank() }
                        personMsg = if (coreFound == 0) tr("⚠ This does not look like a registration slip, register page or card: no name, age, mobile, house, village or LMP was found. Check that it is the right document, then take the photo again.",
                            "⚠ यह पंजीकरण पर्ची, रजिस्टर या कार्ड नहीं लगता: नाम, उम्र, मोबाइल, मकान, गाँव या LMP नहीं मिला। सही कागज़ है, जाँचें और फिर से फ़ोटो लें।")
                            else if (fields["name"].isNullOrBlank()) tr("The phone could not read the name on this photo. Press \"Read again with Gemini Nano\" below, or type the details.",
                            "फ़ोन इस फ़ोटो पर नाम नहीं पढ़ पाया। नीचे \"ऑनलाइन पढ़ें\" दबाएँ, या जानकारी लिखें।") else listOfNotNull(
                            tr("Photo read by Gemini (cloud) online. Aadhaar was blacked out on the phone before sending.", "फ़ोटो Gemini (cloud) ने ऑनलाइन पढ़ी। भेजने से पहले आधार फ़ोन पर ही काला किया गया।").takeIf { seen != null },
                            tr("Aadhaar number read on the phone — saved encrypted, shown masked.", "आधार नंबर फ़ोन पर पढ़ा — सुरक्षित सेव, छिपाकर दिखाया।").takeIf { !fields["aadhaar"].isNullOrBlank() }).joinToString(" ")
                        // Her corrections made while the AI was reading are kept.
                        if (personPreview == firstPreview) personPreview = ArogyaPersonCsv.toBeneficiary(fields)
                        personEngine = eng
                        personFields = fields; personPhoto = bmp to lines; onlineNote = ""
                        personOcr = ArogyaTableOcr.rowText(lines).ifBlank { ocr }
                        Log.i("ArogyaDemo", "AROGYA_DEMO_PERSON engine=\"$eng\" fields=${fields.keys.joinToString(",")}")
                        ticks += ArogyaAiTick("add person from photo", "फ़ोटो से नया व्यक्ति",
                            "ML Kit text + $eng", System.currentTimeMillis() - t, !eng.contains("offline", ignoreCase = true))
                    }
                    "sam" -> {
                        status = tr("Loading the photo…", "फ़ोटो लोड हो रही है…")
                        val bmp = decodePhoto(uri, 1280)
                        val jpeg = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
                        samBitmap = bmp
                        if (true) { // SAM 3.1 (online) retired: Gemma estimates on the phone; Sunita's taps are the count.
                            val lm = ai?.localModel()
                            if (ArogyaLocalVision.ready(lm)) {
                                status = tr("Gemini Nano is looking at the shelf…", "Gemini Nano शेल्फ़ देख रहा है…")
                                val t = System.currentTimeMillis()
                                val est = ArogyaLocalVision.estimateCount(lm, bmp, ArogyaKitPhrases.phrase("ORS"))
                                samMsg = if (est != null) tr("Gemini Nano estimates about $est ORS sachets. Sunita taps each one — her taps are the count.",
                                    "Gemini Nano का अनुमान लगभग $est ORS पैकेट। सुनीता हर एक दबाती हैं — उनकी गिनती ही मानी जाती है।")
                                    else tr("Gemini Nano could not estimate — count by tapping.", "Gemini Nano अनुमान नहीं लगा पाया — दबाकर गिनें।")
                                ticks += ArogyaAiTick("kit count estimate", "किट गिनती अनुमान", ArogyaLocalVision.LABEL, System.currentTimeMillis() - t, false)
                            } else samMsg = tr("Count by tapping each sachet in the photo.", "फ़ोटो में हर पैकेट दबाकर गिनें।")
                        } else {
                            status = tr("SAM 3.1 is counting…", "SAM 3.1 गिन रहा है…")
                            val t = System.currentTimeMillis()
                            val phrase = ArogyaKitPhrases.phrase("ORS")
                            val found = MetaOnline.api(context).sam("arogya_demo_kit", jpeg, phrase)
                            val count = ArogyaSamCount.count(found.map { it.confidence })
                            samMsg = "SAM 3.1 " + tr("found $count \"$phrase\" in ${(System.currentTimeMillis() - t) / 1000}s. Sunita confirms the count before it goes in the register.",
                                "\"$phrase\" $count मिला ${(System.currentTimeMillis() - t) / 1000} सेकंड में। रजिस्टर से पहले सुनीता गिनती पक्की करती हैं।")
                            ticks += ArogyaAiTick("SAM 3.1 count", "SAM 3.1 गिनती", "SAM 3.1 (online, retired)", System.currentTimeMillis() - t, true)
                            Log.i("ArogyaDemo", "AROGYA_SAM_COUNT item=\"ORS\" phrase=\"$phrase\" found=${found.size} counted=$count ms=${System.currentTimeMillis() - t}")
                        }
                    }
                }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                status = tr("This step could not finish: ", "यह चरण पूरा नहीं हुआ: ") + (e.message ?: "")
            } finally {
                busy = false
                if (temp) runCatching { context.contentResolver.delete(uri, null, null) }
            }
        }
    }
    val shoot = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val u = shotUri; shotUri = null
        if (u != null) { if (ok) handlePhoto(u, true) else runCatching { context.contentResolver.delete(u, null, null) } }
    }
    val camPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { g ->
        if (g) {
            val u = ArogyaCameraFiles.newPhotoUri(context, "demo")
            if (u != null) { shotUri = u; ArogyaPhotoGuard.hold(context); runCatching { shoot.launch(u) } }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u -> if (u != null) handlePhoto(u, false) }
    fun takePhoto(forWhat: String) { photoFor = forWhat; camPerm.launch(android.Manifest.permission.CAMERA) }
    fun choosePhoto(forWhat: String) { photoFor = forWhat; ArogyaPhotoGuard.hold(context); pick.launch(arrayOf("image/*")) }

    Dialog(onDismissRequest = { exitAsk = true }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            if (!started) {
                val (hiVoice, enVoice) = remember(tts) { speech.offlineVoices() }
                val resumeAt = demoPrefs.getInt("last_scene_w$wf", 0)
                Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 20.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Spacer(Modifier.height(12.dp))
                    Text("ArogyaDoot", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                    Text(tr("Guided demo · 3 workflows · every step runs live", "गाइडेड डेमो · 3 वर्कफ़्लो · हर चरण लाइव"),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
                        Text(tr("Sample data · fictional village", "नमूना डेटा · काल्पनिक गाँव"),
                            Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                    }
                    HorizontalDivider()
                    Text(tr("Language", "भाषा"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !demoHindi, onClick = { demoHindi = false }, label = { Text("English") })
                        FilterChip(selected = demoHindi, onClick = { demoHindi = true }, label = { Text("हिन्दी") })
                    }
                    Text(tr("AI runs on", "AI कहाँ चले"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !cloudMode, onClick = { ArogyaCloud.setCloudFirst(context, false); cloudMode = false },
                            label = { Text(tr("📱 Phone (offline)", "📱 फ़ोन (ऑफ़लाइन)")) })
                        FilterChip(selected = cloudMode, onClick = { ArogyaCloud.setCloudFirst(context, true); cloudMode = true },
                            label = { Text(tr("☁ Cloud (Gemini)", "☁ क्लाउड (Gemini)")) })
                    }
                    Text((if (online) tr("Internet: on", "इंटरनेट: चालू") else tr("Internet: off — cloud steps fall back to the phone", "इंटरनेट: बंद — क्लाउड चरण फ़ोन पर चलेंगे")) +
                        "  ·  " + tr("Voices: ", "आवाज़: ") + (if (hiVoice) "हिन्दी ✓" else "हिन्दी ✗") + " " + (if (enVoice) "English ✓" else "English ✗"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!hiVoice || !enVoice) TextButton(onClick = {
                        runCatching { context.startActivity(Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)) }
                    }) { Text(tr("Install offline voice", "ऑफ़लाइन आवाज़ इंस्टॉल करें")) }
                    Text(tr("Choose a workflow", "वर्कफ़्लो चुनें"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    ArogyaDemoScript.workflows.forEach { w ->
                        val sel = w.id == wf
                        Card(Modifier.fillMaxWidth().clickable { wf = w.id },
                            colors = CardDefaults.cardColors(containerColor = if (sel) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text((if (sel) "● " else "○ ") + "${w.id}. " + (if (demoHindi) w.hi else w.title), fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleSmall)
                                Text(if (demoHindi) w.lineHi else w.line, style = MaterialTheme.typography.bodySmall)
                                Text(tr("${w.scenes.size} screens", "${w.scenes.size} स्क्रीन"), style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    // 24 Nov 2026 (project owner: "edits are lost"): the demo rebuilds the 50 sample people with today's dates.
                    Text(tr("Starting resets the 50 fictional sample people to today's story (changes made to them are replaced). Your real patients are never changed.",
                        "शुरू करने पर 50 काल्पनिक नमूना लोग आज की कहानी पर फिर से बनते हैं (उनमें किए बदलाव हट जाते हैं)। आपके असली मरीज़ कभी नहीं बदलते।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { resetRun(); scene = 0; ready = false; started = true }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(if (resumeAt in 1 until n) tr("Start over", "शुरू से") else tr("Start the demo", "डेमो शुरू करें"),
                            style = MaterialTheme.typography.titleSmall)
                    }
                    if (resumeAt in 1 until n) OutlinedButton(onClick = { resetRun(); scene = resumeAt; ready = false; started = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("Resume at screen ${resumeAt + 1}", "स्क्रीन ${resumeAt + 1} से आगे"), maxLines = 1)
                    }
                    TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(tr("Close", "बंद")) }
                }
                return@Surface
            }
            if (!ready) {
                Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("Getting the demo ready", "डेमो तैयार हो रहा है"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (status.isNotBlank()) Text(status)
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { started = false; status = "" }) { Text(tr("‹ Back", "‹ पीछे")) }
                        Spacer(Modifier.weight(1f))
                        Button(onClick = onClose) { Text(tr("Close", "बंद")) }
                    }
                }
                return@Surface
            }
            if (ArogyaDemoNav.isEnd(scene, n)) {
                val phoneTicks = ticks.filter { !it.cloud }; val cloudTicks = ticks.filter { it.cloud }
                Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spacer(Modifier.height(12.dp))
                    Text("✓ " + tr("Demo complete", "डेमो पूरा"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary)
                    Text(tr("Thank you", "धन्यवाद"), style = MaterialTheme.typography.titleMedium)
                    Text(tr("${ticks.size} AI steps ran live: ${phoneTicks.size} on this phone, ${cloudTicks.size} online (Gemini).",
                        "${ticks.size} AI चरण लाइव चले: ${phoneTicks.size} इसी फ़ोन पर, ${cloudTicks.size} ऑनलाइन (Gemini)।"))
                    Spacer(Modifier.weight(1f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(onClick = { go(n - 1) }) { Text(tr("◀ Back", "◀ पीछे")) }
                        Spacer(Modifier.weight(1f))
                        OutlinedButton(onClick = { speech.stop(); started = false; ready = false }) { Text(tr("Workflows", "वर्कफ़्लो")) }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = onClose) { Text(tr("Close", "बंद")) }
                    }
                }
                return@Surface
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                // Top bar: one compact row (chip · Scene N/M · EN|हिं · 🔊 · ⋮) + progress. Stays ≤ 72 dp.
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val sc = scenes[scene]
                    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.weight(1f, fill = false)) {
                        Text(if (demoHindi) sc.screenHi else sc.screen,
                            Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    Text("${scene + 1}/$n", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f), maxLines = 1)
                    FilterChip(selected = true, onClick = { speech.stop(); demoHindi = !demoHindi },
                        label = { Text(if (demoHindi) "हिं" else "EN", style = MaterialTheme.typography.labelSmall) })
                    FilterChip(selected = narrate, onClick = { speech.stop(); noteJob?.cancel(); narrate = !narrate },
                        label = { Text("🔊", style = MaterialTheme.typography.labelSmall) })
                    Box {
                        TextButton(onClick = { menuOpen = true }, contentPadding = PaddingValues(4.dp)) {
                            Text("⋮", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(text = { Text(if (techDetails) tr("Hide technical details", "तकनीकी जानकारी छिपाएँ")
                                else tr("Show technical details", "तकनीकी जानकारी दिखाएँ")) },
                                onClick = { menuOpen = false; techDetails = !techDetails })
                            if (busy) DropdownMenuItem(text = { Text(tr("↻ Stop and restart this step", "↻ यह चरण रोककर फिर शुरू करें")) },
                                onClick = { menuOpen = false; replay(); busy = false })
                            DropdownMenuItem(text = { Text(tr("Exit demo", "डेमो बंद करें")) },
                                onClick = { menuOpen = false; exitAsk = true })
                        }
                    }
                }
                LinearProgressIndicator(progress = (scene + 1) / n.toFloat(), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp))
                Text(if (demoHindi) scenes[scene].hi else scenes[scene].title, style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
                // 29 Nov 2026: photos of cards and ID documents carry names, dates of birth and numbers: they are read on this
                // phone only, in both modes, and the screen says so plainly (no Phone/Cloud choice that would not apply).
                if (scenes[scene].id in setOf("card", "addperson")) {
                    Text(tr("🔒 Read on this phone only — personal details (names, dates of birth, numbers) never leave the phone",
                        "🔒 सिर्फ़ इसी फ़ोन पर पढ़ा जाता है — निजी जानकारी (नाम, जन्म तिथि, नंबर) फ़ोन से बाहर नहीं जाती"),
                        style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color(0xFF15803D))
                } else if (scenes[scene].id in aiScenes) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("AI on:", "AI:"), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilterChip(selected = !cloudMode, onClick = {
                        if (cloudMode) { ArogyaCloud.setCloudFirst(context, false); cloudMode = false; replay() }
                    }, label = { Text(tr("📱 Phone", "📱 फ़ोन"), style = MaterialTheme.typography.labelMedium) })
                    FilterChip(selected = cloudMode, onClick = {
                        if (!cloudMode) { ArogyaCloud.setCloudFirst(context, true); cloudMode = true; replay() }
                    }, label = { Text(tr("☁ Cloud", "☁ क्लाउड"), style = MaterialTheme.typography.labelMedium) })
                    if (cloudMode && !online) Text(tr("offline → phone", "ऑफ़लाइन → फ़ोन"), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error)
                }
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                    // 24 Nov 2026 (gap U1): the wait is visible, and Next unlocks when the step is done (it used to cancel it).
                    val busySecs by produceState(0, busy) { val t0 = System.currentTimeMillis(); while (true) { value = ((System.currentTimeMillis() - t0) / 1000).toInt(); delay(1000) } }
                    Text(tr("Working… $busySecs s · Next unlocks when this step is done", "काम चल रहा है… $busySecs से. · यह चरण पूरा होने पर Next खुलेगा"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (status.isNotBlank()) Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                // The presenter's action button for this screen (Ask SOP has its own question box and Ask button below).
                val actId = scenes.getOrNull(scene)?.id.orEmpty()
                if (actId in manualSteps && actId != "sops" && scene !in ran) {
                    val actLabel = when (actId) {
                        "voice" -> tr("▶ Play Sunita's voice note", "▶ सुनीता का वॉइस नोट चलाएँ")
                        "danger" -> tr("⚠ Check danger signs", "⚠ खतरे के लक्षण जाँचें")
                        "anm" -> tr("✍ Draft the message to the ANM", "✍ ANM के लिए संदेश लिखें")
                        "refill" -> tr("📦 Check the kit and write the refill request", "📦 किट जाँचें और रिफिल अनुरोध लिखें")
                        else -> tr("📝 Make today's 3 questions", "📝 आज के 3 सवाल बनाएँ")
                    }
                    Button(onClick = { speech.stop(); actTick = scene }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Text(actLabel, style = MaterialTheme.typography.titleMedium) }
                }
                val b = hero; val sp = spec
                if (b == null || sp == null) { Text(tr("Preparing…", "तैयारी…")) }
                else {
                    // Short scenes grow the narration (up to 22 sp) instead of leaving dead space.
                    val narrSize = 16.sp
                    val narrStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = narrSize, lineHeight = narrSize * 1.4)
                    val sceneTicks = ticks.drop(tickMark)
                    val ruleScene = scenes.getOrNull(scene)?.id in setOf("plan", "due", "form", "danger", "refill")
                    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                    @Composable fun sent(i: Int, s: String) {
                        val on = i == caption && narrate
                        Text(s, style = narrStyle, fontWeight = if (on) FontWeight.Bold else null,
                            color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().background(
                                if (on) MaterialTheme.colorScheme.primaryContainer
                                else androidx.compose.ui.graphics.Color.Transparent).padding(vertical = 2.dp))
                    }
                    // Aim first (what this screen is for), then "How" (the narration, read aloud).
                    @Composable fun aimCard() {
                        val sc = scenes.getOrNull(scene) ?: return
                        val aim = if (demoHindi) sc.aimHi else sc.aim
                        if (aim.isBlank()) return
                        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                            Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
                                // 23 Nov 2026 (demo recording): the ASHA's problem this screen solves, in one line.
                                Text("😟 " + tr("The problem today", "आज की परेशानी"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer)
                                Text(aim, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                        }
                    }
                    // Slim one-line AI chip row, expandable; nothing at all when the scene has no AI step.
                    @Composable fun aiChips() {
                        if (!techDetails || (sceneTicks.isEmpty() && !ruleScene)) return
                        Row(Modifier.fillMaxWidth().clickable { aiWorkOpen = !aiWorkOpen }
                            .horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ruleScene) Text("⚙ " + tr("Fixed rule", "तय नियम"), style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            sceneTicks.firstOrNull()?.let { first ->
                                Text("✨ " + (if (demoHindi) first.featureHi else first.feature) +
                                    " · ${first.model}" + (if (first.ms > 0) " · ${secs(first.ms)}" else "") +
                                    (if (sceneTicks.size > 1) "  +${sceneTicks.size - 1} ${if (aiWorkOpen) "▲" else "▼"}" else ""),
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            }
                        }
                        if (aiWorkOpen) sceneTicks.drop(1).forEach { t ->
                            Text("• " + (if (demoHindi) t.featureHi else t.feature) + " · ${t.model}" +
                                (if (t.ms > 0) " · ${secs(t.ms)}" else ""), style = MaterialTheme.typography.bodySmall) }
                    }
                    val liveBody: @Composable () -> Unit = {
                        DemoSceneBody(scenes.getOrNull(scene)?.id.orEmpty(), demoHindi, tr = { en, hi -> tr(en, hi) },
                            waitingTap = scenes.getOrNull(scene)?.id.orEmpty().let { it in manualSteps && it != "sops" } && scene !in ran, data = data, visits = visits, b = b, sp = sp, column = column,
                        filled = filled, formModel = formModel, formMs = formMs, formConfirmed = formConfirmed, onConfirmForm = { formConfirmed = true },
                        onEditFilled = { id, value -> filled[id]?.let { old -> filled = filled + (id to old.copy(value = value, source = "asha")) } },
                        onEditCardField = { i, value -> card?.let { r -> card = r.copy(fields = r.fields.mapIndexed { j, f -> if (j == i) f.copy(value = value) else f }) } },
                        transcript = transcript, transcriptEngine = if (techDetails) transcriptEngine else "", transcriptLive = transcriptLive,
                        notePlaying = notePlaying, noteFlow = if (techDetails) noteFlow else "",
                        // Ask SOP scene: the real answer card's buttons, over the demo's own result (same passages, no new search).
                        sopExtras = ai?.let { engine -> sopNavDemo?.let { r -> SopAnswerExtras(
                            translate = { text, toHindi -> engine.sopTranslate(text, toHindi) },
                            checkOnline = { engine.sopCheckOnline(r) },
                            explainFamily = { answer, quote, h -> engine.familyExplainDetailed(answer, quote, h).let { (txt, by, _) -> txt to by } },
                            section = { kind -> engine.sopSection(r, kind) }) } },
                        dangers = dangers, sop = sop, sopFollow = sopFollow, sopOnline = sopOnline, sopOnlineSkip = sopOnlineSkip,
                        sopNavDemo = sopNavDemo, sopNavPlan = sopNavPlan,
                        sopDemoClarification = sopDemoClarification,
                        onSopDemoClarificationChange = { sopDemoClarification = it },
                        onSopDemoClarificationSubmit = {
                            val plan = sopNavPlan
                            if (plan != null && !busy) {
                                busy = true
                                scope.launch {
                                    try {
                                        val asked = sopNavDemo?.followUp.orEmpty()
                                        val turn = SopClarificationTurn(asked, sopDemoClarification, listOf(SopQuestionReply(asked, sopDemoClarification)))
                                        val turns = sopNavDemo?.turns.orEmpty() + turn
                                        sopNavDemo = ai?.sopNavigate(plan, turns)
                                        sopDemoClarification = ""
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (e: Exception) { status = e.message ?: "Guide search failed" }
                                    finally { busy = false }
                                }
                            }
                        },
                        sopGold = sopGold, onReadGold = {
                            val txt = sopGold?.text.orEmpty()
                            if (txt.isBlank()) return@DemoSceneBody
                            val (hiVoice, enVoice) = speech.offlineVoices()
                            if ((if (demoHindi) hiVoice else enVoice)) {
                                val sents = txt.split(if (demoHindi) "।" else ".").map { it.trim() }.filter { it.isNotBlank() }
                                speech.speakAll(context, sents.ifEmpty { listOf(txt) }, demoHindi, onSentence = {}, onDone = {})
                            } else status = tr("Offline voice missing — install it from the start screen.", "ऑफ़लाइन आवाज़ नहीं है — शुरू वाली स्क्रीन से इंस्टॉल करें।")
                        },
                        onOpenSource = { ArogyaSpeakers.stopAll(); openSource = it },
                        onOpenSopSource = { ArogyaSpeakers.stopAll(); selectedSopSource = it },
                        secs = { secs(it) },
                        demoMsg = demoMsg, onDemoMsg = { demoMsg = it }, anm = anm, anmModel = if (techDetails) anmModel else "",
                        guideDocs = guideDocs, onOpenLibrary = { libraryOpen = true },
                        card = card, cardModel = cardModel, cardChecked = cardChecked, onCheckCard = { i, on ->
                            cardChecked = if (on) cardChecked + i else cardChecked - i },
                        cardApplied = cardApplied, onApplyCard = {
                            val cur = store.state.value.beneficiaries.firstOrNull { it.id == b.id } ?: return@DemoSceneBody
                            val fields = (card?.fields.orEmpty()).filterIndexed { i, _ -> i in cardChecked }
                            val after = ArogyaCardApply.apply(cur, fields)
                            vaccinesAdded = (after.mcp.vaccines.keys - cur.mcp.vaccines.keys).map { ArogyaSchedule.VACCINE_NAMES[it] ?: it }
                            weightAdded = fields.firstOrNull { it.key == "weight" }?.value.orEmpty()
                            // Same as the real app: the card values and one ASHA-diary line for this child, together.
                            store.update { reg -> ArogyaCardApply.record(reg, b.id, fields) }
                            cardApplied = true
                            if (vaccinesAdded.isNotEmpty()) updates = updates + tr("✓ MCP card immunization: ", "✓ MCP कार्ड टीकाकरण: ") + vaccinesAdded.joinToString()
                            // The immunization register lists only doses due this month, so the card itself is the proof here.
                            addOpens("card", tr("MCP card · immunization page · ", "MCP कार्ड · टीकाकरण पेज · ") + (vaccinesAdded.joinToString().ifBlank { tr("no new vaccine", "कोई नया टीका नहीं") }) +
                                (if (weightAdded.isNotBlank()) tr(" · weight $weightAdded", " · वज़न $weightAdded") else "") to "card:${b.id}")
                        }, vaccinesAdded = vaccinesAdded, weightAdded = weightAdded,
                        onTakePhoto = { takePhoto(it) }, onChoosePhoto = { choosePhoto(it) },
                        medScan = medScan, medEngine = medEngine, medMs = medMs, medOcrLen = medOcrLen, medMatched = medMatched,
                        medSaved = medSaved, onSaveMed = {
                            val s = medScan ?: return@DemoSceneBody
                            val item = medMatched.ifBlank { s.name.ifBlank { return@DemoSceneBody } }
                            val known = medMatched.isNotBlank()
                            store.update { reg ->
                                val items = if (known) reg.stockItems else reg.stockItems + StockItem(item, "units", 0)
                                reg.copy(stockItems = items, stock = reg.stock + StockTxn(id = "demo-scan-${System.currentTimeMillis()}", item = item,
                                    qty = s.qty.coerceAtLeast(0), note = "Demo scan", kind = "receive",
                                    batch = s.batch, expiry = ArogyaMedScan.normExpiry(s.expiry), source = tr("Demo", "डेमो")))
                            }
                            medSaved = true
                            stockDelta = stockDelta + "$item: +${s.qty.coerceAtLeast(0)}"
                            updates = updates + tr("✓ Stock register · $item +${s.qty.coerceAtLeast(0)} (batch ${s.batch.ifBlank { "—" }})", "✓ स्टॉक रजिस्टर · $item +${s.qty.coerceAtLeast(0)} (बैच ${s.batch.ifBlank { "—" }})")
                            addOpens("medscan", tr("Drug-kit stock register · $item +${s.qty.coerceAtLeast(0)}", "दवा किट स्टॉक रजिस्टर · $item +${s.qty.coerceAtLeast(0)}") to "stock")
                        },
                        samBitmap = samBitmap, samMsg = samMsg,
                        saved = saved, savedReferral = savedReferral, shareMsg = shareMsg, onSharePdf = {
                            val v = savedVisit
                            if (v == null) { shareMsg = tr("Save finished without a visit record.", "सेव में विज़िट नहीं बना।"); return@DemoSceneBody }
                            shareMsg = tr("Making the PDF…", "PDF बना रहे हैं…")
                            manualJob = scope.launch {
                                val ok = ArogyaShare.shareVisitPdf(context, v)
                                shareMsg = if (ok) tr("PDF shared.", "PDF भेजा।") else tr("Could not make the PDF.", "PDF नहीं बना।")
                            }
                        },
                        quizItems = quizItems, quizChoice = quizChoice, onAnswer = { qi, oi -> quizChoice = quizChoice + (qi to oi) },
                        quizModel = quizModel, quizMs = quizMs, ticks = ticks, dangersRan = dangersRan, onDeepLink = onDeepLink,
                        familyText = familyText, familyModel = familyModel, familySrc = familySrc, familyHi = familyHi, onReadFamily = { inHindi ->
                            // 24 Nov 2026 review: the guide passage is English; it used to be read by the Hindi voice, which garbles it.
                            // English is read by the English voice; Hindi is read from the Hindi version (made on the first tap).
                            fun say(text: String, hiVoice: Boolean) {
                                val sents = text.split(Regex("(?<=[।.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
                                speech.speakAll(context, sents.ifEmpty { listOf(text) }, hiVoice, onSentence = {}, onDone = {})
                            }
                            if (!inHindi) say(familyText, false)
                            else if (!speech.offlineVoices().first) status = tr("Hindi offline voice missing — install it from the start screen.", "हिंदी ऑफ़लाइन आवाज़ नहीं है — शुरू वाली स्क्रीन से इंस्टॉल करें।")
                            else if (familyHi.isNotBlank()) say(familyHi, true)
                            else if (!busy) {
                                busy = true; speech.stop()
                                manualJob = scope.launch {
                                    try {
                                        val (hi, by) = ai?.sopTranslate(familyText, toHindi = true) ?: (null to "")
                                        if (hi.isNullOrBlank()) status = tr("The Hindi version could not be made — read it in English or open the page.", "हिंदी रूप नहीं बन सका — अंग्रेज़ी में सुनें या पन्ना खोलें।")
                                        else { familyHi = hi; ticks += ArogyaAiTick("Hindi for the family", "परिवार के लिए हिंदी", by, 0, ArogyaAiUsed.online(by)); say(hi, true) }
                                    } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                                    catch (e: Exception) { status = e.message ?: "Translation failed" }
                                    finally { busy = false }
                                }
                            }
                        },
                        personPreview = personPreview, personMsg = personMsg, personAgreed = personAgreed,
                        onAgreePerson = { personAgreed = it }, personSaved = personSaved, personDue = personDue,
                        onSavePerson = {
                            val p = personPreview ?: return@DemoSceneBody
                            val np0 = p.copy(id = "demo-person-${System.currentTimeMillis()}", demo = true)
                            // Workflow 1: the slip is a pregnancy registration; the ANC page follows from her LMP.
                            val np = if (wf == 1 && np0.category != BenCategory.PREGNANT) np0.copy(category = BenCategory.PREGNANT) else np0
                            // 11 Nov 2026 (AM): a failed save (registers still loading) was an uncaught crash in the demo.
                            val saved = runCatching { store.update { reg -> reg.copy(beneficiaries = reg.beneficiaries + np) } }
                                .onFailure { Log.w("ArogyaDemo", "AROGYA_DEMO_PERSON_SAVE_FAILED ${it.javaClass.simpleName}: ${it.message?.take(200)}") }.isSuccess
                            if (!saved) { personMsg = tr("Could not save yet — the registers are still opening. Try again in a moment.", "अभी सेव नहीं हुआ — रजिस्टर खुल रहे हैं। थोड़ी देर में फिर दबाएँ।"); return@DemoSceneBody }
                            if (wf == 1) { hero = np; spec = ArogyaOfficialForms.MCP_ANC; column = ArogyaOfficialForms.columnFor(np, "mcp_anc", store.state.value.forms)
                                updates = updates + tr("✓ Village + pregnancy register: ${np.name} added from the slip photo", "✓ गाँव + गर्भवती रजिस्टर: ${np.name} पर्ची की फ़ोटो से जुड़ीं") }
                            addOpens("addperson", tr("Village register · ${np.name} added (${np.household.ifBlank { "—" }})", "गाँव रजिस्टर · ${np.name} जुड़ीं (${np.household.ifBlank { "—" }})") to "village:${np.id}")
                            if (np.category == BenCategory.PREGNANT) addOpens("addperson",
                                tr("Pregnant women (ANC) register · ${np.name}" + (ArogyaRegistryLogic.edd(np)?.let { " · EDD $it" } ?: ""), "गर्भवती (ANC) रजिस्टर · ${np.name}" + (ArogyaRegistryLogic.edd(np)?.let { " · EDD $it" } ?: "")) to "anc:${np.id}")
                            addOpens("addperson", tr("MCP card p.3 · identification filled", "MCP कार्ड पेज 3 · पहचान भरी") to "card:${np.id}")
                            personDue = ArogyaSchedule.forBeneficiary(np, emptyList(), LocalDate.now())
                                .firstOrNull { !it.done }?.let { "${it.label} (${it.due})" }
                                ?: tr("No dues — registered.", "कुछ बाकी नहीं — दर्ज हो गया।")
                            personSaved = true
                        },
                        savedSummary = savedSummary, cardDoc = cardDoc, onViewCard = {
                            val cur = store.state.value.beneficiaries.firstOrNull { it.id == b.id } ?: return@DemoSceneBody
                            val d = store.mcpDoc(cur, store.state.value.beneficiaries, LocalDate.now())
                            val (html, changed) = ArogyaDocRender.demoMark(cardBeforeHtml, d.html, demoHindi)
                            cardDoc = d.copy(html = html); cardChanged = changed
                        }, cardShareBusy = cardShareBusy,
                        onShareCard = {
                            cardShareBusy = true
                            manualJob = scope.launch {
                                try {
                                    val cur = store.state.value.beneficiaries.firstOrNull { it.id == b.id }
                                    if (cur == null || !store.shareMcpPdf(cur, store.state.value.beneficiaries, LocalDate.now()))
                                        status = tr("Could not create the PDF.", "PDF नहीं बना।")
                                } finally { cardShareBusy = false }
                            }
                        },
                        onPrintCard = {
                            val doc = cardDoc ?: return@DemoSceneBody
                            cardShareBusy = true
                            manualJob = scope.launch {
                                try {
                                    val bytes = store.renderDoc(doc)
                                    if (bytes == null || !ArogyaPrint.printPdf(context, "MCP card", bytes))
                                        status = tr("Print failed.", "छपाई नहीं हुई।")
                                } finally { cardShareBusy = false }
                            }
                        },
                        onCloseCard = { cardDoc = null }, cardChanged = cardChanged, remembered = rememberedTimes,
                        updates = updates, stockDelta = stockDelta, refillText = refillText,
                        opens = scenes.getOrNull(scene)?.id.let { id -> if (id == "summary") opensBy.values.flatten().distinctBy { it.second } else opensBy[id.orEmpty()].orEmpty() }, onOpen = { openDoc(it) }, formNote = formNote, personEngine = personEngine,
                        sopQ = sopAskText.ifBlank { ArogyaDemoScript.question(wf, demoHindi) }, sopF = ArogyaDemoScript.followUp(wf, demoHindi),
                        sopAsked = scene in ran, sopAskText = sopAskText, onSopAskText = { sopAskText = it.take(300) },
                        onSopAsk = { speech.stop(); sopFollowAsked = false; actTick = scene }, sopFollowAsked = sopFollowAsked,
                        onSopFollow = {
                            // The workflow's follow-up, asked the way Ask SOP asks one: the first question + the follow-up.
                            val engine = ai
                            if (engine != null && !busy) {
                                busy = true; speech.stop()
                                status = tr("Looking up the follow-up in the guidelines…", "आगे का सवाल गाइड में खोज रहे हैं…")
                                scope.launch {
                                    try {
                                        val root = sopAskText.trim().ifBlank { ArogyaDemoScript.question(wf, demoHindi) }
                                        val parsed = engine.sopInterpret(root + SOP_FOLLOW_UP_MARK + ArogyaDemoScript.followUp(wf, demoHindi))
                                        sopNavPlan = parsed
                                        sopNavDemo = engine.sopNavigate(parsed)
                                        sopFollowAsked = true; status = ""
                                    } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                        status = tr("This step could not finish: ", "यह चरण पूरा नहीं हुआ: ") + (e.message ?: "")
                                    } finally { busy = false }
                                }
                            }
                        },
                        onConfirmSave = { formConfirmed = true; replay() }, onEditPerson = { personPreview = it },
                        personFields = personFields, personOcr = personOcr, onlineBusy = onlineBusy, onlineNote = onlineNote, onReadOnline = { readOnline(it) })
                    }
                    val listState = rememberLazyListState()
                    LaunchedEffect(caption, scene) { if (caption in lines().indices) listState.animateScrollToItem(caption) }
                    // 24 Nov 2026 (gap U2): once the story is told and no step is running, the result card scrolls into view.
                    LaunchedEffect(busy, narrDone, narrate, scene) {
                        if (!landscape && !busy && (narrDone || !narrate)) runCatching { listState.animateScrollToItem(1 + lines().size + (if (narrDone) 1 else 0)) }
                    }
                    if (!landscape) {
                        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState,
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            item { aimCard() }
                            itemsIndexed(lines()) { i, s -> sent(i, s) }
                            if (narrDone) item {
                                Text(tr("▶ Next when ready", "▶ तैयार हों तो Next"),
                                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            }
                            item {
                                Card(Modifier.fillMaxWidth().clickable { liveExpanded = true }) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        aiChips()
                                        liveBody()
                                    }
                                }
                            }
                        }
                    } else {
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            LazyColumn(Modifier.weight(1f).fillMaxHeight(), state = listState,
                                verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                item { aimCard() }
                                itemsIndexed(lines()) { i, s -> sent(i, s) }
                                if (narrDone) item {
                                    Text(tr("▶ Next when ready", "▶ तैयार हों तो Next"),
                                        fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                                Card(Modifier.fillMaxWidth().clickable { liveExpanded = true }) {
                                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        aiChips()
                                        liveBody()
                                    }
                                }
                            }
                        }
                    }
                    if (liveExpanded) Dialog(onDismissRequest = { liveExpanded = false },
                        properties = DialogProperties(usePlatformDefaultWidth = false)) {
                        Surface(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize().padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr("Tap ✕ when done", "हो जाए तो ✕ दबाएँ"),
                                        style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { liveExpanded = false }) { Text("✕") }
                                }
                                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)) { liveBody() }
                            }
                        }
                    }
                }
                // Bottom bar: fixed, Next widest. Exit lives in the top-bar ⋮ menu.
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val pad = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                    OutlinedButton(onClick = { go(scene - 1) }, enabled = scene > 0 && !busy, modifier = Modifier.weight(1f), contentPadding = pad) {
                        Text(tr("◀ Back", "◀ पीछे"), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }
                    OutlinedButton(onClick = { replay() }, enabled = !busy, modifier = Modifier.weight(1f), contentPadding = pad) {
                        Text(tr("⟳ Replay", "⟳ दोबारा"), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }
                    Button(onClick = { go(scene + 1) }, enabled = !busy, modifier = Modifier.weight(1.4f), contentPadding = pad) {
                        Text(if (busy) tr("Working…", "चल रहा है…") else tr("Next ▶", "आगे ▶"), maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }
                }
            }
            if (exitAsk) AlertDialog(onDismissRequest = { exitAsk = false },
                title = { Text(tr("Exit the demo?", "डेमो बंद करें?")) },
                text = { Text(tr("Your place (scene ${scene + 1} of $n) is saved — you can resume later.", "आपकी जगह (सीन ${scene + 1} / $n) सेव है — बाद में आगे बढ़ सकते हैं।")) },
                confirmButton = { Button(onClick = { speech.stop(); manualJob?.cancel(); onClose() }) { Text(tr("Exit", "बंद करें")) } },
                dismissButton = { TextButton(onClick = { exitAsk = false }) { Text(tr("Stay", "रुकें")) } })
            viewDoc?.let { (title, d) -> ArogyaDocPdf.Viewer(d, title, cardShareBusy, demoHindi, onBack = { viewDoc = null },
                onSharePdf = { cardShareBusy = true; manualJob = scope.launch { try { store.renderDoc(d)?.let { bytes -> store.shareFile(ArogyaDocPdf.fileName(title, ".pdf"), "application/pdf", bytes) } } finally { cardShareBusy = false } } },
                onPrint = { cardShareBusy = true; manualJob = scope.launch { try { store.renderDoc(d)?.let { bytes -> ArogyaPrint.printPdf(context, title, bytes) } } finally { cardShareBusy = false } } }) }
            selectedSopSource?.let { src ->
                SopNavSourceReader(src, ai, demoHindi, onClose = { selectedSopSource = null })
            }
            openSource?.let { s -> AlertDialog(onDismissRequest = { openSource = null; sourceErr = "" },
                title = { Text(s.title, style = MaterialTheme.typography.titleMedium) },
                text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.locator.isNotBlank()) Text(s.locator.replaceFirstChar { it.uppercase() }, fontWeight = FontWeight.Bold)
                    Text(tr("Text read from the guide:", "गाइड में लिखा है:"), style = MaterialTheme.typography.labelMedium)
                    if (s.excerpt.isBlank()) Text(tr("The passage text was not recorded for this source.", "इस स्रोत का पाठ उपलब्ध नहीं है।")) else ArogyaPassageText(s)
                    if (s.highlights.isNotEmpty()) Text(tr("Highlighted: the sentences this answer came from.", "हाइलाइट: जिन वाक्यों से उत्तर बना।"), style = MaterialTheme.typography.bodySmall)
                    if (!s.url.startsWith("http")) Text(tr("No online copy is linked for this document.", "इस दस्तावेज़ की ऑनलाइन प्रति उपलब्ध नहीं है।"), style = MaterialTheme.typography.bodySmall)
                    if (sourceErr.isNotBlank()) Text(sourceErr, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                } },
                confirmButton = { if (s.url.startsWith("http")) Button(onClick = {
                    runCatching { uriHandler.openUri(s.url) }.onFailure { sourceErr = tr("No browser or PDF viewer is available.", "ब्राउज़र या PDF नहीं खुला।") }
                }) { Text(tr("Open guideline", "गाइडलाइन खोलें")) } },
                dismissButton = { TextButton(onClick = { openSource = null; sourceErr = "" }) { Text(tr("Close", "बंद करें")) } }) }
            if (libraryOpen) ArogyaGuideLibrary(demoHindi, ai, store,
                onAskGuide = { _, _ -> libraryOpen = false; scenes.indexOfFirst { it.id == "sops" }.takeIf { it >= 0 }?.let { go(it) } }, onClose = { libraryOpen = false })
        }
    }
}

@Composable
private fun DemoSceneBody(sceneId: String, hindi: Boolean, tr: (String, String) -> String, waitingTap: Boolean = false,
    data: RegistryData, visits: List<ArogyaVisit>, b: Beneficiary, sp: FormSpec, column: Int,
    filled: Map<String, FilledValue>, formModel: String, formMs: Long, formConfirmed: Boolean, onConfirmForm: () -> Unit,
    onEditFilled: (String, String) -> Unit = { _, _ -> }, onEditCardField: (Int, String) -> Unit = { _, _ -> },
    sopAsked: Boolean = true, sopAskText: String = "", onSopAskText: (String) -> Unit = {}, onSopAsk: () -> Unit = {},
    sopFollowAsked: Boolean = false, onSopFollow: () -> Unit = {},
    transcript: String, transcriptEngine: String, transcriptLive: Boolean,
    notePlaying: Boolean = false, noteFlow: String = "", sopExtras: SopAnswerExtras? = null,
    dangers: List<String>, sop: ArogyaAiResult?, sopFollow: ArogyaAiResult?, sopOnline: ArogyaAiResult?, sopOnlineSkip: Boolean,
    sopNavDemo: SopNavResults?, sopNavPlan: SopNavPlan?,
    sopDemoClarification: String,
    onSopDemoClarificationChange: (String) -> Unit,
    onSopDemoClarificationSubmit: () -> Unit,
    sopGold: ArogyaAiResult?, onReadGold: () -> Unit,
    onOpenSource: (ArogyaSource) -> Unit,
    onOpenSopSource: (SopNavSource) -> Unit, secs: (Long) -> String,
    demoMsg: String, onDemoMsg: (String) -> Unit, anm: String, anmModel: String,
    guideDocs: List<GuideDoc>?, onOpenLibrary: () -> Unit,
    card: ArogyaCardReading?, cardModel: String, cardChecked: Set<Int>, onCheckCard: (Int, Boolean) -> Unit,
    cardApplied: Boolean, onApplyCard: () -> Unit, vaccinesAdded: List<String>, weightAdded: String,
    onTakePhoto: (String) -> Unit, onChoosePhoto: (String) -> Unit,
    medScan: MedScan?, medEngine: String, medMs: Long, medOcrLen: Int, medMatched: String, medSaved: Boolean, onSaveMed: () -> Unit,
    samBitmap: Bitmap?, samMsg: String,
    saved: Boolean, savedReferral: String, shareMsg: String, onSharePdf: () -> Unit,
    quizItems: List<ArogyaQuizItem>, quizChoice: Map<Int, Int>, onAnswer: (Int, Int) -> Unit,
    quizModel: String, quizMs: Long, ticks: List<ArogyaAiTick>, dangersRan: Boolean,
    onDeepLink: ((String) -> Unit)?,
    familyText: String, familyModel: String, onReadFamily: (Boolean) -> Unit, familySrc: SopNavSource? = null, familyHi: String = "",
    personPreview: Beneficiary?, personMsg: String, personAgreed: Boolean, onAgreePerson: (Boolean) -> Unit,
    personSaved: Boolean, personDue: String, onSavePerson: () -> Unit,
    savedSummary: String, cardDoc: ArogyaDocRender.FilledDoc?, onViewCard: () -> Unit, cardShareBusy: Boolean,
    onShareCard: () -> Unit, onPrintCard: () -> Unit, onCloseCard: () -> Unit,
    cardChanged: Int = -1, remembered: Map<String, Pair<Long, Long>> = emptyMap(),
    updates: List<String> = emptyList(), stockDelta: List<String> = emptyList(), refillText: String = "",
    opens: List<Pair<String, String>> = emptyList(), onOpen: (String) -> Unit = {}, formNote: String = "", personEngine: String = "",
    sopQ: String = "", sopF: String = "", onConfirmSave: () -> Unit = {}, onEditPerson: (Beneficiary) -> Unit = {},
    personFields: Map<String, String> = emptyMap(), personOcr: String = "", onlineBusy: Boolean = false, onlineNote: String = "", onReadOnline: (String) -> Unit = {}) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // "Updated": real changes this save made, shown on the save screen.
        if (sceneId == "saved" && !saved) DemoCard(tr("Confirm before saving", "सेव से पहले पक्का करें")) {
            Text(tr("${filled.size} values are ready from the voice note. Nothing is saved until Sunita confirms them.",
                "वॉइस नोट से ${filled.size} मान तैयार हैं। सुनीता के पक्का करने तक कुछ सेव नहीं होता।"), style = MaterialTheme.typography.bodySmall)
            Button(onClick = onConfirmSave, enabled = filled.isNotEmpty()) { Text(tr("✓ Sunita confirms — save", "✓ सुनीता पक्का करती हैं — सेव करें"), maxLines = 1) }
        }
        if (sceneId == "saved" && saved && updates.isNotEmpty()) DemoCard(tr("Updated records", "अपडेट हुए रिकॉर्ड")) {
            updates.forEach { Text(it, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium) }
        }
        val parts = when (sceneId) { "plan" -> listOf("meet", "due"); "summary" -> listOf("monitor", "aitable", "beforeafter"); else -> listOf(sceneId) }
        // 24 Nov 2026 (project owner screenshot): before the action button is tapped, the screen showed "No danger signs"
        // (and "Listening…", "Drafting…") as if the step had run. Until the tap, only what the tap will do is shown.
        if (waitingTap) DemoCard(tr("What happens when you tap the button above", "ऊपर का बटन दबाने पर क्या होगा")) {
            Text(when (sceneId) {
                "voice" -> tr("Sunita's voice note plays and is turned into text on this phone. The visit form is then filled from it — nothing is saved yet.",
                    "सुनीता का वॉइस नोट चलेगा और इसी फ़ोन पर लिखित में बदलेगा। फिर उससे विज़िट फ़ॉर्म भरेगा — अभी कुछ सेव नहीं होगा।")
                "danger" -> tr("The note is checked against ${ArogyaDemoScript.dangerChecked(sp, false).size.coerceAtLeast(1)}+ fixed danger-sign rules from the government guides. No AI is used for this.",
                    "नोट को सरकारी गाइड के ${ArogyaDemoScript.dangerChecked(sp, false).size.coerceAtLeast(1)}+ तय खतरे के नियमों से जाँचा जाएगा। इसमें AI नहीं है।")
                "anm" -> tr("AI drafts a WhatsApp message to the ANM from today's findings. Sunita reads and edits it before sending.",
                    "आज की जानकारी से AI, ANM के लिए WhatsApp संदेश लिखेगा। सुनीता भेजने से पहले पढ़कर बदल सकती हैं।")
                "refill" -> tr("The drug-kit stock is checked and items below their minimum go into the ANM's refill request.",
                    "दवा किट का स्टॉक जाँचा जाएगा और न्यूनतम से कम दवाएँ ANM के रिफिल अनुरोध में जाएँगी।")
                else -> tr("Three practice questions are made from the guides on this phone, each with its source page.",
                    "इस फ़ोन की गाइड से 3 अभ्यास सवाल बनेंगे, हर सवाल के साथ उसका स्रोत पेज।")
            }, style = MaterialTheme.typography.bodyMedium)
        }
        for (sid in parts) if (waitingTap && sid == sceneId) Unit else when (sid) {
            "refill" -> {
                if (refillText.isBlank()) Text(tr("Checking the kit…", "किट जाँच रहे हैं…"))
                else DemoCard(tr("Refill request to the ANM (fixed template)", "ANM को रिफिल अनुरोध (तय प्रारूप)")) {
                    Text(refillText, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onDemoMsg(tr("Not sent in demo — real use opens WhatsApp to the ANM.", "डेमो में नहीं भेजा — असल में ANM को WhatsApp खुलेगा।")) }) {
                        Text(tr("💬 Send to ANM", "💬 ANM को भेजें"), maxLines = 1) }
                    if (demoMsg.isNotBlank()) Text(demoMsg, style = MaterialTheme.typography.bodySmall)
                }
            }
            "records" -> {
                DemoCard(tr("Everything this visit updated", "इस विज़िट से जो अपडेट हुआ")) {
                    if (updates.isEmpty()) Text(tr("Save the visit first (the save screen) — then every update shows here.", "पहले विज़िट सेव करें — फिर हर अपडेट यहाँ दिखेगा।"))
                    updates.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
                if (stockDelta.isNotEmpty()) DemoCard(tr("Drug-kit stock: before → after", "दवा किट स्टॉक: पहले → बाद")) {
                    stockDelta.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold) }
                }
                if (onDeepLink != null) OutlinedButton(onClick = { onDeepLink("registers") }) {
                    Text(tr("Open the registers in the app ↗", "ऐप में रजिस्टर खोलें ↗"), maxLines = 1) }
            }
            // 23 Nov 2026 (project owner: convince officials): the village at a glance, from the same registers, live.
            "monitor" -> DemoCard(tr("📊 Monitoring view · ready to share with the ANM and block team", "📊 निगरानी · ANM और ब्लॉक टीम से साझा करने को तैयार")) {
                val today = LocalDate.now()
                val due = remember(data, visits) { ArogyaSchedule.dueList(data.beneficiaries, visits, today, 7) }
                val low = remember(data) { ArogyaRegistryLogic.lowItems(data.stock, data.stockItems, today) }
                val referrals = visits.count { it.referral == ArogyaReferral.NEEDED }
                @Composable fun stat(n: String, label: String, alert: Boolean = false) = Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                        color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, modifier = Modifier.width(72.dp))
                    Text(label, style = MaterialTheme.typography.bodyMedium)
                }
                stat("${data.beneficiaries.size}", tr("people in Rampur's registers", "लोग रामपुर के रजिस्टर में"))
                stat("${data.beneficiaries.count { it.category == BenCategory.PREGNANT }}", tr("pregnant women followed", "गर्भवती महिलाओं की निगरानी"))
                stat("${due.count { it.done }}/${due.size}", tr("visits due this week, done", "इस हफ़्ते की विज़िट, पूरी"))
                stat("${due.count { it.overdue(today) }}", tr("visits overdue", "विज़िट देर से"), alert = due.any { it.overdue(today) })
                stat("$referrals", tr("referrals to follow up", "रेफ़रल जिनकी जाँच करनी है"), alert = referrals > 0)
                stat("${low.size}", tr("drug-kit items low or out", "दवा किट में कम/ख़त्म दवाएँ"), alert = low.isNotEmpty())
                if (low.isNotEmpty()) Text("   " + low.joinToString(", ") { it.name }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                Text(tr("Updated the moment Sunita saves a visit · sample village data", "सुनीता के विज़िट सेव करते ही अपडेट · नमूना गाँव का डेटा"),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (onDeepLink != null) OutlinedButton(onClick = { onDeepLink("registers") }) {
                    Text(tr("Open the registers ↗", "रजिस्टर खोलें ↗"), maxLines = 1) }
            }
            "meet" -> DemoCard(tr("The problem", "समस्या")) {
                Text("• " + tr("Visits to plan, paper forms, registers and MCP cards by hand", "विज़िट तय करना, कागज़ी फ़ॉर्म, रजिस्टर और MCP कार्ड हाथ से"))
                Text("• " + run {
                    val docs = guideDocs
                    if (docs.isNullOrEmpty()) tr("Official guides — hard to know which applies", "आधिकारिक गाइड — कौन सी लागू है, जानना मुश्किल")
                    else { val (nd, pages, _) = ArogyaGuideLibrary.totals(docs)
                        tr("$nd official guides (~$pages pages) — hard to know which applies", "$nd आधिकारिक गाइड (~$pages पेज) — कौन सी लागू है, जानना मुश्किल") }
                })
                Text("• " + tr("Patchy network in the village", "गाँव में कमज़ोर नेटवर्क"))
                Text(tr("Rampur · ${data.beneficiaries.size} people in the register", "रामपुर · रजिस्टर में ${data.beneficiaries.size} लोग"),
                    style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            }
            "due" -> DemoCard(tr("Due this week (official schedules — rules, not AI)", "इस हफ़्ते बाकी (सरकारी शेड्यूल — नियम, AI नहीं)")) {
                val due = remember(data, visits) { ArogyaSchedule.dueList(data.beneficiaries, visits, LocalDate.now(), 7).filter { !it.done } }
                Text(tr("${due.size} visits due", "${due.size} विज़िट बाकी"), fontWeight = FontWeight.Bold)
                if (due.none { it.name == b.name }) Text("• ${b.name} — " + sp.columns.getOrElse(column) { "" } + tr(" (today)", " (आज)"), fontWeight = FontWeight.Bold)
                due.sortedBy { if (it.name == b.name) 0 else 1 }.take(5).forEach { Text("• ${it.name} — ${it.label} (${it.due})") }
            }
            "addperson" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onTakePhoto("person") }) { Text(tr("📷 Take photo", "📷 फ़ोटो लें")) }
                    OutlinedButton(onClick = { onChoosePhoto("person") }) { Text(tr("Choose photo", "फ़ोटो चुनें")) }
                }
                if (personMsg.isNotBlank()) Text(personMsg, style = MaterialTheme.typography.bodySmall)
                personPreview?.let { p -> DemoCard(tr("✨ Check the details — correct anything, then confirm", "✨ जानकारी जाँचें — गलत हो तो सुधारें, फिर पक्का करें")) {
                    AiUsedTag("ML Kit text · $personEngine", hindi)
                    // Every field is editable: the photo reading is a proposal until Sunita confirms it.
                    @Composable fun field(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(value = value, onValueChange = onChange,
                        label = { Text(label) }, singleLine = true, enabled = !personSaved, modifier = Modifier.fillMaxWidth())
                    field(tr("Name", "नाम"), p.name) { onEditPerson(p.copy(name = it)) }
                    field(tr("Husband / father", "पति / पिता"), p.relativeName) { onEditPerson(p.copy(relativeName = it)) }
                    field(tr("Age (years)", "उम्र (साल)"), p.age) { v -> onEditPerson(p.copy(age = v.filter { it.isDigit() }.take(3))) }
                    field(tr("Mobile", "मोबाइल"), p.phone) { v -> onEditPerson(p.copy(phone = v.filter { it.isDigit() || it == '+' }.take(15))) }
                    field(tr("House", "मकान"), p.household) { onEditPerson(p.copy(household = it)) }
                    field(tr("Village", "गाँव"), p.village) { onEditPerson(p.copy(village = it)) }
                    field(tr("LMP (YYYY-MM-DD)", "LMP (साल-महीना-दिन)"), p.lmp) { onEditPerson(p.copy(lmp = it.trim())) }
                    Text(tr("Category: ", "श्रेणी: ") + p.category.icon + " " + (if (hindi) p.category.titleHi else p.category.title), style = MaterialTheme.typography.bodySmall)
                    ArogyaRegistryLogic.edd(p)?.let { Text(tr("EDD (rule: LMP + 280 days): ", "EDD (नियम: LMP + 280 दिन): ") + it, style = MaterialTheme.typography.bodySmall) }
                    if (p.aadhaar.isNotBlank()) Text(tr("Aadhaar: ", "आधार: ") + ArogyaPersonExtract.masked(p.aadhaar) + tr(" (saved encrypted, shown masked)", " (सुरक्षित सेव, छिपाकर दिखाया)"), style = MaterialTheme.typography.bodySmall)
                    if (p.rchId.isNotBlank()) Text("RCH ID: " + p.rchId, style = MaterialTheme.typography.bodySmall)
                    if (p.notes.isNotBlank()) Text(tr("Not understood as a field — kept as notes, please check: ", "किसी खाने से नहीं मिला — नोट में रखा, जाँचें: ") + p.notes,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    val missing = listOf(tr("Husband / father", "पति / पिता") to p.relativeName, tr("Age", "उम्र") to p.age, tr("Mobile", "मोबाइल") to p.phone,
                        tr("House", "मकान") to p.household, tr("Village", "गाँव") to p.village, "LMP" to p.lmp).filter { it.second.isBlank() }.map { it.first }
                    if (missing.isNotEmpty() && !personSaved) Text(tr("Not read from the photo: ", "फ़ोटो से नहीं पढ़ा: ") + missing.joinToString(", ") + tr(" — type them above if you have them.", " — हों तो ऊपर लिखें।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    // The evidence: the text the phone's reader saw, row by row (tap to show). The details above come from it.
                    if (personOcr.isNotBlank()) {
                        var showOcr by remember { mutableStateOf(false) }
                        TextButton(onClick = { showOcr = !showOcr }) { Text(if (showOcr) tr("Hide the text the phone read", "फ़ोन ने जो पढ़ा, छिपाएँ") else tr("📄 Show the text the phone read", "📄 फ़ोन ने जो पढ़ा, दिखाएँ")) }
                        if (showOcr) Text(personOcr.take(1200), style = MaterialTheme.typography.labelSmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                    }
                    // A value read but doubtful (OCR dropped a digit): shown, never silently fixed or dropped.
                    val phoneDigits = p.phone.count { it.isDigit() }
                    val phoneDoubt = p.phone.isNotBlank() && phoneDigits != 10 && !p.phone.startsWith("+")
                    if (phoneDoubt && !personSaved) Text(tr("⚠ Mobile has $phoneDigits digits (should be 10) — check it against the slip.", "⚠ मोबाइल में $phoneDigits अंक हैं (10 होने चाहिए) — पर्ची से मिलाएँ।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    val ageDoubt = p.age.toIntOrNull()?.let { p.category == BenCategory.PREGNANT && it !in 14..50 } == true
                    if (ageDoubt && !personSaved) Text(tr("⚠ Age ${p.age} looks unusual for a pregnancy — check it.", "⚠ उम्र ${p.age} गर्भावस्था के लिए असामान्य — जाँचें।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    // Offline reading incomplete → say what was captured and offer the online reading (Qwen).
                    if (!personSaved && !personEngine.contains("online")) {
                        val unclear = buildList { if (phoneDoubt) add("phone"); if (ageDoubt) add("age") }
                        val got = ArogyaTableOcr.CORE.filter { !personFields[it].isNullOrBlank() && it !in unclear }
                        ReadOnlineOffer(got.map { personFieldLabel(it, hindi) },
                            (ArogyaTableOcr.CORE - got.toSet()).map { personFieldLabel(it, hindi) + if (it in unclear) tr(" (unclear)", " (साफ़ नहीं)") else "" },
                            hindi, onlineBusy, onlineNote, onPhone = true) { onReadOnline("person") }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(personAgreed, onAgreePerson, enabled = !personSaved)
                        Text(tr("The family agreed to be registered", "परिवार पंजीकरण के लिए तैयार है"), style = MaterialTheme.typography.bodySmall)
                    }
                    if (!personSaved) {
                        Button(onClick = onSavePerson, enabled = personAgreed && p.name.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                            Text(tr("✓ Details are correct — add to register", "✓ जानकारी सही है — रजिस्टर में जोड़ें"), maxLines = 1) }
                        if (!personAgreed) Text(tr("Tick \"The family agreed\" to enable the button.", "बटन चालू करने के लिए \"परिवार तैयार है\" पर निशान लगाएँ।"),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else Text("✓ " + tr("Added to the register — in the due list: ", "रजिस्टर में जुड़ गया — बाकी सूची में: ") + personDue,
                        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                } }
            }
            "form" -> {
                if (sp.id == "annex9") Text("Annexure 9 · ${sp.columns[column]}",
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                DemoCard("${sp.title.substringBefore(" (")} · ${sp.columns[column]}") {
                    Text(sp.source, style = MaterialTheme.typography.labelSmall)
                    ArogyaOfficialForms.fieldsFor(sp, column).take(12).forEach { Text("☐ " + it.label + if (it.hint.isNotBlank()) "  — ${it.hint}" else "", style = MaterialTheme.typography.bodySmall) }
                    Text(tr("…and ${ArogyaOfficialForms.fieldsFor(sp, column).size - 12} more rows", "…और ${ArogyaOfficialForms.fieldsFor(sp, column).size - 12} पंक्तियाँ"), style = MaterialTheme.typography.labelSmall)
                }
                // Only when the real visit screen would open this same form for a saved person.
                if (onDeepLink != null && data.beneficiaries.any { it.id == b.id } && ArogyaOfficialForms.formFor(b, data.forms).first.id == sp.id)
                    OutlinedButton(onClick = { onDeepLink("guided:${b.id}") }) { Text(tr("Open this visit ↗", "यह विज़िट खोलें ↗")) }
            }
            "voice" -> {
                DemoCard((if (transcriptLive) "🎤 " else "⌨ ") + tr("Voice note", "वॉइस नोट") + (if (transcriptEngine.isNotBlank()) " · $transcriptEngine" else "")) {
                    if (notePlaying) {
                        // The sample voice note is being played aloud; speech-to-text writes it below as it is heard.
                        Text(tr("🔊 Playing Sunita's voice note (sample computer voice)…", "🔊 सुनीता का वॉइस नोट चल रहा है (नमूना कंप्यूटर आवाज़)…"),
                            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    if (transcriptEngine.isNotBlank()) AiUsedTag(transcriptEngine, hindi)
                    Text("“${transcript.ifBlank { tr("Listening…", "सुन रहे हैं…") }}”", style = MaterialTheme.typography.bodySmall)
                    if (noteFlow.isNotBlank()) Text(noteFlow, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary) }
                if (formNote.isNotBlank()) Text(formNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                if (transcript.isNotBlank() && formModel.isNotBlank() && filled.isEmpty()) DemoCard(tr("⚠ Nothing could be read from this note", "⚠ इस नोट से कुछ नहीं पढ़ा जा सका"), danger = true) {
                    Text(tr("Replay this screen, or fill the form by hand in the visit.", "यह स्क्रीन दोबारा चलाएँ, या विज़िट में फ़ॉर्म हाथ से भरें।"), style = MaterialTheme.typography.bodySmall) }
                // 23 Nov 2026 (demo recording): a plain title unless the presenter shows technical details.
                if (filled.isNotEmpty()) DemoCard(if (!ArogyaDemoTech.show) tr("✓ ${filled.size} rows filled from her note", "✓ नोट से ${filled.size} पंक्तियाँ भरीं")
                    else tr("${filled.size} rows filled (✨ ${filled.count { it.value.source == "ai" }} by AI · ⚙ ${filled.count { it.value.source != "ai" }} by rules) · $formModel · ${secs(formMs)}",
                    "${filled.size} पंक्तियाँ भरीं (✨ AI ${filled.count { it.value.source == "ai" }} · ⚙ नियम ${filled.count { it.value.source != "ai" }}) · $formModel · ${secs(formMs)}")) {
                    AiUsedTag(formModel, hindi, formMs)
                    ConfirmChip(hindi)
                    filled.forEach { (id, v) -> val f = sp.fields.firstOrNull { it.id == id } ?: return@forEach
                        val unit = if (f.type == QType.NUMBER && f.unit.isNotBlank()) " " + f.unit else ""
                        val mark = when (v.source) { "ai" -> "✨ "; "asha" -> "✏ "; else -> "⚙ " }
                        // 23 Nov 2026 (project owner): a wrongly heard value is corrected here; nothing is saved until she confirms.
                        if (!formConfirmed) {
                            OutlinedTextField(value = v.value, onValueChange = { onEditFilled(id, it.take(80)) }, singleLine = true,
                                label = { Text(mark + (if (hindi) f.hi else f.label) + unit) }, modifier = Modifier.fillMaxWidth(),
                                textStyle = MaterialTheme.typography.bodyMedium)
                            if (f.choices.isNotEmpty()) Text("   " + tr("Options: ", "विकल्प: ") + f.choices.joinToString(" / "),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else Text(mark + "${if (hindi) f.hi else f.label}: ${v.value}$unit", fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                        if (v.source == "asha") Text("   " + tr("corrected by Sunita", "सुनीता ने सुधारा"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        else Text("   ← “${v.evidence}”", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary) }
                }
                val unusedNote = remember(filled, transcript) { if (transcript.isBlank() || filled.isEmpty()) emptyList() else ArogyaOfficialForms.unusedSentences(transcript, filled) }
                if (unusedNote.isNotEmpty()) Text(tr("Not part of this form — kept in the visit note: ", "इस फ़ॉर्म का हिस्सा नहीं — विज़िट नोट में रखा: ") +
                    unusedNote.joinToString(" · ") { "“$it”" }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val unfilled = remember(filled, transcript) { if (transcript.isBlank()) emptyList() else ArogyaOfficialForms.mentionedFields(sp, column, transcript).filter { it.id !in filled } }
                if (filled.isNotEmpty() && unfilled.isNotEmpty()) Text(tr("Mentioned in the note but not filled — please check: ", "नोट में बोला पर भरा नहीं — जाँचें: ") +
                    unfilled.joinToString(", ") { if (hindi) it.hi else it.label }, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                if (filled.isNotEmpty() && !formConfirmed) Button(onClick = onConfirmForm) { Text(tr("✓ Sunita confirms these values", "✓ सुनीता इन मानों को पक्का करती हैं")) }
                if (formConfirmed) Text("✓ " + tr("Confirmed by Sunita — nothing saved before this.", "सुनीता ने पक्का किया — इससे पहले कुछ सेव नहीं।"),
                    fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            "danger" -> {
                DemoCard(if (dangers.isEmpty()) tr("✓ No danger signs", "✓ कोई खतरा नहीं") else tr("⚠ REFER NOW", "⚠ तुरंत रेफ़र करें"), danger = dangers.isNotEmpty()) {
                    Text(ArogyaDemoScript.dangerResult(dangers, hindi), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    dangers.forEach { Text(it) }
                    if (dangers.isEmpty()) {
                        Text(tr("Checked — none of these were found in the note:", "जाँचा — इनमें से कोई भी नोट में नहीं मिला:"), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        ArogyaDemoScript.dangerChecked(sp, hindi).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                    }
                    Text(tr("⚙ Fixed danger rules from the government guides — not AI.", "⚙ सरकारी गाइड के तय नियम — AI नहीं।"), style = MaterialTheme.typography.labelSmall)
                }
                if (dangers.isNotEmpty()) DemoCard(tr("Tell ANM + PHC", "ANM-PHC सूचना")) {
                    val bp = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = { onDemoMsg(tr("Not sent in demo — real use calls 108.", "डेमो में नहीं भेजा — असल में 108 पर कॉल।")) },
                            modifier = Modifier.weight(1f), contentPadding = bp) { Text("📞 108", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }
                        OutlinedButton(onClick = { onDemoMsg(tr("Not sent in demo — real use calls the ANM.", "डेमो में नहीं भेजा — असल में ANM को कॉल।")) },
                            modifier = Modifier.weight(1f), contentPadding = bp) { Text("📞 ANM", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }
                        OutlinedButton(onClick = { onDemoMsg(tr("Not sent in demo — real use opens WhatsApp.", "डेमो में नहीं भेजा — असल में WhatsApp खुलेगा।")) },
                            modifier = Modifier.weight(1.2f), contentPadding = bp) { Text("💬 WhatsApp", maxLines = 1, softWrap = false, style = MaterialTheme.typography.labelLarge) }
                    }
                    if (demoMsg.isNotBlank()) Text(demoMsg, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                    Text(tr("The PHC referral is recorded when the visit is saved.", "PHC रेफ़रल विज़िट सेव होने पर दर्ज होता है।"), style = MaterialTheme.typography.labelSmall)
                }
            }
            "anm" -> {
                if (anm.isBlank()) Text(tr("Drafting the message…", "संदेश लिख रहे हैं…"))
                else DemoCard(tr("✨ WhatsApp to the ANM (AI draft, she edits before sending)", "✨ ANM को WhatsApp (AI ड्राफ़्ट, भेजने से पहले बदल सकती हैं)") + if (anmModel.isNotBlank()) " · $anmModel" else "") {
                    AiUsedTag(anmModel, hindi)
                    Text(anm, style = MaterialTheme.typography.bodySmall)
                    Button(onClick = { onDemoMsg(tr("Not sent in demo — real use opens WhatsApp to the ANM with this text.", "डेमो में नहीं भेजा — असल में यह संदेश ANM को WhatsApp पर खुलेगा।")) }) {
                        Text(tr("💬 Send on WhatsApp", "💬 WhatsApp पर भेजें"), maxLines = 1) }
                    if (demoMsg.isNotBlank()) Text(demoMsg, style = MaterialTheme.typography.bodySmall)
                }
            }
            "explain" -> {
                if (familyText.isBlank()) Text(tr("Opening guide passage…", "गाइड का पाठ खोल रहे हैं…"))
                else DemoCard(tr("📖 The guide's own words", "📖 गाइड के अपने शब्द") +
                    (familySrc?.let { s -> " · " + s.title.take(60) + (s.page?.let { p -> tr(", page $p", ", पेज $p") } ?: "") } ?: "")) {
                    if (familyHi.isNotBlank()) {
                        Text(familyHi, style = MaterialTheme.typography.bodyLarge)
                        Text(tr("Hindi version for the family — the English original is below.", "परिवार के लिए हिंदी रूप — मूल अंग्रेज़ी नीचे है।"),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        HorizontalDivider()
                    }
                    Text(familyText, style = if (familyHi.isNotBlank()) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
                    Text(tr("Original text from the installed guide — not written by AI.", "इंस्टॉल की गई गाइड का मूल पाठ — AI का लिखा नहीं।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (familyText.isNotBlank() && familySrc != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onReadFamily(true) }, modifier = Modifier.weight(1f)) { Text(tr("🔊 Read in Hindi", "🔊 हिंदी में सुनाएँ"), maxLines = 1) }
                        OutlinedButton(onClick = { onReadFamily(false) }, modifier = Modifier.weight(1f)) { Text(tr("🔊 In English", "🔊 अंग्रेज़ी में"), maxLines = 1) }
                    }
                    OutlinedButton(onClick = { onOpenSopSource(familySrc) }, modifier = Modifier.fillMaxWidth()) {
                        Text(tr("📄 Open the original page", "📄 मूल पन्ना खोलें"), maxLines = 1) }
                }
            }
            "guides" -> {
                val docs = guideDocs
                if (docs == null) Text(tr("Reading…", "पढ़ रहे हैं…"))
                else if (docs.isEmpty()) Text(tr("Guide database not installed — install it from Home first.", "गाइड डेटाबेस नहीं है — होम से इंस्टॉल करें।"))
                else {
                    val (nd, pages, passages) = ArogyaGuideLibrary.totals(docs)
                    DemoCard(tr("The pipeline", "पाइपलाइन")) {
                        Text(tr("Government portals → $nd documents → $passages passages → stored on this phone",
                            "सरकारी पोर्टल → $nd दस्तावेज़ → $passages हिस्से → इसी फ़ोन में"), fontWeight = FontWeight.Bold)
                        Text(tr("$pages pages · works offline", "$pages पेज · ऑफ़लाइन चलता है"), style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = onOpenLibrary, modifier = Modifier.fillMaxWidth()) { Text(tr("📚 Guides used ($nd)", "📚 इस्तेमाल गाइड ($nd)")) }
                    DemoCard(tr("On this phone", "इस फ़ोन पर")) {
                        ArogyaGuideLibrary.grouped(docs).forEach { (g, ds) ->
                            Text("$g (${ds.size})", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                            ds.forEach { Text("• ${it.title.ifBlank { it.sourceName }}", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
            "sops" -> {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                  // 23 Nov 2026 (project owner): the question is already typed; the presenter presses Ask.
                  if (!sopAsked) {
                    // The same inline mic as Ask SOP: 🎤 writes into the box and never sends by itself (24 Nov 2026, gap U9).
                    MicField(sopAskText, onSopAskText, tr("Sunita's question", "सुनीता का सवाल"), singleLine = false)
                    Button(onClick = onSopAsk, enabled = sopAskText.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                        Text(tr("🔎 Ask the guidelines", "🔎 गाइड से पूछें"), style = MaterialTheme.typography.titleMedium) }
                    Text(tr("📚 ${SopRagAnswer.KB_DOCUMENTS} official SOPs and guidelines on this phone · works offline", "📚 इस फ़ोन पर ${SopRagAnswer.KB_DOCUMENTS} सरकारी SOP और दिशानिर्देश · बिना इंटरनेट"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  } else {
                    SopUserBubble(sopQ.ifBlank { ArogyaDemoScript.question(2, hindi) })
                    val result = sopNavDemo
                    if (result == null) Text(tr("Searching the installed guidelines…", "इंस्टॉल की गई गाइड में खोज रहे हैं…"))
                    else SopResultColumn(result, hindi, onOpen = { src, quote -> onOpenSopSource(src.copy(highlight = quote)) },
                        onQuick = onSopDemoClarificationChange,
                        onReply = { reply -> onSopDemoClarificationChange(reply); onSopDemoClarificationSubmit() },
                        extras = sopExtras, autoSection = if (sopExtras != null) SopRagAnswer.SECTION_DANGER else null)
                    if (result != null && result.status in setOf("clarify", "partial_clarify") && result.followUp.isNotBlank()) {
                        OutlinedTextField(value = sopDemoClarification, onValueChange = onSopDemoClarificationChange,
                            label = { Text(tr("Worker's answer", "ASHA का जवाब")) }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = onSopDemoClarificationSubmit, enabled = sopDemoClarification.isNotBlank()) { Text(tr("Send answer", "जवाब भेजें")) }
                    }
                    // The workflow's follow-up, asked only when the presenter taps it.
                    if (result != null && result.answer.isNotBlank() && !sopFollowAsked && sopF.isNotBlank())
                        OutlinedButton(onClick = onSopFollow, modifier = Modifier.fillMaxWidth()) { Text("💬 " + tr("Ask the follow-up: ", "आगे पूछें: ") + sopF) }
                  }
                }
            }
            "card" -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onTakePhoto("card") }) { Text(tr("📷 Take photo", "📷 फ़ोटो लें")) }
                    OutlinedButton(onClick = { onChoosePhoto("card") }) { Text(tr("Choose MCP card photo", "MCP कार्ड फ़ोटो चुनें")) }
                }
                OutlinedButton(onClick = onViewCard) { Text(tr("View official card (with growth chart)", "आधिकारिक कार्ड देखें (विकास चार्ट सहित)")) }
                cardDoc?.let { d -> ArogyaDocPdf.Viewer(d, tr("MCP card — ", "MCP कार्ड — ") + b.name,
                    cardShareBusy, hindi, onCloseCard, onShareCard, onPrintCard) }
                card?.let { r -> DemoCard(tr("✨ Read from the card (${r.fields.size} values, each found in the card's text)", "✨ कार्ड से पढ़ा (${r.fields.size})") + if (cardModel.isNotBlank()) " · $cardModel" else "") {
                    AiUsedTag("ML Kit text · $cardModel", hindi)
                    ConfirmChip(hindi)
                    // 23 Nov 2026 (project owner): a misread value is corrected before it is applied; unticked values are not applied.
                    if (!cardApplied && r.fields.isNotEmpty()) Text(tr("Tick what is right; tap a value to correct it (dates as YYYY-MM-DD).",
                        "जो सही है उस पर निशान लगाएँ; गलत मान को छूकर सुधारें (तारीख़ साल-महीना-दिन)।"), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    r.fields.forEachIndexed { i, f -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(cardChecked.contains(i), { onCheckCard(i, it) }, enabled = !cardApplied)
                        if (!cardApplied) OutlinedTextField(value = f.value, onValueChange = { onEditCardField(i, it.take(60)) }, singleLine = true,
                            label = { Text(f.label) }, modifier = Modifier.weight(1f), textStyle = MaterialTheme.typography.bodySmall)
                        else Text("${f.label}: ${f.value}", style = MaterialTheme.typography.bodySmall) } }
                    if (!cardApplied) Button(onClick = onApplyCard, enabled = cardChecked.isNotEmpty()) {
                        Text(tr("Apply ${cardChecked.size} values to the card", "${cardChecked.size} मान कार्ड में लगाएँ")) }
                    else {
                        Text("✓ " + tr("Applied to the MCP card", "MCP कार्ड में लगाया"), fontWeight = FontWeight.Bold)
                        Text(if (vaccinesAdded.isEmpty()) tr("Vaccines already on the card — due list unchanged", "टीके कार्ड पर पहले से — बाकी सूची वैसी ही")
                            else tr("Added to MCP card (they leave the due list): ", "MCP कार्ड में जोड़े (बाकी सूची से हटे): ") + vaccinesAdded.joinToString())
                        if (weightAdded.isNotBlank()) Text(tr("Weight added: ", "वज़न जोड़ा: ") + weightAdded)
                        // 24 Nov 2026 (project owner): the updated card is shown at once, as the official MCP card page.
                        OfficialFormSwitch(ArogyaOfficialForms.MCP_IMM, data.beneficiaries.firstOrNull { it.id == b.id } ?: b, data, null, null, hindi, startOfficial = true)
                    }
                    if (r.fields.isEmpty()) Text(tr("⚠ No vaccines, dates or weights were found. Check that this is the MCP card's immunization page.",
                        "⚠ कोई टीका, तारीख या वज़न नहीं मिला। जाँचें कि यह MCP कार्ड का टीकाकरण पेज है।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    if (!cardApplied && !cardModel.contains("online")) {
                        // 24 Nov 2026: blank boxes on the card are not "missing". Gemma is offered when no dated vaccine was read,
                        // or when the card has written dates that no value uses (a vaccine whose label the phone could not read).
                        val noVaccine = r.fields.none { it.key == "vaccine" }
                        val gaps = ArogyaAiExtras.sessionGaps(r.fields)
                        ReadOnlineOffer(r.fields.map { if (it.key == "vaccine") it.value.substringBefore(" —") else it.label }.distinct(),
                            if (noVaccine) listOf(tr("vaccine dates", "टीकों की तारीखें")) else gaps.map { it + tr(" (given at the same visit — date not read)", " (उसी दिन दिया — तारीख़ नहीं पढ़ी)") },
                            hindi, onlineBusy, onlineNote, onPhone = true) { onReadOnline("card") }
                    }
                } }
            }
            "mcpcard" -> {
                // The card shows only what was saved: a visit not yet confirmed leaves ANC visit 1 empty. Say why.
                if (!saved) DemoCard(tr("⚠ Today's visit is not saved yet", "⚠ आज की विज़िट अभी सेव नहीं हुई"), danger = true) {
                    Text(tr("The card shows only saved values, so today's ANC visit is still empty. Go back to the Save screen, check the values and tap ✓ Confirm, then come back.",
                        "कार्ड पर सिर्फ़ सेव हुए मान दिखते हैं, इसलिए आज की ANC विज़िट खाली है। सेव वाली स्क्रीन पर जाएँ, मान जाँचें और ✓ पक्का करें दबाएँ, फिर लौटें।"),
                        style = MaterialTheme.typography.bodySmall)
                    if (filled.isEmpty()) Text(tr("Also: no form values were filled from the voice note — check the voice screen first.", "साथ ही: वॉइस नोट से कोई मान नहीं भरा — पहले वॉइस स्क्रीन जाँचें।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (cardChanged >= 0) Text(
                    if (cardChanged == 0) tr("No field changed yet — run the voice note and save scenes first.", "अभी कोई खाना नहीं बदला — पहले वॉइस नोट और सेव वाले सीन चलाएँ।")
                    else tr("$cardChanged fields changed today — highlighted in yellow.", "आज $cardChanged खाने बदले — पीले रंग में।"),
                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                Text(tr("NA = not applicable at this stage · Not recorded = still to be filled", "लागू नहीं = इस चरण पर नहीं · दर्ज नहीं = अभी भरना बाकी"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = onViewCard) { Text(tr("Open ${b.name}'s MCP card", "${b.name} का MCP कार्ड खोलें"), maxLines = 1) }
                cardDoc?.let { d -> ArogyaDocPdf.Viewer(d, tr("MCP card — ", "MCP कार्ड — ") + b.name,
                    cardShareBusy, hindi, onCloseCard, onShareCard, onPrintCard) }
            }
            "medscan" -> {
                DemoCard("🔍 " + tr("Medicine scan · works offline", "दवा स्कैन · ऑफ़लाइन चलता है")) {
                    Text(tr("On-phone text reading + rules; the AI model only fills what the rules miss.",
                        "फ़ोन पर अक्षर पढ़ना + नियम; जो नियम छोड़ें वही AI मॉडल भरता है।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onTakePhoto("med") }) { Text(tr("📷 Take photo", "📷 फ़ोटो लें")) }
                        OutlinedButton(onClick = { onChoosePhoto("med") }) { Text(tr("Choose photo", "फ़ोटो चुनें")) }
                    }
                    medScan?.let { s ->
                        AiResultChip("ML Kit text + $medEngine", !medEngine.contains("offline", ignoreCase = true), medMs, hindi)
                        ConfirmChip(hindi)
                        Text(tr("Name: ", "नाम: ") + s.name.ifBlank { "—" }, style = MaterialTheme.typography.bodySmall)
                        Text(tr("Batch: ", "बैच: ") + s.batch.ifBlank { "—" } + " · " + tr("Expiry: ", "एक्सपायरी: ") + s.expiry.ifBlank { "—" } +
                            " · " + tr("Qty: ", "मात्रा: ") + (if (s.qty > 0) s.qty.toString() else "—"), style = MaterialTheme.typography.bodySmall)
                        if (s.name.isBlank() && s.batch.isBlank() && s.expiry.isBlank() && s.qty <= 0) Text(tr("⚠ This does not look like a medicine label: no name, batch, expiry or quantity was found. Check the photo.",
                            "⚠ यह दवा का लेबल नहीं लगता: नाम, बैच, एक्सपायरी या मात्रा नहीं मिली। फ़ोटो जाँचें।"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        Text(if (medMatched.isNotBlank()) tr("Matches kit item: $medMatched", "किट की दवा मिली: $medMatched")
                            else tr("Not in the kit list — will be added as a new item.", "किट सूची में नहीं — नई दवा जुड़ेगी।"),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        if (!medSaved) Button(onClick = onSaveMed) {
                            Text(if (medMatched.isNotBlank()) tr("Save as Stock received", "स्टॉक मिला — सहेजें") else tr("Add as new item", "नई दवा जोड़ें")) }
                        else Text("✓ " + tr("In the stock register", "स्टॉक रजिस्टर में"), fontWeight = FontWeight.Bold)
                        if (!medSaved && !medEngine.contains("online")) {
                            val parts = listOf(tr("Name", "नाम") to s.name, tr("Batch", "बैच") to s.batch, tr("Expiry", "एक्सपायरी") to s.expiry, tr("Quantity", "मात्रा") to (if (s.qty > 0) "x" else ""))
                            ReadOnlineOffer(parts.filter { it.second.isNotBlank() }.map { it.first }, parts.filter { it.second.isBlank() }.map { it.first },
                                hindi, onlineBusy, onlineNote) { onReadOnline("med") }
                        }
                    }
                }
                DemoCard(tr("Drug-kit count · counted by hand", "दवा किट गिनती · हाथ से गिनती")) {
                    Text(tr("Gemini Nano on the phone gives only an estimate; Sunita's taps are the count that goes in the register.",
                        "फ़ोन पर Gemini Nano सिर्फ़ अनुमान देता है; रजिस्टर में सुनीता की दबाकर की गई गिनती ही जाती है।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onTakePhoto("sam") }) { Text(tr("📷 Take photo", "📷 फ़ोटो लें")) }
                        OutlinedButton(onClick = { onChoosePhoto("sam") }) { Text(tr("Choose photo", "फ़ोटो चुनें")) }
                    }
                    samBitmap?.let { Image(it.asImageBitmap(), contentDescription = tr("Drug-kit photo", "दवा किट फ़ोटो"), modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) }
                    if (samMsg.isNotBlank()) Text(samMsg, style = MaterialTheme.typography.bodySmall)
                }
            }
            "saved" -> {
                if (savedSummary.isNotBlank()) DemoCard(tr("What changed", "क्या बदला")) {
                    Text(savedSummary, style = MaterialTheme.typography.bodySmall) }
                val nextDue = remember(saved) { ArogyaOfficialForms.nextDue(sp, b, column, LocalDate.now()) }
                OfficialFormSwitch(sp, b, data, null, column, hindi)
                DemoCard(tr("Saved", "सहेजा")) {
                    Text("📄 ${sp.title.substringBefore(" (")} — ${sp.columns[column]}")
                    Text("🗂 " + tr("MCP card: weight + vaccines", "MCP कार्ड: वज़न + टीके"))
                    Text("📒 " + tr("Activity diary + visit list", "डायरी + विज़िट सूची"))
                    Text("📅 " + tr("Next visit: ", "अगली विज़िट: ") + (nextDue?.toString() ?: "—"), fontWeight = FontWeight.Bold)
                    if (savedReferral.isNotBlank()) Text("🏥 $savedReferral", fontWeight = FontWeight.Bold)
                }
                Button(onClick = onSharePdf, enabled = saved) { Text(tr("Share visit PDF", "विज़िट PDF भेजें")) }
                if (shareMsg.isNotBlank()) Text(shareMsg, style = MaterialTheme.typography.bodySmall)
                if (onDeepLink != null) OutlinedButton(onClick = { onDeepLink("registers") }) { Text(tr("All registers in the app ↗", "ऐप के सभी रजिस्टर ↗"), maxLines = 1) }
            }
            "practice" -> {
                if (quizModel.isNotBlank()) AiResultChip(quizModel, ArogyaAiUsed.online(quizModel), quizMs, hindi)
                if (quizItems.isEmpty()) Text(tr("Making questions…", "सवाल बन रहे हैं…"))
                quizItems.forEachIndexed { qi, item ->
                    DemoCard("${qi + 1}. ${item.question}") {
                        val chosen = quizChoice[qi]
                        item.options.forEachIndexed { oi, opt ->
                            val mark = when { chosen == null -> ""; oi == item.correct -> "✓ "; oi == chosen -> "✗ "; else -> "" }
                            OutlinedButton(onClick = { if (chosen == null) onAnswer(qi, oi) }, modifier = Modifier.fillMaxWidth(),
                                colors = if (chosen != null && oi == item.correct) ButtonDefaults.outlinedButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer) else ButtonDefaults.outlinedButtonColors()) {
                                Text(mark + "ABC"[oi] + ") " + opt, modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        TextButton(onClick = { onOpenSource(item.source) }) {
                            Text(tr("From: ", "स्रोत: ") + item.source.title.take(50) + " · " + item.source.locator, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
            "aitable" -> {
                // Item 11: every AI feature with its offline (phone) and online (cloud) tool;
                // ✓ = it ran in this demo (with where and how long). Tools are named as wired in code.
                val rows = remember(ticks.size, dangersRan) { ArogyaDemoTicks.toolRows(ticks, dangersRan) }
                val ranCount = rows.count { it.ran && !it.tool.rule }
                // Meta-tool counts retired with the Meta tools.
                Text(tr("AI features in this demo: $ranCount ran",
                    "इस डेमो में AI सुविधाएँ: $ranCount चलीं"),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                val head = MaterialTheme.typography.labelSmall
                val cellStyle = MaterialTheme.typography.labelSmall
                val meta = MaterialTheme.colorScheme.primary
                @Composable fun toolText(text: String, isMeta: Boolean, m: Modifier) =
                    Text(text, style = cellStyle, modifier = m, color = if (isMeta) meta else MaterialTheme.colorScheme.onSurface,
                        fontWeight = if (isMeta) FontWeight.SemiBold else null)
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(tr("Feature", "सुविधा"), style = head, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.1f))
                            Text(tr("📱 Offline tool", "📱 ऑफ़लाइन टूल"), style = head, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.2f))
                            Text(tr("☁ Online tool", "☁ ऑनलाइन टूल"), style = head, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.1f))
                            Text(tr("Today", "आज"), style = head, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.6f))
                        }
                        HorizontalDivider()
                        rows.forEach { r ->
                            val t = r.tool
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Top) {
                                Text(if (hindi) t.featureHi else t.feature, style = cellStyle, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1.1f))
                                toolText(if (hindi) t.offlineHi else t.offline, t.metaOffline, Modifier.weight(1.2f))
                                toolText(if (hindi) t.onlineHi else t.online, t.metaOnline, Modifier.weight(1.1f))
                                Text(when {
                                    !r.ran -> "—"
                                    t.rule -> "✓ ⚙"
                                    else -> "✓ " + (if (r.ranCloud == true) "☁" else "📱") + (if (r.ranMs > 0) " " + secs(r.ranMs) else "")
                                }, style = cellStyle, modifier = Modifier.weight(0.6f),
                                    color = if (r.ran) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                Text(tr("⚙ = fixed government rule, not AI · names never leave the phone for card and register reading.",
                    "⚙ = तय सरकारी नियम, AI नहीं · कार्ड और रजिस्टर पढ़ते समय नाम फ़ोन से बाहर नहीं जाते।"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                // Item 11, last slide: what AI did on this visit, the by-hand estimate, today's measured
                // time and the usual online / offline time (last measured on this phone, either mode).
                val rows = remember(ticks.size, remembered) { ArogyaDemoTicks.impact(ticks, remembered) }
                if (rows.isEmpty()) Text(tr("Run the earlier screens first — only measured steps appear here.",
                    "पहले पिछली स्क्रीन चलाएँ — यहाँ सिर्फ़ नापे गए चरण आते हैं।"))
                else {
                    val hand = ArogyaDemoTicks.handTotal(rows)
                    val aiToday = rows.sumOf { it.todayMs }
                    Text(tr("On every visit AI saved Sunita about $hand minutes of paperwork.", "हर विज़िट में AI ने सुनीता का लगभग $hand मिनट का काग़ज़ी काम बचाया।"),
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                    val st = MaterialTheme.typography.labelSmall
                    fun t(ms: Long) = if (ms > 0) secs(ms) else "—"
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tr("AI did", "AI ने किया"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.5f))
                                Text(tr("By hand*", "हाथ से*"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                                Text(tr("Today", "आज"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                                Text("☁ " + tr("Online", "ऑनलाइन"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                                Text("📱 " + tr("Offline", "ऑफ़लाइन"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                            }
                            HorizontalDivider()
                            rows.forEach { r ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(if (hindi) r.task.taskHi else r.task.task, style = st, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1.5f))
                                    Text("~${r.task.handMin} " + tr("min", "मिनट"), style = st, modifier = Modifier.weight(0.7f))
                                    Text(t(r.todayMs), style = st, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(0.7f))
                                    Text(t(r.onlineMs), style = st, modifier = Modifier.weight(0.7f))
                                    Text(t(r.offlineMs), style = st, modifier = Modifier.weight(0.7f))
                                }
                            }
                            HorizontalDivider()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(tr("Total", "कुल"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1.5f))
                                Text("~$hand " + tr("min", "मिनट"), style = st, fontWeight = FontWeight.Bold, modifier = Modifier.weight(0.7f))
                                Text(t(aiToday), style = st, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(0.7f))
                                Spacer(Modifier.weight(1.4f))
                            }
                        }
                    }
                    Text(tr("* By-hand times are rough estimates, not measured. AI times are measured on this phone; online/offline show the last run in each mode (flip Phone | Cloud on a screen to fill both).",
                        "* हाथ वाले समय मोटे अनुमान हैं, नापे नहीं गए। AI के समय इसी फ़ोन पर नापे गए; ऑनलाइन/ऑफ़लाइन हर मोड का पिछला रन दिखाते हैं (दोनों भरने के लिए स्क्रीन पर फ़ोन | क्लाउड बदलें)।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        // Below every screen: what Sunita's action changed, each with a button to the card / register / summary it updated.
        if (opens.isNotEmpty()) DemoCard(if (sceneId == "summary") tr("Everything this visit updated — open to check", "इस विज़िट से जो अपडेट हुआ — खोलकर जाँचें")
            else tr("✓ Updated — open to check", "✓ अपडेट हुआ — खोलकर जाँचें")) {
            opens.forEach { (label, key) -> OutlinedButton(onClick = { onOpen(key) }, modifier = Modifier.fillMaxWidth()) {
                Text("📄 $label", maxLines = 2, style = MaterialTheme.typography.bodySmall) } }
        }
    }
}

@Composable
private fun DemoSopAnswer(r: ArogyaAiResult, hindi: Boolean, tr: (String, String) -> String, onOpenSource: (ArogyaSource) -> Unit, secs: (Long) -> String) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current
    var passagesOpen by remember(r) { mutableStateOf(false) }
    // Demo UI pass: chat answer layout (guide avatar, answer with tappable citations, one-tap PDF).
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SopAssistantHeader(hindi)
        AiResultChip(r.provider, r.online, r.elapsedMs, hindi)
        SopAnswerText(r.text, r.segments, emptySet()) { id -> r.sources.firstOrNull { it.id == id }?.let(onOpenSource) }
        r.sources.firstOrNull()?.let { s0 ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { passagesOpen = !passagesOpen }, modifier = Modifier.weight(1f)) {
                    Text(tr("📚 From the guide: ", "📚 गाइड से: ") + "${s0.title}, ${s0.locator}" +
                        (if (r.sources.size > 1) tr(" +${r.sources.size - 1} more", " +${r.sources.size - 1} और") else "") +
                        (if (passagesOpen) " ▴" else " ▾"), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                }
                val link = r.sources.firstOrNull { it.url.startsWith("http") }
                if (link != null) FilledTonalButton(onClick = {
                    runCatching { uriHandler.openUri(ArogyaGuideLibrary.pageUrl(link.url, link.locator)) }
                        .onFailure { Toast.makeText(context, tr("No browser available.", "ब्राउज़र नहीं है।"), Toast.LENGTH_LONG).show() }
                }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp)) {
                    Text(tr("📄 Open PDF", "📄 PDF खोलें"), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
        if (passagesOpen) r.sources.take(3).forEach { s ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("📄 ${s.title} · ${s.locator}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onOpenSource(s) }) { Text(tr("Read", "पढ़ें")) }
                    }
                    if (s.excerpt.isNotBlank()) ArogyaPassageText(s.copy(excerpt = s.excerpt.take(600) + if (s.excerpt.length > 600) "…" else ""))
                }
            }
        }
    }
}

@Composable
private fun DemoCard(title: String, danger: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = if (danger) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer) else CardDefaults.cardColors()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontWeight = FontWeight.Bold, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            content()
        }
    }
}
