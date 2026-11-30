package com.example.arfas

import kotlinx.coroutines.withContext

import kotlinx.coroutines.Dispatchers

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.InferenceMode
import com.google.firebase.ai.OnDeviceConfig
import com.google.firebase.ai.OnDeviceModelOption
import com.google.firebase.ai.ai
import com.google.firebase.ai.ondevice.DownloadStatus
import com.google.firebase.ai.ondevice.OnDeviceModelStatus
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.example.arfas.ArogyaHybridPolicy.Mode

/**
 * BuildHybridAI 2026 (competition copy only): the ONE place that calls Firebase AI Logic hybrid inference.
 * Gemini Nano runs on the phone (ML Kit Prompt API under Firebase AI Logic); Gemini runs in the cloud through the same
 * GenerativeModel. Replaces Gemma 3n (LiteRT-LM) and Groq in this copy; retrieval, prompts and checks are unchanged.
 *
 * Limits from firebase.google.com/docs/ai-logic/hybrid/android/get-started (28 Nov 2026): on-device is single-turn,
 * text or text + one Bitmap, requests over 4000 tokens are refused on-device (PREFER modes then use the cloud),
 * foreground only, AICore per-app quota (BUSY -> retry with back-off). App Check is required; this build installs the
 * debug provider (debug tokens are accepted by the competition rules).
 */
@OptIn(PublicPreviewAPI::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
object ArogyaFirebaseHybrid {
    private const val TAG = "ArogyaGemini"
    const val NANO_REQUEST_TOKENS = ArogyaFirebaseHybridLimits.NANO_REQUEST_TOKENS
    /** Gemini 3.x always thinks, and thinking tokens come out of maxOutputTokens (firebase.google.com/docs/ai-logic/thinking).
     *  Thinking is kept LOW and this much room is added on top of the app's answer budget, so the answer keeps its full budget. */
    const val CLOUD_THINKING_HEADROOM = 2048
    data class Reply(val text: String, val onDevice: Boolean, val ms: Long, val source: String) {
        val label: String get() = ArogyaHybridPolicy.label(onDevice, cloudModel())
        val sopLabel: String get() = ArogyaHybridPolicy.label(onDevice, cloudModel(), sop = true)
    }

    @Volatile private var ready = false
    /**
     * Which Gemini Nano AICore serves (firebase.google.com/docs/ai-logic/hybrid/android/configuration-options):
     * PREVIEW = Gemini Nano 4 Full [Preview] (needs the AICore Developer Preview, as on the Galaxy S25 Ultra test phone),
     * STABLE = the shipping Nano 2/3. [pickNanoOption] keeps PREVIEW when the phone has it, else STABLE.
     */
    @Volatile var nanoPreview: Boolean = true; private set
    @Volatile var lastError: String = ""; private set
    private val models = HashMap<String, GenerativeModel>()
    // Direct cloud calls need no AICore extension. Local inference is serialized independently.
    private val localInferenceMutex = Mutex()
    private val directCloudModels = HashMap<Int, GenerativeModel>()
    private val quotaState = kotlinx.coroutines.flow.MutableStateFlow(0L)
    val cloudQuotaPause: kotlinx.coroutines.flow.StateFlow<Long> = quotaState
    private var quotaPrefs: android.content.SharedPreferences? = null
    private val quotaLock = Any()

    // Free-tier project: quota errors do not identify the exhausted metric reliably.
    // Pause until the next Pacific midnight (explicit per-minute limits: 60 seconds), or user retry.
    private fun nextQuotaReset(): Long = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("America/Los_Angeles")).apply {
        add(java.util.Calendar.DAY_OF_YEAR, 1)
        set(java.util.Calendar.HOUR_OF_DAY, 0)
        set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun restoreQuota(context: Context) = synchronized(quotaLock) {
        quotaPrefs = context.getSharedPreferences("arogya_cloud_quota", Context.MODE_PRIVATE)
        quotaState.value = quotaPrefs?.getLong("pause_until", 0L)?.takeIf { it > System.currentTimeMillis() } ?: 0L
    }
    fun retryCloud(): Unit = synchronized(quotaLock) {
        quotaState.value = 0L
        quotaPrefs?.edit()?.remove("pause_until")?.apply()
    }
    fun cloudQuotaPaused(): Boolean = synchronized(quotaLock) {
        val until = quotaState.value
        if (until > System.currentTimeMillis()) true else {
            if (until != 0L) retryCloud()
            false
        }
    }
    private fun pauseCloudForQuota(error: Throwable): Unit = synchronized(quotaLock) {
        if (!cloudQuotaPaused()) {
            val detail = generateSequence<Throwable>(error) { it.cause }.take(8)
                .joinToString(" ") { it.message.orEmpty() }.lowercase(java.util.Locale.ROOT)
            val daily = listOf("perday", "per_day", "per day", "daily").any { it in detail }
            val minute = listOf("perminute", "per_minute", "per minute").any { it in detail }
            val until = if (minute && !daily) System.currentTimeMillis() + 60_000L else nextQuotaReset()
            quotaState.value = until
            quotaPrefs?.edit()?.putLong("pause_until", until)?.apply()
        }
    }

    private fun directCloudModel(outputTokens: Int): GenerativeModel = synchronized(directCloudModels) {
        directCloudModels.getOrPut(outputTokens) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = cloudModel(),
                generationConfig = generationConfig {
                    this.maxOutputTokens = outputTokens.coerceAtLeast(64) + CLOUD_THINKING_HEADROOM
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                }
            )
        }
    }

    fun cloudModel(): String = BuildConfig.GEMINI_CLOUD_MODEL.ifBlank { "gemini-3.5-flash" }
    fun configured(): Boolean = BuildConfig.FIREBASE_APP_ID.isNotBlank() && BuildConfig.FIREBASE_API_KEY.isNotBlank() && BuildConfig.FIREBASE_PROJECT_ID.isNotBlank()
    fun isReady(): Boolean = ready

    /** Firebase from local.properties values (no google-services.json in Git), then App Check (debug provider). */
    fun init(context: Context): Boolean = synchronized(this) {
        if (ready) return true
        if (!configured()) { lastError = "Firebase not configured (local.properties)"; Log.w(TAG, "GEMINI_INIT skipped: $lastError"); return false }
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context.applicationContext, FirebaseOptions.Builder()
                    .setApiKey(BuildConfig.FIREBASE_API_KEY).setApplicationId(BuildConfig.FIREBASE_APP_ID)
                    .setProjectId(BuildConfig.FIREBASE_PROJECT_ID).build())
            }
            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
            restoreQuota(context.applicationContext)
            ready = true
            Log.i(TAG, "GEMINI_INIT ok project=${BuildConfig.FIREBASE_PROJECT_ID} cloudModel=${cloudModel()}")
            true
        } catch (e: Exception) { lastError = e.javaClass.simpleName + ": " + e.message; Log.w(TAG, "GEMINI_INIT failed $lastError"); false }
    }

    private fun sdkMode(m: Mode): InferenceMode = when (m) {
        Mode.PREFER_ON_DEVICE -> InferenceMode.PREFER_ON_DEVICE
        Mode.PREFER_IN_CLOUD -> InferenceMode.PREFER_IN_CLOUD
        Mode.ONLY_ON_DEVICE -> InferenceMode.ONLY_ON_DEVICE
        Mode.ONLY_IN_CLOUD -> InferenceMode.ONLY_IN_CLOUD
    }

    /** One model per (mode, output ceiling). The cloud keeps the app's full budget; on-device asks for what fits. */
    /**
     * 28 Nov 2026 (phone test: Ask SOP about 160 s on Gemini Nano 4 Full): AICore also offers PREVIEW_FAST, "optimized for
     * maximum speed and lower latency" (firebase.google.com/docs/ai-logic/hybrid/android/configuration-options). It is
     * used only for short helper steps (search plan, passage pick: [fast] = true) and only when this phone reports it
     * AVAILABLE; the answer, forms and photos keep the full model.
     */
    @Volatile var fastAvailable: Boolean = false; private set

    private fun model(mode: Mode, maxOutputTokens: Int, cloudOutputTokens: Int = maxOutputTokens, fast: Boolean = false): GenerativeModel = synchronized(models) {
        val onDevice = maxOutputTokens.coerceIn(64, NANO_REQUEST_TOKENS)
        val useFast = fast && fastAvailable && nanoPreview
        val key = "$mode:$maxOutputTokens:$cloudOutputTokens:$nanoPreview:$useFast"
        models.getOrPut(key) {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = cloudModel(),
                generationConfig = generationConfig {
                    this.maxOutputTokens = cloudOutputTokens.coerceAtLeast(64) + CLOUD_THINKING_HEADROOM
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
                },
                onDeviceConfig = OnDeviceConfig(mode = sdkMode(mode), maxOutputTokens = onDevice,
                    modelOption = if (useFast) OnDeviceModelOption.PREVIEW_FAST else if (nanoPreview) OnDeviceModelOption.PREVIEW else OnDeviceModelOption.STABLE)
            )
        }
    }

    /**
     * Generates [prompt] (streamed; [onPartial] gets each piece). [stop] ends the stream early (loop guard).
     * Throws on failure so callers keep their existing "this engine could not answer" handling.
     */
    /** 30 Nov 2026 (phone test: "Working… 0 s" frozen for 30-45 s): every Gemini call runs off the main thread, so the
     *  screen, its timer and progress bar keep moving while Firebase / AICore prepare and answer. */
    suspend fun generate(prompt: String, mode: Mode, maxOutputTokens: Int, onPartial: ((String) -> Unit)? = null,
                         stop: (CharSequence) -> Boolean = { false }, cloudOutputTokens: Int = maxOutputTokens, fast: Boolean = false,
                         onSource: ((String) -> Unit)? = null): Reply =
        withContext(Dispatchers.IO) {
            if (mode == Mode.ONLY_IN_CLOUD) {
                // Match the original application's direct completion path, preserving the full output budget.
                check(ready) { "Gemini not ready: $lastError" }
                val start = android.os.SystemClock.elapsedRealtime()
                if (cloudQuotaPaused()) {
                    Log.i(TAG, "RECOVERY_CLOUD_QUOTA_PAUSED")
                    throw IllegalStateException("Free Cloud AI quota reached; use Gemini Nano or manually retry Cloud")
                }
                Log.i(TAG, "RECOVERY_CLOUD_START inputChars=${prompt.length} outputBudget=$cloudOutputTokens")
                try {
                    val response = directCloudModel(cloudOutputTokens).generateContent(prompt)
                    val answer = response.text.orEmpty()
                    onSource?.invoke("In Cloud")
                    if (answer.isNotEmpty()) onPartial?.invoke(answer)
                    val ms = android.os.SystemClock.elapsedRealtime() - start
                    Log.i(TAG, "RECOVERY_CLOUD_DONE ms=$ms chars=${answer.length}")
                    Reply(answer, false, ms, "In Cloud")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    lastError = e.javaClass.simpleName + ": " + e.message.orEmpty().take(160)
                    if (generateSequence<Throwable>(e) { it.cause }.take(8).any { it.javaClass.simpleName == "QuotaExceededException" }) {
                        pauseCloudForQuota(e)
                        Log.i(TAG, "RECOVERY_CLOUD_QUOTA_REACHED")
                    }
                    Log.w(TAG, "RECOVERY_CLOUD_FAILED $lastError")
                    throw e
                }
            } else localInferenceMutex.withLock {
                generateNow(prompt, mode, maxOutputTokens, onPartial, stop, cloudOutputTokens, fast, onSource)
            }
        }

    private suspend fun generateNow(prompt: String, mode: Mode, maxOutputTokens: Int, onPartial: ((String) -> Unit)?,
                         stop: (CharSequence) -> Boolean, cloudOutputTokens: Int, fast: Boolean,
                         onSource: ((String) -> Unit)?): Reply {
        check(ready) { "Gemini not ready: $lastError" }
        val t = System.currentTimeMillis()
        val perfStart = android.os.SystemClock.elapsedRealtime()
        var firstTokenLogged = false
        var attempt = 0
        while (true) {
            val text = StringBuilder(); var source = ""; var stopped = false
            try {
                model(mode, maxOutputTokens, cloudOutputTokens, fast).generateContentStream(prompt).transformWhile { chunk -> emit(chunk); !stopped }.collect { chunk ->
                    val was = source
                    source = runCatching { chunk.inferenceSource.toString() }.getOrDefault(source)
                    if (source != was) onSource?.invoke(source)   // 29 Nov 2026: a reply cut by a time limit still knows which side wrote it
                    chunk.text?.let { piece ->
                        if (!firstTokenLogged && piece.isNotEmpty()) {
                            firstTokenLogged = true
                            Log.i(TAG, "PERF_GEMINI_FIRST_TOKEN mode=$mode source=$source ms=${android.os.SystemClock.elapsedRealtime() - perfStart}")
                        }
                        text.append(piece); onPartial?.invoke(piece); if (stop(text)) stopped = true
                    }
                }
                val onDevice = source.contains("DEVICE", ignoreCase = true)
                val r = Reply(text.toString(), onDevice, System.currentTimeMillis() - t, source)
                Log.i(TAG, "GEMINI_GENERATE mode=$mode source=$source onDevice=$onDevice chars=${r.text.length} ms=${r.ms} stopped=$stopped")
                return r
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                val msg = (e.javaClass.simpleName + " " + (e.message ?: "")).take(240)
                // Stopped at the output limit after some text: keep the text (callers' checks decide if it is usable).
                if (msg.contains("MAX_TOKENS") && text.isNotBlank()) {
                    val onDevice = source.contains("DEVICE", ignoreCase = true)
                    Log.w(TAG, "GEMINI_GENERATE cut at MAX_TOKENS mode=$mode chars=${text.length}")
                    return Reply(text.toString(), onDevice, System.currentTimeMillis() - t, source)
                }
                // AICore per-app quota: retry with back-off (documented ErrorCode.BUSY), at most twice.
                if (msg.contains("BUSY", true) && attempt < 2 && text.isEmpty()) { attempt++; Log.i(TAG, "PERF_GEMINI_RETRY mode=$mode reason=BUSY attempt=$attempt"); delay(1000L shl attempt); continue }
                // 28 Nov 2026 phone log: the cloud answered "This model is currently experiencing high demand" (temporary):
                // one more try after 3 s. A quota error is not retried (another request would only use more quota).
                if (msg.contains("high demand", true) && attempt < 1 && text.isEmpty()) { attempt++; Log.i(TAG, "PERF_GEMINI_RETRY mode=$mode reason=high_demand attempt=$attempt"); delay(3000L); continue }
                lastError = msg
                Log.w(TAG, "GEMINI_GENERATE failed mode=$mode $msg")
                throw e
            }
        }
    }

    /**
     * One photo + instruction (Gemini Nano on the phone accepts text and one Bitmap). Patient photos use ONLY_ON_DEVICE.
     * Throws on failure like [generate].
     */
    suspend fun generateImage(prompt: String, bitmap: android.graphics.Bitmap, mode: Mode, maxOutputTokens: Int): Reply =
        withContext(Dispatchers.IO) {
            if (mode == Mode.ONLY_IN_CLOUD) generateImageNow(prompt, bitmap, mode, maxOutputTokens)
            else localInferenceMutex.withLock { generateImageNow(prompt, bitmap, mode, maxOutputTokens) }
        }

    private suspend fun generateImageNow(prompt: String, bitmap: android.graphics.Bitmap, mode: Mode, maxOutputTokens: Int): Reply {
        check(ready) { "Gemini not ready: $lastError" }
        val t = System.currentTimeMillis()
        val r = model(mode, maxOutputTokens).generateContent(content { image(bitmap); text(prompt) })
        val source = runCatching { r.inferenceSource.toString() }.getOrDefault("")
        val reply = Reply(r.text.orEmpty(), source.contains("DEVICE", ignoreCase = true), System.currentTimeMillis() - t, source)
        Log.i(TAG, "GEMINI_IMAGE mode=$mode source=$source chars=${reply.text.length} ms=${reply.ms}")
        return reply
    }

    /** Gemini Nano 4 preview if the phone has it (or can download it), else the stable Nano. Returns the status used. */
    suspend fun pickNanoOption(): String {
        val before = nanoPreview; var decided = false
        try { return pickNanoOptionNow().also { decided = true } } finally { if (!decided) nanoPreview = before }
    }

    private suspend fun pickNanoOptionNow(): String {
        // 30 Nov 2026 (phone test: card and voice form fell back to fixed rules): the remembered status is set only once
        // the whole check has finished. Before, a check stopped half-way (Setup's 8 s limit) could leave the preview's
        // "UNAVAILABLE" remembered while the stable Nano was fine, and every feature then skipped Nano.
        nanoPreview = true
        val preview = withContext(Dispatchers.IO) { nanoStatusNow() }
        if (preview == "UNAVAILABLE" || preview.startsWith("ERROR")) {
            nanoPreview = false
            val stable = withContext(Dispatchers.IO) { nanoStatusNow() }
            if (stable == "UNAVAILABLE" || stable.startsWith("ERROR")) nanoPreview = true   // neither: report the preview's status
            Log.i(TAG, "GEMINI_NANO_OPTION preview=$preview stable=$stable using=${if (nanoPreview) "PREVIEW" else "STABLE"}")
            return (if (nanoPreview) preview else stable).also { lastNanoStatus = it }
        }
        lastNanoStatus = preview
        Log.i(TAG, "GEMINI_NANO_OPTION preview=$preview using=PREVIEW")
        fastAvailable = preview == "AVAILABLE" && runCatching {
            Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(modelName = cloudModel(),
                onDeviceConfig = OnDeviceConfig(mode = InferenceMode.ONLY_ON_DEVICE, maxOutputTokens = 64, modelOption = OnDeviceModelOption.PREVIEW_FAST))
                .onDeviceExtension?.checkStatus() == OnDeviceModelStatus.AVAILABLE
        }.getOrDefault(false)
        Log.i(TAG, "GEMINI_NANO_FAST available=$fastAvailable")
        return preview
    }

    /** Gemini Nano on this phone: AVAILABLE, DOWNLOADABLE, DOWNLOADING, UNAVAILABLE or NOT_READY / ERROR. */
    /** The last [nanoStatus] result, for screens that cannot wait for a check. */
    @Volatile var lastNanoStatus: String = ""; private set

    suspend fun nanoStatus(): String = withContext(Dispatchers.IO) { nanoStatusNow() }.also { lastNanoStatus = it }

    /** False only when the last check said Nano cannot run here (unknown, downloadable or downloading still try it). */
    fun nanoMayRun(): Boolean = !(lastNanoStatus == "UNAVAILABLE" || lastNanoStatus == "NOT_READY" || lastNanoStatus.startsWith("ERROR"))

    /** 30 Nov 2026: a negative remembered status is checked again (complete check) before a feature gives up on Nano. */
    private val nanoRefreshMutex = Mutex()
    private var lastNegativeRefreshAt = -15_000L

    suspend fun nanoUsable(): Boolean {
        if (!ready) return false
        if (nanoMayRun()) return true
        return nanoRefreshMutex.withLock {
            if (nanoMayRun()) return@withLock true
            val now = android.os.SystemClock.elapsedRealtime()
            // Avoid repeated preview/stable checks at every pipeline stage after a
            // negative result. Setup's explicit checks still refresh status directly.
            if (now - lastNegativeRefreshAt >= 15_000L) {
                runCatching { pickNanoOption() }.onFailure { if (it is CancellationException) throw it }
                lastNegativeRefreshAt = android.os.SystemClock.elapsedRealtime()
                Log.i(TAG, "PERF_NANO_STATUS ms=${lastNegativeRefreshAt - now} status=$lastNanoStatus")
            } else Log.i(TAG, "PERF_NANO_STATUS cachedNegative=true status=$lastNanoStatus")
            nanoMayRun()
        }
    }

    private suspend fun nanoStatusNow(): String {
        if (!ready) return "NOT_READY"
        return try {
            val s: Any = model(Mode.PREFER_ON_DEVICE, 256).onDeviceExtension?.checkStatus() ?: return "UNAVAILABLE"
            when {
                s == OnDeviceModelStatus.AVAILABLE -> "AVAILABLE"
                s == OnDeviceModelStatus.DOWNLOADABLE -> "DOWNLOADABLE"
                s == OnDeviceModelStatus.DOWNLOADING -> "DOWNLOADING"
                s == OnDeviceModelStatus.UNAVAILABLE -> "UNAVAILABLE"
                else -> s.toString()
            }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { "ERROR ${e.javaClass.simpleName}: ${e.message?.take(120)}" }
    }

    suspend fun nanoModelName(): String = try { model(Mode.PREFER_ON_DEVICE, 256).onDeviceExtension?.getModelName().orEmpty() }
        catch (e: CancellationException) { throw e } catch (e: Exception) { "" }

    /** Starts the Gemini Nano download (not automatic); [progress] gets readable events. Returns true when completed. */
    suspend fun downloadNano(progress: (String) -> Unit): Boolean {
        val ext = model(Mode.PREFER_ON_DEVICE, 256).onDeviceExtension ?: return false
        var done = false
        ext.download().collect { ev ->
            val e: Any = ev
            when (e) {
                is DownloadStatus.DownloadCompleted -> { done = true; progress("completed") }
                is DownloadStatus.DownloadFailed -> progress("failed: $e")
                else -> progress(e.toString())
            }
        }
        Log.i(TAG, "GEMINI_NANO_DOWNLOAD done=$done")
        return done
    }

    suspend fun warmUp() = withContext(Dispatchers.IO) { warmUpNow() }

    private suspend fun warmUpNow() {
        try { model(Mode.PREFER_ON_DEVICE, 256).onDeviceExtension?.warmUp() }
        catch (e: CancellationException) { throw e } catch (e: Exception) { Log.w(TAG, "GEMINI_WARMUP failed ${e.message?.take(120)}") }
    }

    /**
     * Proof-of-concept check (go/no-go): Nano status and model, offline English and Hindi answers on the phone, one cloud
     * answer. Results go to the app log (Settings -> share app log), lines starting with GEMINI_SELFTEST.
     */
    suspend fun selfTest(online: Boolean): List<String> {
        val out = ArrayList<String>()
        fun note(s: String) { out += s; Log.i(TAG, "GEMINI_SELFTEST $s") }
        note("configured=${configured()} ready=$ready cloudModel=${cloudModel()} lastError=$lastError")
        if (!ready) return out
        val st = pickNanoOption(); note("nano option=${if (nanoPreview) "PREVIEW" else "STABLE"} status=$st model=${nanoModelName()}")
        if (st == "DOWNLOADABLE") note("nano download started=${runCatching { downloadNano { note("download $it") } }.getOrElse { "error ${it.message}" }}")
        val tests = listOf(
            "en" to "In 3 short numbered steps, what should an ASHA worker do for a newborn baby who is cold to touch?",
            "hi" to "हिंदी में 3 छोटे बिंदुओं में बताइए: नवजात शिशु का शरीर ठंडा हो तो आशा कार्यकर्ता क्या करे?",
            "rh" to "Roman Hindi mein 3 chhote points mein batao: navjaat bachcha thanda ho to ASHA kya kare?")
        for ((lang, q) in tests) {
            val r = runCatching { generate(q, Mode.ONLY_ON_DEVICE, 256) }
            note("on_device lang=$lang ok=${r.isSuccess} " + (r.getOrNull()?.let { "ms=${it.ms} source=${it.source} text=${it.text.replace('\n', ' ').take(300)}" } ?: "error=${r.exceptionOrNull()?.message?.take(200)}"))
        }
        if (online) {
            val r = runCatching { generate(tests[1].second, Mode.ONLY_IN_CLOUD, 512) }
            note("cloud lang=hi ok=${r.isSuccess} " + (r.getOrNull()?.let { "ms=${it.ms} source=${it.source} text=${it.text.replace('\n', ' ').take(300)}" } ?: "error=${r.exceptionOrNull()?.message?.take(200)}"))
        }
        return out
    }
}
