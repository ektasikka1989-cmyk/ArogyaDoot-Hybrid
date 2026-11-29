package com.example.arfas

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The Ask SOP-specific view state survives closing/reopening the dialog in a visit session. */
class SopNavSession {
    var typed by mutableStateOf("")
    var statement by mutableStateOf("")
    var plan by mutableStateOf<SopNavPlan?>(null)
    var turns by mutableStateOf<List<SopClarificationTurn>>(emptyList())
    var result by mutableStateOf<SopNavResults?>(null)
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var warning by mutableStateOf<String?>(null)
    var attachmentReviewed by mutableStateOf(false)
    var reviewedAttachmentText by mutableStateOf("")
    var lastSearchAttachment by mutableStateOf("")
    /** Free follow-up (21 Nov 2026): the first question of this chat while the worker is asking more about its answer. */
    var followUpOf by mutableStateOf<String?>(null)
    /** Earlier questions and answers of this chat, shown above the current one. */
    var earlier by mutableStateOf<List<Pair<String, SopNavResults>>>(emptyList())
    /** A very short question waiting for "who is it for" before searching. */
    var vague by mutableStateOf<String?>(null)
    /** 28 Nov 2026: bumped by New and by "Other examples", so the example questions change each time. */
    var samplesRound by mutableStateOf(0)
    fun clear() { samplesRound++; typed = ""; statement = ""; plan = null; turns = emptyList(); result = null; error = ""; warning = null; attachmentReviewed = false; reviewedAttachmentText = ""; lastSearchAttachment = ""; followUpOf = null; earlier = emptyList(); vague = null }
}

/**
 * Standalone, source-first Ask SOP. The worker's actual statement is immutable once submitted;
 * Gemma asks guideline-derived questions and drafts a cited answer; original evidence remains visible.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArogyaSopNavigatorDialog(
    ai: ArogyaVisitAi?,
    hindi: Boolean,
    visit: ArogyaVisit,
    state: SopNavSession,
    initialQuestion: String,
    attachmentNames: List<String>,
    attachmentLoading: Boolean,
    onPhoto: () -> Unit,
    onFile: () -> Unit,
    onRemoveAttachment: () -> Unit,
    onClose: () -> Unit,
    onGuides: () -> Unit
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var work by remember { mutableStateOf<Job?>(null) }
    var selected by remember { mutableStateOf<SopNavSource?>(null) }
    var historyOpen by remember { mutableStateOf(false) }
    var oldHistory by remember { mutableStateOf(ArogyaSopHistoryStore.list(ctx)) }
    // Notebook (21 Nov 2026): what she was told, kept on this phone without names/numbers; never used to answer.
    val clean: (String) -> String = { ArogyaOnlinePolicy.scrub(it, visit) }
    val notebookIds = remember { mutableMapOf<Int, Long>() }
    var notebook by remember { mutableStateOf<List<SopNotebook.Entry>>(emptyList()) }
    var notebookNote by remember { mutableStateOf("") }
    // Screen language toggle at the top (starts from the app setting). It changes the screen's own text; the guideline
    // passages stay exactly as printed and the AI summary follows the language of the question.
    var screenHindi by remember { mutableStateOf(hindi) }
    @Suppress("NAME_SHADOWING") val hindi = screenHindi
    val choose = { en: String, hi: String -> if (hindi) hi else en }
    LaunchedEffect(initialQuestion) {
        if (state.statement.isBlank() && state.typed.isBlank() && initialQuestion.isNotBlank()) state.typed = initialQuestion
    }
    fun beginSearch(plan: SopNavPlan, turns: List<SopClarificationTurn>, attachment: String) {
        val engine = ai ?: run { state.error = choose("Local guide is not ready.", "ऑफ़लाइन गाइड तैयार नहीं है।"); return }
        val submitted = state.typed
        state.busy = true; state.error = ""
        work = scope.launch {
            try {
                val result = engine.sopNavigate(plan, turns, attachment)
                // Commit conversation only after a successful turn. Failure leaves the previous reply available.
                if (result.status == "deadline" && state.plan != null) {
                    state.error = choose("Time limit reached. Your previous result and unsent reply are retained; retry if appropriate.", "समय सीमा पूरी हुई। पिछला जवाब और आपका नया उत्तर सुरक्षित हैं।")
                    return@launch
                }
                val previous = state.result
                if (previous != null && plan.original.contains(SOP_FOLLOW_UP_MARK) && previous.answer.isNotBlank())
                    state.earlier = state.earlier + (sopShownQuestion(state.statement) to previous)
                state.statement = plan.original
                state.plan = if (result.status == "deadline") null else plan
                state.result = result
                state.turns = result.turns
                if (result.answer.isNotBlank()) {
                    val id = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SopNotebookStore.record(ctx, result, clean) }
                    if (id > 0) notebookIds[System.identityHashCode(result)] = id
                }
                state.lastSearchAttachment = attachment
                if (state.typed == submitted && result.status != "deadline") state.typed = ""
                val sources = result.groups.flatMap { it.passages }.distinctBy { it.docId to it.chunkId }.mapIndexed { i, p ->
                    ArogyaSource("${i + 1}", p.title, p.page?.let { "Page $it" } ?: p.locator, p.passage, p.url, date = p.publicationDate)
                }
                if (sources.isNotEmpty() && result.status != "deadline") ArogyaSopHistoryStore.addNavigator(ctx, plan.original, sources)
                oldHistory = ArogyaSopHistoryStore.list(ctx)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.error = e.message ?: "Could not read the installed guide." }
            finally { state.busy = false }
        }
    }
    fun submit() {
        val words = state.typed.trim()
        if (words.isBlank() || state.busy) return
        if (words.length > SopRagConversation.MAX_REPLY_CHARS) {
            state.error = choose("Please shorten the reply to 700 characters. Your text is retained.", "जवाब 700 अक्षरों तक छोटा करें। आपका पाठ सुरक्षित है।")
            return
        }
        // 20 Nov 2026: a reply to the one follow-up question continues the conversation; any other message is a new question.
        val follow = state.result?.takeIf { it.status in setOf("clarify", "partial_clarify") && it.followUp.isNotBlank() }
        val existing = if (follow != null) state.plan else null
        // 21 Nov 2026 (no gates): text read from an attached photo/PDF is used as shown in the editable box; no tick needed.
        val attachment = if (attachmentNames.isNotEmpty()) state.reviewedAttachmentText.trim() else ""
        val root = state.followUpOf
        // A very short new question (under four words, nothing attached): ask who it is for before searching, because
        // the guidelines differ by patient group. Generic groups only; "Search anyway" skips it.
        if (existing == null && root == null && attachment.isBlank() && state.vague != words && sopTooShort(words)) {
            state.vague = words; return
        }
        state.vague = null
        val plan = existing ?: if (root != null) {
            val joined = root + SOP_FOLLOW_UP_MARK + words
            if (joined.length > SopRagConversation.MAX_REPLY_CHARS) {
                state.error = choose("The first question and this follow-up together are too long. Shorten the follow-up or use New.", "पहला सवाल और यह सवाल मिलाकर बहुत लंबे हैं। छोटा लिखें या नया सवाल शुरू करें।")
                return
            }
            SopNavPlan(joined)
        } else SopNavPlan(words)
        val turns = if (existing == null || follow == null) emptyList()
            else state.turns + SopClarificationTurn(follow.followUp, words, listOf(SopQuestionReply(follow.followUp, words)))
        val facts = SopOnDeviceRag.workerFacts(plan.original,turns,attachment)
        state.warning = ArogyaUrgentTriage.assess(facts, visit) ?: if (existing != null) state.warning else null
        if (SopRagConversation.exceeds(plan.original,turns,attachment)) {
            state.error = choose("This conversation and reviewed text exceed the safe context limit. Shorten the attachment or use New for a narrower case. Nothing has been truncated.", "बातचीत और जाँचा हुआ पाठ सीमा से लंबा है। पाठ छोटा करें या नया सवाल शुरू करें। कोई पाठ काटा नहीं गया।")
            return
        }
        beginSearch(plan,turns,attachment)
    }
    Dialog(onDismissRequest = { if (!state.busy) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(6.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 28 Nov 2026 (owner: cluttered header): close, one-line title, language, New, and ⋮ for past answers and guides.
                    val pad = PaddingValues(horizontal = 8.dp)
                    TextButton(onClick = onClose, enabled = !state.busy, contentPadding = pad) { Text("✕") }
                    Text(choose("Ask SOP", "SOP से पूछें"), modifier = Modifier.weight(1f), maxLines = 1,
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { screenHindi = !screenHindi }, contentPadding = pad) { Text(if (hindi) "EN" else "हिं") }
                    TextButton(onClick = { work?.cancel(); state.clear() }, enabled = !state.busy, contentPadding = pad) { Text(choose("New", "नया")) }
                    var headerMenu by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { headerMenu = true }, enabled = !state.busy, contentPadding = pad) { Text("⋮") }
                        DropdownMenu(expanded = headerMenu, onDismissRequest = { headerMenu = false }) {
                            DropdownMenuItem(text = { Text(choose("☰ Past answers", "☰ पिछले जवाब")) }, onClick = {
                                headerMenu = false; historyOpen = !historyOpen; if (historyOpen) { notebook = SopNotebookStore.list(ctx); notebookNote = "" } })
                            DropdownMenuItem(text = { Text(choose("📚 Guides on this phone", "📚 फ़ोन की गाइड")) }, onClick = { headerMenu = false; onGuides() })
                        }
                    }
                }
                HorizontalDivider()
                if (historyOpen) {
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(choose("📓 Past answers (on this phone)", "📓 पिछले जवाब (इसी फ़ोन पर)"), fontWeight = FontWeight.Bold)
                        Text(choose("A record of what you were told, without names or phone numbers. It is only for reading: a new question is always answered fresh.",
                            "आपको क्या बताया गया उसका रिकॉर्ड, नाम या फ़ोन नंबर के बिना। यह सिर्फ़ पढ़ने के लिए है: नया सवाल हमेशा नए सिरे से जवाब पाता है।"), style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = notebook.isNotEmpty(), onClick = {
                                notebookNote = runCatching {
                                    val fmt = java.text.SimpleDateFormat("d MMM yyyy, HH:mm", java.util.Locale.ENGLISH)
                                    val name = "AskSOP_notebook_" + java.text.SimpleDateFormat("yyyyMMdd_HHmm", java.util.Locale.ENGLISH).format(java.util.Date()) + ".txt"
                                    val uri = ArogyaDownloads.create(ctx, name, "text/plain", "ArogyaDoot")
                                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(SopNotebook.exportText(notebook) { t -> fmt.format(java.util.Date(t)) }.toByteArray()) }
                                    ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(android.content.Intent.EXTRA_STREAM, uri).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), name)
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                    choose("Saved to Downloads/ArogyaDoot/$name", "Downloads/ArogyaDoot/$name में सहेजा")
                                }.getOrElse { choose("Could not export: ", "एक्सपोर्ट नहीं हुआ: ") + (it.message ?: "") }
                            }) { Text(choose("Export", "एक्सपोर्ट")) }
                            TextButton(enabled = notebook.isNotEmpty(), onClick = { SopNotebookStore.clear(ctx); notebook = emptyList() }) { Text(choose("Clear notebook", "नोटबुक हटाएँ")) }
                        }
                        if (notebookNote.isNotBlank()) Text(notebookNote, style = MaterialTheme.typography.labelSmall)
                        if (notebook.isEmpty()) Text(choose("No answers saved yet.", "अभी कोई जवाब सहेजा नहीं गया।"), style = MaterialTheme.typography.bodySmall)
                        // Whole conversations, newest first (a follow-up belongs to its first question), like a chat history.
                        notebook.groupBy { it.conversation }.values.forEach { chat -> SopScaledText { SopNotebookChatCard(chat.sortedBy { it.id }, hindi, onOpen = { selected = it },
                            // Continue a past chat: her next question is a follow-up on that first question (searched fresh).
                            onContinue = if (state.busy) null else { root -> state.clear(); state.followUpOf = root; historyOpen = false }) } }
                        HorizontalDivider()
                        Text(choose("Previous questions (on this phone)", "पिछले सवाल (इसी फ़ोन पर)"), fontWeight = FontWeight.Bold)
                        Text(choose("Opening a question starts a fresh search.", "सवाल खोलने पर नई खोज होगी।"), style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { ArogyaSopHistoryStore.clear(ctx); oldHistory = emptyList() }, enabled = !state.busy && oldHistory.isNotEmpty()) { Text(choose("Clear saved questions", "सहेजे गए सवाल हटाएँ")) }
                        oldHistory.asReversed().forEach { h ->
                            OutlinedButton(onClick = {
                                state.clear(); state.typed = h.question; historyOpen = false
                            }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) { Text(h.question, maxLines = 2) }
                        }
                    }
                } else {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (state.statement.isBlank()) item {
                            // Shown only before the first question (21 Nov 2026 phone review: no permanent explanatory text).
                            Text(choose("Ask in Hindi, English or Hinglish. You get the official guideline passages with their page, and a short AI summary.",
                                "हिंदी, अंग्रेज़ी या हिंग्लिश में पूछें। आपको सरकारी गाइड के अंश उनके पन्ने के साथ और एक छोटा AI सारांश मिलेगा।"),
                                style = MaterialTheme.typography.bodyMedium)
                            val prompts = listOf(
                                choose("The baby is not feeding and the mother has a fever after delivery.", "बच्चा दूध नहीं पी रहा और माँ को डिलीवरी के बाद बुखार है।"),
                                choose("I missed an HBNC visit and need to complete the register.", "HBNC विज़िट छूट गई और मुझे रजिस्टर भरना है।"),
                                choose("What should I record during a home visit for a newborn?", "नवजात की घर विज़िट में क्या-क्या दर्ज करना है?"),
                                choose("A child's vaccine was missed; show the relevant government pages.", "बच्चे का टीका छूट गया; सरकारी गाइड के पन्ने दिखाओ।"),
                                choose("I need instructions for ASHA diary and ANM reporting.", "मुझे आशा डायरी और ANM रिपोर्टिंग की गाइड चाहिए।"),
                                choose("A child has diarrhoea. How do I prepare and give ORS?", "बच्चे को दस्त हैं। ORS कैसे बनाएँ और दें?"),
                                choose("When should a pregnant woman get her antenatal check-ups?", "गर्भवती महिला की प्रसव पूर्व जाँच कब-कब होनी चाहिए?"),
                                choose("What are the danger signs in a newborn that need referral?", "नवजात में कौन से खतरे के लक्षण दिखें तो रेफ़र करें?"),
                                choose("How many iron and folic acid tablets should a pregnant woman take?", "गर्भवती महिला को आयरन-फोलिक एसिड की कितनी गोलियाँ लेनी हैं?"),
                                choose("What should I tell a mother about exclusive breastfeeding?", "माँ को केवल स्तनपान के बारे में क्या बताऊँ?"),
                                choose("Which family planning methods can I discuss after delivery?", "डिलीवरी के बाद परिवार नियोजन के कौन से तरीके बता सकती हूँ?"),
                                choose("A child has fever and fast breathing. What should I do?", "बच्चे को बुखार है और साँस तेज़ चल रही है। क्या करूँ?")
                            )
                            val picks = remember(state.statement.isBlank(), state.samplesRound) {
                                // A fresh random pair each time the screen opens or a new chat starts, never the pair shown just before.
                                val fresh = prompts.indices.filter { it !in SopSampleMemory.last }.shuffled().take(2)
                                SopSampleMemory.last = fresh.toSet(); fresh
                            }
                            if (state.typed.isBlank()) {
                                picks.map { prompts[it] }.forEach { q ->
                                    OutlinedButton(onClick = { state.typed = q }, modifier = Modifier.fillMaxWidth()) { Text(q) }
                                }
                                TextButton(onClick = { state.samplesRound++ }) { Text(choose("↻ Other examples", "↻ दूसरे उदाहरण")) }
                            }
                        }
                        state.earlier.forEachIndexed { i, (q, r) -> item(key = "earlier_$i") { SopEarlierExchange(q, r, hindi) } }
                        if (state.statement.isNotBlank()) item {
                            SopUserBubble(sopShownQuestion(state.statement))
                            state.turns.forEach { turn ->
                                if (turn.questions.isNotBlank()) Text("❓ " + turn.questions, style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                                SopUserBubble(if (turn.questions.isBlank()) "✏️ " + turn.reply.removePrefix("I mean: ") else turn.reply)
                            }
                            state.warning?.let { w -> Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                                Text(w, Modifier.padding(12.dp))
                            } }
                        }
                        if (state.busy) item { SopWorking(hindi) }
                        if (state.error.isNotBlank()) item { Text(state.error, color = MaterialTheme.colorScheme.error) }
                        state.result?.let { results ->
                            if (state.busy || state.error.isNotBlank()) item {
                                Text(choose("Previous result — it does not include anything sent after it.", "पिछला जवाब — इसमें बाद में भेजी जानकारी शामिल नहीं है।"), style = MaterialTheme.typography.bodySmall)
                            }
                            sopResultItems(results, hindi,
                                onOpen = { src, quote -> selected = src.copy(highlight = quote) },
                                onEdit = { state.typed = sopShownQuestion(results.original); state.plan = null; state.turns = emptyList(); state.result = null; state.statement = "" },
                                onQuick = { state.typed = it },
                                onReply = { reply -> state.typed = reply; submit() },
                                onCorrect = { meant ->
                                    if (!state.busy) beginSearch(SopNavPlan(results.original),
                                        results.turns + SopClarificationTurn("", "I mean: $meant"), state.lastSearchAttachment)
                                },
                                // Retry keeps the original question and every reply given so far.
                                onRetry = { beginSearch(SopNavPlan(results.original), results.turns, state.lastSearchAttachment) },
                                extras = ai?.let { engine -> SopAnswerExtras(
                                    translate = { text, toHindi -> engine.sopTranslate(text, toHindi) },
                                    checkOnline = { engine.sopCheckOnline(results) },
                                    explainFamily = { answer, quote, h -> engine.familyExplainDetailed(answer, quote, h).let { (txt, by, _) -> txt to by } },
                                    section = { kind -> engine.sopSection(results, kind).also { (lines, by) ->
                                        val id = notebookIds[System.identityHashCode(results)] ?: 0L
                                        if (lines != null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { SopNotebookStore.recordSection(ctx, id, kind, lines, by, clean) }
                                    } },
                                    feedback = { up, note ->
                                        val id = notebookIds[System.identityHashCode(results)] ?: 0L
                                        scope.launch(kotlinx.coroutines.Dispatchers.IO) { SopNotebookStore.recordRating(ctx, id, up, note, clean) }
                                    }) },
                                onFollowUp = if (state.busy) null else {
                                    { state.followUpOf = state.followUpOf ?: results.original.substringBefore(SOP_FOLLOW_UP_MARK); state.typed = "" }
                                })
                        }
                    }
                }
                if (attachmentNames.isNotEmpty()) {
                    Card { Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("📎 " + attachmentNames.joinToString(", "), modifier = Modifier.weight(1f), maxLines = 1)
                            TextButton(enabled = !state.busy, onClick = { onRemoveAttachment(); state.attachmentReviewed = false; state.reviewedAttachmentText = "" }) {
                                Text(choose("Remove", "हटाएँ"))
                            }
                        }
                        val preview = ai?.sopAttachmentPreview().orEmpty()
                        LaunchedEffect(preview) {
                            // New extraction invalidates prior approval. The worker can correct OCR errors.
                            state.reviewedAttachmentText = preview
                            state.attachmentReviewed = false
                        }
                        OutlinedTextField(value = state.reviewedAttachmentText, enabled = !state.busy,
                            onValueChange = { state.reviewedAttachmentText = it; state.attachmentReviewed = false },
                            label = { Text(choose("Text read from the attachment (correct it if wrong)", "अटैचमेंट से पढ़ा पाठ (गलत हो तो सुधारें)")) },
                            modifier = Modifier.fillMaxWidth(), maxLines = 5)
                        if (state.reviewedAttachmentText.length > SopRagConversation.MAX_WORKER_CHARS) Text(choose("Reviewed text is too long to include unchanged. Select the relevant text yourself or leave it unselected; nothing will be silently cut.", "पाठ बहुत लंबा है। ज़रूरी पाठ खुद चुनें या इसे शामिल न करें; पाठ अपने आप नहीं काटा जाएगा।"), color = MaterialTheme.colorScheme.error)
                        if (preview.isBlank()) Text(choose("No readable text found.", "पढ़ने योग्य पाठ नहीं मिला।"),
                            style = MaterialTheme.typography.bodySmall)
                    } }
                }
                if (attachmentLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
                state.vague?.let { short ->
                    SopWhoIsItFor(short, hindi, enabled = !state.busy,
                        onPick = { group -> val q = "$short — $group"; state.typed = q; state.vague = q; submit() },
                        onAnyway = { state.typed = short; submit() },
                        onDismiss = { state.vague = null })
                }
                state.followUpOf?.let { root ->
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(choose("Follow-up (new, still being tested) to:", "आगे का सवाल (नया, अभी परखा जा रहा) इस पर:"), style = MaterialTheme.typography.labelSmall)
                                Text(root, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                            }
                            TextButton(onClick = { state.followUpOf = null }, enabled = !state.busy) { Text("✕") }
                        }
                    }
                }
                SopComposer(
                    value = state.typed, onValueChange = { state.typed = it },
                    hindi = hindi, busy = state.busy || attachmentLoading, canSend = state.typed.isNotBlank(),
                    attachEnabled = ai != null && attachmentNames.size < 3 && !attachmentLoading,
                    onSend = ::submit, onStop = { work?.cancel() },
                    onPhoto = onPhoto, onFile = onFile
                )
            }
        }
    }
    selected?.let { src ->
        SopNavSourceReader(src, ai, hindi, onClose = { selected = null })
    }
}

/** Extracted text page reader plus a separately labelled, explicitly downloaded original PDF. */
@Composable
fun SopNavSourceReader(src: SopNavSource, ai: ArogyaVisitAi?, hindi: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var page by remember(src) { mutableIntStateOf(src.page ?: 1) }
    var availablePages by remember(src) { mutableStateOf<List<Int>>(emptyList()) }
    var sourceSha256 by remember(src) { mutableStateOf("") }
    var text by remember(src, page) { mutableStateOf("") }
    var loading by remember(src, page) { mutableStateOf(true) }
    var pdfFile by remember(src) { mutableStateOf<java.io.File?>(null) }
    var pdfPage by remember(src) { mutableIntStateOf(((src.page ?: 1) - 1).coerceAtLeast(0)) }
    var pdfOffset by remember(src) { mutableIntStateOf(0) }
    var pdfImage by remember(src) { mutableStateOf<Bitmap?>(null) }
    var pdfTotal by remember(src) { mutableIntStateOf(0) }
    var pdfBusy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var pdfNote by remember(src) { mutableStateOf("") }
    var webFetch by remember(src) { mutableStateOf<String?>(null) }
    fun tr(en: String, hi: String) = if (hindi) hi else en
    // 24 Nov 2026 (project owner: the PDF did not open): a copy already on the phone can be used, fully offline.
    val pickPdf = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            pdfBusy = true; error = ""
            try {
                val (file, exact) = SopNavPdfCache.importLocal(ctx, src.url, uri, sourceSha256)
                pdfFile = file
                pdfNote = if (exact) tr("✓ The same PDF the guide was built from — saved on this phone, works offline.", "✓ वही PDF जिससे गाइड बनी — फ़ोन में सेव, बिना इंटरनेट चलेगी।")
                    else tr("⚠ This PDF is not the exact version the guide was built from, so the page number may differ.", "⚠ यह PDF गाइड वाला सटीक संस्करण नहीं है, इसलिए पन्ना संख्या अलग हो सकती है।")
            } catch (e: CancellationException) { throw e } catch (e: Exception) { error = e.message ?: tr("Could not open this file.", "यह फ़ाइल नहीं खुली।") }
            finally { pdfBusy = false }
        }
    }
    LaunchedEffect(src) {
        availablePages = runCatching { ai?.sopIndexedPages(src.docId).orEmpty() }.getOrDefault(emptyList())
        sourceSha256 = runCatching { ai?.sopSourceSha256(src.docId).orEmpty() }.getOrDefault("")
        pdfFile = runCatching { SopNavPdfCache.validatedCached(ctx, src.url, sourceSha256) }.getOrNull()
        // A copy added earlier from the phone (a different edition) opens straight away too, labelled.
        if (pdfFile == null) runCatching { SopNavPdfCache.otherCopy(ctx, src.url) }.getOrNull()?.let { f -> pdfFile = f
            pdfNote = tr("⚠ This PDF is not the exact version the guide was built from, so the page number may differ.", "⚠ यह PDF गाइड वाला सटीक संस्करण नहीं है, इसलिए पन्ना संख्या अलग हो सकती है।") }
        // 21 Nov 2026: open the PDF at the passage's page. The knowledge base records the PDF page each passage
        // was extracted from; a page match saved earlier on this phone takes precedence.
        val confirmed = SopNavPdfCache.confirmedPage(ctx, src.url, sourceSha256, src.page)
        if (confirmed != null && src.page != null) pdfOffset = confirmed - (src.page - 1)
        pdfPage = (page - 1 + pdfOffset).coerceAtLeast(0)
    }
    // Moving between indexed pages moves the PDF with them (same offset as the starting page).
    LaunchedEffect(page) { pdfPage = (page - 1 + pdfOffset).coerceAtLeast(0) }
    LaunchedEffect(src, page) {
        loading = true
        text = runCatching { ai?.sopPageText(src.docId, page).orEmpty() }.getOrDefault("")
        loading = false
    }
    LaunchedEffect(pdfFile, pdfPage) {
        // Do not recycle a Bitmap while Compose may still be drawing it.
        pdfImage = null
        val file = pdfFile ?: return@LaunchedEffect
        pdfBusy = true
        try {
            val (bitmap, count) = SopNavPdfCache.render(file, pdfPage)
            pdfImage = bitmap; pdfTotal = count
        } catch (e: Exception) { error = e.message ?: "PDF could not be opened" }
        finally { pdfBusy = false }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(12.dp), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onClose) { Text("✕") }
                    Text(src.title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                }
                val position = availablePages.indexOf(page)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { if (position > 0) page = availablePages[position - 1] }, enabled = !loading && position > 0) { Text("◀") }
                    Text(if (src.page != null) tr("Page $page", "पन्ना $page") else tr("Passage", "अंश"),
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { if (position >= 0 && position + 1 < availablePages.size) page = availablePages[position + 1] },
                        enabled = !loading && position >= 0 && position + 1 < availablePages.size) { Text("▶") }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (src.url.startsWith("https://")) {
                        if (pdfFile == null) {
                            Button(enabled = !pdfBusy, modifier = Modifier.fillMaxWidth(), onClick = {
                                pdfBusy = true; error = ""
                                scope.launch {
                                    // 24 Nov 2026: a slow or blocked government site used to leave the button grey with no message.
                                    try {
                                        val (f, exact) = kotlinx.coroutines.withTimeout(90_000) { SopNavPdfCache.downloadDetailed(ctx, src.url, sourceSha256) }
                                        pdfFile = f
                                        if (!exact) pdfNote = tr("⚠ The website now has a newer edition of this PDF, so the page number may differ from the guide's.",
                                            "⚠ वेबसाइट पर अब इस PDF का नया संस्करण है, इसलिए पन्ना संख्या गाइड से अलग हो सकती है।")
                                    }
                                    catch (e: SopNavPdfCache.WebPageNotPdf) {
                                        // 28 Nov 2026 (owner: "I should see the actual PDF inside the app"): the site wants a browser (consent or bot
                                        // check), so the page is opened in the app's own browser view below; its download is saved and shown here.
                                        webFetch = src.url
                                        error = tr("The website needs its own page first. It is opening below inside the app; if it asks you to tap or confirm, do it — the PDF then opens here.",
                                            "वेबसाइट पहले अपना पन्ना खोलती है। वह नीचे ऐप के अंदर खुल रहा है; अगर टैप या पुष्टि माँगे तो करें — फिर PDF यहीं खुलेगी।") }
                                    catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                                        error = tr("The guide's website did not send the PDF within 90 seconds. Try again on Wi-Fi, or use a copy saved on this phone.",
                                            "गाइड की वेबसाइट ने 90 सेकंड में PDF नहीं भेजी। Wi-Fi पर फिर कोशिश करें, या फ़ोन में सेव कॉपी चुनें।") }
                                    catch (e: CancellationException) { throw e }
                                    catch (e: Exception) {
                                        error = tr("The original PDF could not be downloaded", "मूल PDF डाउनलोड नहीं हुई") + " (" + (e.message ?: e.javaClass.simpleName).take(120) + "). " +
                                            tr("Check the internet, or use a copy saved on this phone.", "इंटरनेट जाँचें, या फ़ोन में सेव कॉपी चुनें।") }
                                    finally { pdfBusy = false }
                                }
                            }) { Text(if (pdfBusy) tr("Downloading the original PDF…", "मूल PDF डाउनलोड हो रही है…") else tr("Open the original PDF at page ${pdfPage + 1}", "मूल PDF पन्ना ${pdfPage + 1} पर खोलें")) }
                            if (pdfBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            // 28 Nov 2026: the site's own page inside the app; a PDF it starts downloading is fetched with the
                            // same cookies and browser name, saved like any other copy and shown in the app.
                            webFetch?.let { startUrl ->
                                androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.fillMaxWidth().height(360.dp), factory = { c ->
                                    android.webkit.WebView(c).apply {
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        webViewClient = android.webkit.WebViewClient()
                                        setDownloadListener { dlUrl, ua, _, mime, _ ->
                                            if (!dlUrl.startsWith("https://")) return@setDownloadListener
                                            val cookie = android.webkit.CookieManager.getInstance().getCookie(dlUrl)
                                            scope.launch {
                                                pdfBusy = true
                                                try {
                                                    val (f, exact) = SopNavPdfCache.downloadDetailed(ctx, dlUrl, sourceSha256, cookie, ua, triedLink = true)
                                                    val dest = if (dlUrl.substringBefore('#') == src.url.substringBefore('#')) f
                                                        else SopNavPdfCache.importFile(ctx, src.url, f, sourceSha256).first
                                                    pdfFile = dest; webFetch = null; error = ""
                                                    if (!exact) pdfNote = tr("⚠ The website now has a newer edition of this PDF, so the page number may differ from the guide's.",
                                                        "⚠ वेबसाइट पर अब इस PDF का नया संस्करण है, इसलिए पन्ना संख्या गाइड से अलग हो सकती है।")
                                                } catch (e: CancellationException) { throw e } catch (e: Exception) {
                                                    error = tr("The PDF could not be saved from the website: ", "वेबसाइट से PDF सेव नहीं हुई: ") + (e.message ?: e.javaClass.simpleName).take(120)
                                                } finally { pdfBusy = false }
                                            }
                                        }
                                        loadUrl(startUrl.substringBefore('#'))
                                    }
                                })
                                TextButton(onClick = { webFetch = null; ArogyaSpeakers.stopAll(); ArogyaOpenLink.open(ctx, src.url + "#page=" + (pdfPage + 1), hindi) }) {
                                    Text(tr("Open in Chrome instead", "इसके बजाय Chrome में खोलें")) }
                            }
                            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(enabled = !pdfBusy, modifier = Modifier.fillMaxWidth(), onClick = { pickPdf.launch(arrayOf("application/pdf")) }) {
                                Text(tr("📂 Use a copy saved on this phone", "📂 फ़ोन में सेव कॉपी चुनें")) }
                        }
                        else {
                            if (pdfNote.isNotBlank()) Text(pdfNote, style = MaterialTheme.typography.labelMedium)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { pdfPage = (pdfPage - 1).coerceAtLeast(0) }, enabled = pdfPage > 0) { Text("◀") }
                                Text(tr("PDF page ${pdfPage + 1} of $pdfTotal", "PDF पन्ना ${pdfPage + 1} / $pdfTotal"), modifier = Modifier.weight(1f))
                                TextButton(onClick = { pdfPage = (pdfPage + 1).coerceAtMost((pdfTotal - 1).coerceAtLeast(0)) }, enabled = pdfTotal > pdfPage + 1) { Text("▶") }
                            }
                            pdfImage?.let { Image(it.asImageBitmap(), contentDescription = "PDF page ${pdfPage + 1}", modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                    // 28 Nov 2026 (owner: the page text appeared twice): a sentence the index repeats is shown once.
                    val body = sopDropRepeatedSentences(sopPassageDisplay(text.ifBlank { if (src.page == null || page == src.page) src.passage else "" }, src.heading))
                    if (body.isBlank()) {
                        Text(tr("No text is indexed for this page.", "इस पन्ने का पाठ उपलब्ध नहीं है।"))
                    } else {
                        // 28 Nov 2026 (phone test: the yellow highlight of the cited passage was gone): the page text is shown with
                        // repeated sentences removed and line breaks joined, so the passage is searched in the same form.
                        val span = if (src.page == null || src.page == page) SopRagProvenance.rawSpan(body, sopDropRepeatedSentences(sopPassageDisplay(src.highlight.ifBlank { src.passage }, src.heading)))
                            ?: SopRagProvenance.rawSpan(body, sopDropRepeatedSentences(sopPassageDisplay(src.passage, src.heading)).take(160).substringBeforeLast(' '))
                            ?: SopRagProvenance.rawSpan(body, sopPassageDisplay(src.highlight.ifBlank { src.passage }, src.heading)) else null
                        if (span != null) {
                            val start = span.first
                            val end = span.last + 1
                            val color = MaterialTheme.colorScheme.tertiaryContainer
                            Text(buildAnnotatedString {
                                append(body.substring(0, start))
                                withStyle(SpanStyle(background = color)) { append(body.substring(start, end)) }
                                append(body.substring(end))
                            })
                        } else Text(body)
                    }
                    Text(tr("Text from the guideline index. The PDF shows the original page.", "यह गाइड इंडेक्स का पाठ है। मूल पन्ना PDF में है।"),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (src.url.startsWith("https://")) TextButton(onClick = { ArogyaSpeakers.stopAll(); ArogyaOpenLink.open(ctx, src.url + "#page=" + (pdfPage + 1), hindi) }) {
                        Text(tr("Open in browser", "ब्राउज़र में खोलें"))
                    }
                    if (pdfBusy && pdfFile != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error.isNotBlank() && pdfFile != null) Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

/** Example questions shown last (process lifetime only), so the next screen shows different ones. */
private object SopSampleMemory { var last: Set<Int> = emptySet() }

/** Joins a follow-up to the first question of the chat; the engine sees both, the screen shows only the new part. */
internal const val SOP_FOLLOW_UP_MARK = "\nFollow-up question: "
internal fun sopShownQuestion(statement: String) = statement.substringAfterLast(SOP_FOLLOW_UP_MARK)
/** Structural check only (word count): under four words is too little to pick the right patient group. */
internal fun sopTooShort(words: String) = words.trim().split(Regex("\\s+")).count { it.any(Char::isLetterOrDigit) } < 4

/** One earlier question of this chat with its summary, collapsed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SopEarlierExchange(question: String, results: SopNavResults, hindi: Boolean) {
    var open by remember { mutableStateOf(false) }
    OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(question, fontWeight = FontWeight.SemiBold, maxLines = if (open) 6 else 1)
            Text(sopSummaryText(results.answer), style = MaterialTheme.typography.bodySmall, maxLines = if (open) 40 else 2,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(if (open) (if (hindi) "कम दिखाएँ" else "Show less") else (if (hindi) "पिछला जवाब · खोलें" else "Earlier answer · tap to open"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/** Before searching a very short question: who is it for? Patient groups decide which guideline part applies. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SopWhoIsItFor(question: String, hindi: Boolean, enabled: Boolean, onPick: (String) -> Unit, onAnyway: () -> Unit, onDismiss: () -> Unit) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    val groups = listOf(
        t("pregnant woman", "गर्भवती महिला"), t("mother after delivery", "डिलीवरी के बाद माँ"), t("newborn (0–28 days)", "नवजात (0–28 दिन)"),
        t("child under 5 years", "5 साल से छोटा बच्चा"), t("adolescent", "किशोर/किशोरी"), t("adult", "वयस्क"), t("ASHA work / register", "आशा का काम / रजिस्टर"))
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("“$question” — who is it for?", "“$question” — यह किसके लिए है?"), fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { Text("✕") }
            }
            Text(t("The guideline is different for each group. Tap one, or add details (age, since when) in the box.",
                "हर समूह के लिए गाइड अलग है। एक चुनें, या बॉक्स में और बताएँ (उम्र, कब से)।"), style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                groups.forEach { g -> AssistChip(onClick = { onPick(g) }, enabled = enabled, label = { Text(g) }) }
            }
            TextButton(onClick = onAnyway, enabled = enabled, contentPadding = PaddingValues(0.dp)) { Text(t("Search anyway", "फिर भी खोजें")) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
/** One past conversation, folded to its first question and time; open it to read every exchange in order (her question,
 *  her replies, the answer, the parts she asked for), and tap a guideline page to open it in the reader again. */
@Composable
private fun SopNotebookChatCard(chat: List<SopNotebook.Entry>, hindi: Boolean, onOpen: (SopNavSource) -> Unit, onContinue: ((String) -> Unit)? = null) {
    val first = chat.first()
    var open by remember(first.id) { mutableStateOf(false) }
    val t: (String, String) -> String = { en, hi -> if (hindi) hi else en }
    val fmt = remember { java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.ENGLISH) }
    OutlinedCard(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(fmt.format(java.util.Date(chat.last().id)) + (if (chat.size > 1) t(" · ${chat.size} questions", " · ${chat.size} सवाल") else ""),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(first.conversation, fontWeight = FontWeight.SemiBold, maxLines = if (open) Int.MAX_VALUE else 2)
            if (open) chat.forEachIndexed { n, e ->
                // Same question again = the answer after her reply to the app's question; otherwise a follow-up question.
                if (n > 0 && e.question == chat[n - 1].question) { HorizontalDivider(); Text(t("After her reply:", "उसके जवाब के बाद:"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                else if (n > 0 || e.question != e.conversation) { HorizontalDivider(); Text("❓ " + e.question.substringAfter("→ Follow-up: "), fontWeight = FontWeight.SemiBold) }
                e.replies.forEach { Text("↳ $it", style = MaterialTheme.typography.bodySmall) }
                Text(t("Answer", "जवाब"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                Text(e.answer, style = MaterialTheme.typography.bodyMedium)
                e.sections[SopRagAnswer.SECTION_DANGER]?.let { Text(t("⚠ Danger signs", "⚠ खतरे के लक्षण"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = Color(0xFFB3261E))
                    Text(it.ifBlank { t("Not in the guideline pages found.", "मिले गाइड पन्नों में नहीं है।") }, style = MaterialTheme.typography.bodyMedium) }
                e.sections[SopRagAnswer.SECTION_REFER]?.let { Text(t("🏥 When to go to ANM/PHC", "🏥 ANM/PHC कब जाएँ"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge, color = Color(0xFF8A5300))
                    Text(it.ifBlank { t("Not in the guideline pages found.", "मिले गाइड पन्नों में नहीं है।") }, style = MaterialTheme.typography.bodyMedium) }
                if (e.pages.isNotEmpty()) e.pages.forEachIndexed { i, p ->
                    TextButton(onClick = { onOpen(p) }, contentPadding = PaddingValues(0.dp)) {
                        Text("[${i + 1}] 📄 " + p.title.take(50) + (p.page?.let { " · p. $it" } ?: ""), style = MaterialTheme.typography.labelSmall) }
                } else if (e.sources.isNotEmpty()) Text(e.sources.joinToString("\n"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                SopEngineBadge(e.by, hindi)
                if (e.rating.isNotBlank()) Text((if (e.rating == "up") t("👍 Helpful", "👍 काम का") else t("👎 Not helpful", "👎 काम का नहीं")) +
                    (if (e.ratingNote.isNotBlank()) ": " + e.ratingNote else ""), style = MaterialTheme.typography.labelMedium)
            }
            if (open && onContinue != null) OutlinedButton(onClick = { onContinue(first.conversation) }, modifier = Modifier.fillMaxWidth()) {
                Text(t("💬 Ask a follow-up on this", "💬 इसी पर आगे पूछें")) }
        }
    }
}


/** The page text with sentences the index repeated (headings, overlapping chunks) kept once, in their first place. */
internal fun sopDropRepeatedSentences(text: String): String {
    val seen = HashSet<String>()
    val out = StringBuilder()
    for (part in Regex("(?<=[.!?।])\\s+|\\n+").split(text)) {
        val key = part.lowercase().replace(Regex("\\s+"), " ").trim()
        if (key.isEmpty()) continue
        if (key.length >= 25 && !seen.add(key)) continue
        if (out.isNotEmpty()) out.append(' ')
        out.append(part.trim())
    }
    return out.toString()
}
