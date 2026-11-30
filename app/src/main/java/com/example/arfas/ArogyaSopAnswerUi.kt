package com.example.arfas

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Ask SOP results (canvas screens A–G, updated for V4 on 21 Nov 2026): an AI summary clearly labelled "not verified",
 * then the official guideline passages it was written from, grouped by concern, highlighted, numbered like the summary,
 * one card per page, with the full page and PDF one tap away. No internal ids, scores or model terms on screen.
 */
fun LazyListScope.sopResultItems(
    results: SopNavResults,
    hindi: Boolean,
    onOpen: (SopNavSource, String) -> Unit,
    onEdit: () -> Unit,
    onQuick: (String) -> Unit,
    onRetry: () -> Unit,
    extras: SopAnswerExtras? = null,
    onFollowUp: (() -> Unit)? = null,
    onReply: (String) -> Unit = onQuick,
    onCorrect: ((String) -> Unit)? = null
) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    val status = results.status
    // What was searched for, editable (transparency; it does not prove the question was understood).
    // Screen 7: what was understood, correctable. A correction is added to the conversation and the search runs again.
    if (results.interpretation.isNotEmpty() && status != "out_of_scope") item(key = "interp") {
        var editing by remember(results) { mutableStateOf<String?>(null) }
        val current = editing
        var full by remember(results) { mutableStateOf(false) }
        // One short line (21 Nov 2026 UI review): tap the text to see it all, ✏️ to correct it.
        if (current == null) Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
          Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("🔎 " + t("Searched for: ", "खोजा गया: ") + results.interpretation.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall, maxLines = if (full) 6 else 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable { full = !full })
            TextButton(onClick = { if (onCorrect != null) editing = results.interpretation.joinToString("; ") else onEdit() }) { Text("✏️ " + t("Change", "बदलें")) }
          }
        }
        else Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedTextField(value = current, onValueChange = { editing = it.take(300) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(t("What do you mean? Correct it", "आपका मतलब क्या है? सुधारें")) }, maxLines = 3)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onCorrect?.invoke(current.trim()); editing = null }, enabled = current.isNotBlank()) { Text(t("Search again", "फिर से खोजें")) }
                TextButton(onClick = { editing = null }) { Text(t("Cancel", "रद्द करें")) }
            }
        }
    }
    when (status) {
        "out_of_scope" -> item(key = "oos") { SopNotice(t("This does not look like a health or ASHA-work question, so the guidelines were not searched. Rephrase it if it is a health question.",
            "यह स्वास्थ्य या आशा के काम का सवाल नहीं लगता, इसलिए गाइड में खोज नहीं की गई। स्वास्थ्य का सवाल हो तो दोबारा लिखें।")) }
        "insufficient" -> item(key = "none") { SopInsufficientCard(hindi, hasResults = results.cards.isNotEmpty(), onEdit = onEdit) }
        "conflict" -> item(key = "conflict") { SopConflictCard(results.conflict, sopCitedSources(results), hindi, onOpen) }
        // Screen 3: the one question comes first; the answer below covers each case until she replies.
        "clarify" -> if (results.followUp.isNotBlank()) item(key = "followup") {
            SopClarifyCard(results.followUp, results.followUpChoices, hindi, onReply, onQuick)
        }
        "fact_review" -> item(key = "facts") { SopNotice(t("The details given may describe different people or conflict. Use New and describe one patient.",
            "बताई गई बातें अलग मरीज़ों की या आपस में अलग लग रही हैं। नया चुनें और एक मरीज़ के बारे में बताएँ।"), warning = true) }
        "deadline" -> item(key = "slow") {
            SopNotice(t("This took too long on the phone, so no answer was prepared. The pages found are listed below as search results.",
                "फ़ोन पर बहुत समय लगा, इसलिए जवाब तैयार नहीं हुआ। मिले पन्ने नीचे खोज परिणाम के रूप में हैं।"), warning = true)
            TextButton(onClick = onRetry) { Text(t("Try again", "फिर से कोशिश करें")) }
        }
        "sources", "search_limited", "answer_limited" -> item(key = "src") { SopNotice(t("A reliable answer could not be prepared. The pages below are search results: read them yourself and confirm with your ANM/PHC.",
            "भरोसेमंद जवाब तैयार नहीं हो सका। नीचे के पन्ने खोज परिणाम हैं: इन्हें खुद पढ़ें और ANM/PHC से पुष्टि करें।"), warning = true) }
        else -> {}
    }
    if (results.answer.isNotBlank()) item(key = "answer") {
        val askedInHindi = sopShownQuestion(results.original).any { it in '\u0900'..'\u097F' }
        if (status == "clarify") Text(t("Until you answer, the guidelines for each case:", "आपके जवाब तक, हर स्थिति के लिए गाइड:"),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        SopAnswerCard(results.answer, hindi, sopCitedSources(results), onOpen, extras, results.answeredBy, autoHindi = askedInHindi, action = results.action)
    }
    // Screen 2: supported guidance first, then the concern that is still open and one question about it.
    if (status == "partial_clarify" && results.followUp.isNotBlank()) item(key = "partial_q") {
        SopClarifyCard(results.followUp, emptyList(), hindi, onReply, onQuick, unresolved = results.uncovered)
    }
    if (onFollowUp != null && results.answer.isNotBlank() && status !in setOf("clarify", "partial_clarify")) item(key = "ask_more") {
        OutlinedButton(onClick = onFollowUp, modifier = Modifier.fillMaxWidth()) { Text(t("💬 Ask a follow-up about this", "💬 इसी पर आगे पूछें")) }
    }
    if (results.cards.isNotEmpty()) {
        // 21 Nov 2026: the passages the answer actually used come first; passages that were searched but not used are
        // folded under one line instead of looking like part of the answer.
        val usedNumbers = if (results.answer.isNotBlank()) SopRagDecision.cited(results.answer).toSet() else emptySet()
        val merged = sopMergedCards(results.cards)
        val usedCards = if (usedNumbers.isEmpty()) merged else merged.filter { c -> c.citations.any { it in usedNumbers } }
        val otherCards = merged - usedCards.toSet()
        if (results.answer.isNotBlank()) item(key = "cited") {
            // 23 Nov 2026 (project owner): with an answer, the guideline text behind it sits under one button, so the screen
            // stays clean; the [n] numbers in the answer still open each page.
            SopCitedToggle(usedCards, hindi, onOpen)
        } else {
            item(key = "lead") {
                Text(t("Search results · not a verified answer", "खोज परिणाम · पुष्टि किया हुआ जवाब नहीं"), fontWeight = FontWeight.Bold)
                if (status != "insufficient") Text(t("Read these pages yourself and confirm with your ANM/PHC.", "इन पन्नों को खुद पढ़ें और ANM/PHC से पुष्टि करें।"), style = MaterialTheme.typography.bodySmall)
            }
            usedCards.groupBy { it.concern }.entries.forEachIndexed { gi, (concern, cards) ->
                if (concern.isNotBlank()) item(key = "concern_$gi") { Text(concern.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) }
                cards.forEachIndexed { ci, card -> item(key = "card_${gi}_$ci") { SopEvidenceCardView(card, hindi, onOpen) } }
            }
        }
        if (otherCards.isNotEmpty()) item(key = "unused") {
            var open by remember(results) { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { open = !open }, contentPadding = PaddingValues(0.dp)) {
                    Text((if (open) "▾ " else "▸ ") + t("Also searched, not used in the answer (${otherCards.size})", "खोजे गए पर जवाब में इस्तेमाल नहीं (${otherCards.size})"))
                }
                if (open) otherCards.forEach { SopEvidenceCardView(it, hindi, onOpen) }
            }
        }
    }
    if (results.uncovered.isNotEmpty() && results.cards.isNotEmpty() && status != "partial_clarify") item(key = "gaps") {
        SopNotice(t("No separate guideline passage was found for: ", "इसके लिए अलग गाइड अंश नहीं मिला: ") + results.uncovered.joinToString("; ") +
            t(". The summary may not cover it: ask about it separately or check with your ANM.", "। सारांश में यह छूट सकता है: इसके बारे में अलग से पूछें या ANM से पूछें।"))
    }
    if (results.clarificationLimitReached) item(key = "limit") {
        SopNotice(t("Which guideline applies could not be settled from your answers. Read the pages below and confirm with your ANM/PHC before acting.",
            "आपके जवाबों से तय नहीं हो सका कि कौन सा निर्देश लागू है। नीचे के पन्ने पढ़ें और काम से पहले ANM/PHC से पुष्टि करें।"))
    }
    // Other source pages, deduplicated: pages already shown as passage cards above are not listed again.
    val shownPages = results.cards.map { it.source.docId to it.source.page }.toSet()
    val flat = results.groups.flatMap { it.passages }.distinctBy { it.docId to it.chunkId }.filter { (it.docId to it.page) !in shownPages }
    if (flat.isNotEmpty() && status != "out_of_scope") {
        val pages = SopRagPages.cards(flat) { s -> flat.indexOf(s) + 1 }
        item(key = "pages_head") {
            Text(if (results.cards.isEmpty()) t("Search results · not a verified answer", "खोज परिणाम · पुष्टि किया हुआ जवाब नहीं")
                 else t("Other pages found (${pages.size})", "मिले दूसरे पन्ने (${pages.size})"), style = MaterialTheme.typography.labelLarge)
        }
        pages.forEachIndexed { i, pg -> item(key = "page_$i") {
            OutlinedCard(onClick = { onOpen(pg.first, "") }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(pg.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                    Text(t("Page ", "पन्ना ") + (pg.page?.toString() ?: "?"), style = MaterialTheme.typography.labelMedium)
                    Text(pg.text.take(160) + if (pg.text.length > 160) "…" else "", style = MaterialTheme.typography.bodySmall, maxLines = 3)
                }
            }
        } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SopNotice(text: String, warning: Boolean = false) {
    Card(colors = CardDefaults.cardColors(containerColor = if (warning) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant)) {
        Text(text, Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

/** One guideline passage (exact text, highlighted, numbered like the summary), its section, source and page; full page and PDF on tap. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SopEvidenceCardView(card: SopEvidenceCard, hindi: Boolean, onOpen: (SopNavSource, String) -> Unit) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    OutlinedCard(onClick = { onOpen(card.source, card.text) }, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (!card.contextResolved) Text(t("Read this with its full section: the lines it depends on could not be confirmed.",
                "इसे पूरे भाग के साथ पढ़ें: जिन पंक्तियों पर यह निर्भर है, उनकी पुष्टि नहीं हो सकी।"),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
            // The index's section line is not shown: on some pages it is carried over from an earlier section (21 Nov 2026 review).
            val full = remember(card.text) { sopPassageDisplay(card.text, card.source.heading) }
            if (card.before.isNotBlank()) Text(card.before.replace(Regex("\\s+"), " ").trim(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            var expanded by remember(card.source.chunkId) { mutableStateOf(false) }
            val shown = if (expanded || full.length <= PREVIEW_CHARS) full else full.take(PREVIEW_CHARS).substringBeforeLast(' ') + " …"
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (card.citations.isNotEmpty()) Text(card.citations.joinToString(", ", "[", "]"), fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                Text(shown, style = MaterialTheme.typography.bodyMedium)
            }
            if (card.after.isNotBlank()) Text(card.after.replace(Regex("\\s+"), " ").trim(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (full.length > PREVIEW_CHARS) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                Text(if (expanded) t("Show less", "कम दिखाएँ") else t("Show more", "और दिखाएँ"))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                // 24 Nov 2026 (gap F11): who issued it and when, where the guide records it.
                Text(listOf(card.source.title, card.source.authority.trim(), Regex("(19|20)\\d{2}").find(card.source.publicationDate)?.value.orEmpty())
                    .filter { it.isNotBlank() }.distinct().joinToString(" · ") + " · " + t("page ", "पन्ना ") + (card.source.page?.toString() ?: "?"),
                    style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f), maxLines = 2)
                Text(t("Open page", "पन्ना खोलें"), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** Screen 3 / Screen 2: one question, answer choices taken from the guideline passages (tap sends), "Not known", or type below. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SopClarifyCard(question: String, choices: List<String>, hindi: Boolean, onReply: (String) -> Unit, onQuick: (String) -> Unit,
                   unresolved: List<String> = emptyList()) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (unresolved.isNotEmpty()) {
                Text(t("Not answered yet: ", "अभी जवाब नहीं: ") + unresolved.joinToString("; "), fontWeight = FontWeight.Bold)
                Text(t("No guideline passage was found for this.", "इसके लिए गाइड का अंश नहीं मिला।"), style = MaterialTheme.typography.bodySmall)
            } else {
                Text(t("One more detail needed", "एक जानकारी और चाहिए"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                Text(t("Please tell me this so the right guideline can be chosen.", "सही दिशानिर्देश चुनने के लिए कृपया यह बताएं।"), style = MaterialTheme.typography.bodySmall)
            }
            Text(question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                choices.forEach { c -> FilterChip(selected = false, onClick = { onReply(c) }, label = { Text(c, style = MaterialTheme.typography.bodyLarge) },
                    modifier = Modifier.heightIn(min = 48.dp)) }
                // "Not known" in the language of the question, so the reply matches the conversation.
                val unknown = when { question.any { it in '\u0900'..'\u097F' } -> "पता नहीं"; SopRagLanguage.hint(question).contains("Roman Hindi") -> "Pata nahi"; else -> "Not known" }
                FilterChip(selected = false, onClick = { onReply(unknown) }, label = { Text(unknown, style = MaterialTheme.typography.bodyLarge) },
                    modifier = Modifier.heightIn(min = 48.dp))
            }
            Text(t("Or type your answer below and send.", "या नीचे जवाब लिखकर भेजें।"), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Screen 4: official passages disagree for the same kind of patient; both are shown, none is picked. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SopConflictCard(numbers: List<Int>, sources: Map<Int, SopNavSource>, hindi: Boolean, onOpen: (SopNavSource, String) -> Unit) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEDD5)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("The guidelines differ", "दिशानिर्देशों में अंतर मिला"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = Color(0xFF9A3412))
            Text(t("The available guidelines do not give one clear instruction. Both are shown; confirm with your ANM/PHC which one to follow.",
                "उपलब्ध दिशानिर्देशों से एक ही स्पष्ट निर्देश तय नहीं हो पा रहा है। दोनों दिखाए गए हैं; कौन सा मानना है, ANM/PHC से पुष्टि करें।"),
                style = MaterialTheme.typography.bodyMedium)
            numbers.mapNotNull { n -> sources[n]?.let { n to it } }.forEach { (n, src) ->
                OutlinedButton(onClick = { onOpen(src, src.passage) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text("[$n] " + src.title + " · " + t("page ", "पन्ना ") + (src.page?.toString() ?: "?"), maxLines = 2, modifier = Modifier.weight(1f))
                    Text(t("Open", "खोलें"))
                }
            }
        }
    }
}

/** Screen 5: no reliable guidance found; no generated advice. */
@Composable
fun SopInsufficientCard(hindi: Boolean, hasResults: Boolean, onEdit: () -> Unit) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(t("Not enough information found", "पर्याप्त जानकारी नहीं मिली"), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
            Text(t("ArogyaDoot could not find reliable guidance for this in the available guidelines. Ask your ANM or PHC.",
                "उपलब्ध दिशानिर्देशों में आरोग्यदूत को इसके लिए भरोसेमंद जानकारी नहीं मिली। अपनी ANM या PHC से पूछें।"), style = MaterialTheme.typography.bodyMedium)
            if (hasResults) Text(t("The closest pages found are below as search results.", "सबसे नज़दीकी मिले पन्ने नीचे खोज परिणाम के रूप में हैं।"), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onEdit, modifier = Modifier.heightIn(min = 48.dp)) { Text(t("Change the question", "सवाल बदलें")) }
        }
    }
}

/** Honest progress: elapsed time on this phone and what is happening; no invented stages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SopWorking(hindi: Boolean) {
    var seconds by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); seconds++ } }
    val stage = SopProgress.stage
    // 21 Nov 2026 UI review: clear steps with ticks and a timer, so she sees it is moving and not frozen.
    val names = if (hindi) listOf("सवाल समझ रहे हैं", "सही गाइड पन्ने खोज रहे हैं", "जवाब लिख रहे हैं") else listOf("Understanding your question", "Finding the right guideline pages", "Writing the answer")
    val current = when (stage) { SopProgress.PREPARING -> -1; 3 -> 2; 2 -> 1; else -> 0 }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (current == -1) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(SopProgress.label(SopProgress.PREPARING, hindi), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("${seconds}s", style = MaterialTheme.typography.labelMedium)
            }
            names.forEachIndexed { i, n ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        i < current -> Text("✓", color = Color(0xFF15803D), fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
                        i == current -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else -> Text("○", color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(16.dp))
                    }
                    Text(n, style = MaterialTheme.typography.bodyMedium, fontWeight = if (i == current) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (i > current) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                    if (i == current) Text("${seconds}s", style = MaterialTheme.typography.labelMedium)
                }
            }
            // 29 Nov 2026 (project owner): one problem at a time — each problem's answer is shown as soon as it is ready.
            val live = SopLive.work
            if (live != null && live.problems.size >= 2) live.problems.forEachIndexed { i, p ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (p.status) {
                        SopProblemAnswers.DONE -> Text("✓", color = Color(0xFF15803D), fontWeight = FontWeight.Bold, modifier = Modifier.width(16.dp))
                        SopProblemAnswers.WORKING -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        SopProblemAnswers.WAITING -> Text("○", color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(16.dp))
                        else -> Text("–", color = MaterialTheme.colorScheme.outline, modifier = Modifier.width(16.dp))
                    }
                    Text("${i + 1}. ${p.name}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                }
                if (p.status == SopProblemAnswers.DONE) Text(sopSummaryText(p.answer), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 24.dp))
                else if (p.status == SopProblemAnswers.NOT_FOUND) Text(if (hindi) "चुने गए गाइड पन्नों में इसका जवाब नहीं मिला।" else "Not found in the guideline pages chosen for it.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 24.dp))
            }
            if (seconds > 60) Text(if (hindi) "फ़ोन पर इसमें तीन मिनट तक लग सकते हैं।" else "On the phone this can take up to three minutes.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The same result view for places that are not a lazy list (the demo tour). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SopResultColumn(results: SopNavResults, hindi: Boolean, onOpen: (SopNavSource, String) -> Unit, onQuick: (String) -> Unit = {},
                    onReply: (String) -> Unit = onQuick, extras: SopAnswerExtras? = null, autoSection: String? = null) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (results.status) {
            "out_of_scope" -> SopNotice(t("Not a health or ASHA-work question; the guidelines were not searched.", "स्वास्थ्य या आशा के काम का सवाल नहीं लगता; गाइड में खोज नहीं की गई।"))
            "insufficient" -> SopInsufficientCard(hindi, results.cards.isNotEmpty(), onEdit = {})
            "conflict" -> SopConflictCard(results.conflict, sopCitedSources(results), hindi, onOpen)
            "clarify" -> if (results.followUp.isNotBlank()) SopClarifyCard(results.followUp, results.followUpChoices, hindi, onReply, onQuick)
            "deadline" -> SopNotice(t("This took too long on the phone; the pages found are search results.", "फ़ोन पर बहुत समय लगा; मिले पन्ने खोज परिणाम हैं।"), warning = true)
            "sources", "search_limited", "answer_limited" -> SopNotice(t("A reliable answer could not be prepared. The pages below are search results.", "भरोसेमंद जवाब तैयार नहीं हो सका। नीचे के पन्ने खोज परिणाम हैं।"), warning = true)
            else -> {}
        }
        if (results.interpretation.isNotEmpty() && results.status != "out_of_scope")
            Text("🔎 " + t("Searched for: ", "खोजा गया: ") + results.interpretation.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        // Demo (21 Nov 2026): the same answer card as Ask SOP, with its buttons when the app's AI is available.
        if (results.answer.isNotBlank()) SopAnswerCard(results.answer, hindi, sopCitedSources(results), onOpen, extras, results.answeredBy,
            autoHindi = sopShownQuestion(results.original).any { it in '\u0900'..'\u097F' }, autoSection = autoSection, action = results.action)
        // 23 Nov 2026 (project owner): the same collapsible guideline text as Ask SOP when there is an answer.
        if (results.cards.isNotEmpty() && results.answer.isNotBlank()) SopCitedToggle(sopMergedCards(results.cards), hindi, onOpen)
        else if (results.cards.isNotEmpty()) {
            Text(t("Search results · not a verified answer", "खोज परिणाम · पुष्टि किया हुआ जवाब नहीं"), fontWeight = FontWeight.Bold)
            sopMergedCards(results.cards).groupBy { it.concern }.forEach { (concern, cards) ->
                if (concern.isNotBlank()) Text(concern.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                cards.forEach { SopEvidenceCardView(it, hindi, onOpen) }
            }
        }
        if (results.uncovered.isNotEmpty() && results.cards.isNotEmpty())
            SopNotice(t("No separate guideline passage was found for: ", "इसके लिए अलग गाइड अंश नहीं मिला: ") + results.uncovered.joinToString("; "))
        if (results.status == "partial_clarify" && results.followUp.isNotBlank()) SopClarifyCard(results.followUp, emptyList(), hindi, onReply, onQuick, unresolved = results.uncovered)
        val flat = results.groups.flatMap { it.passages }.distinctBy { it.docId to it.chunkId }
        if (results.cards.isEmpty() && flat.isNotEmpty() && results.status != "out_of_scope") {
            Text(t("Search results · not a verified answer", "खोज परिणाम · पुष्टि किया हुआ जवाब नहीं"), style = MaterialTheme.typography.labelLarge)
            SopRagPages.cards(flat) { s -> flat.indexOf(s) + 1 }.forEach { pg ->
                OutlinedCard(onClick = { onOpen(pg.first, "") }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(10.dp)) {
                        Text(pg.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                        Text(t("Page ", "पन्ना ") + (pg.page?.toString() ?: "?"), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

/** Actions that need the app's AI (absent in the demo): translate the summary, ask the online model with the same passages. */
class SopAnswerExtras(
    val translate: suspend (String, Boolean) -> Pair<String?, String>,
    val checkOnline: suspend () -> Pair<String?, String>,
    /** "Explain to family" (21 Nov 2026: restored — it lived only in the older guide chat, which Ask SOP replaced). */
    val explainFamily: (suspend (answer: String, quote: String, hindi: Boolean) -> Pair<String, String>)? = null,
    /** Extra part on tap over the same passages: kind = SopRagAnswer.SECTION_DANGER / SECTION_REFER. */
    val section: (suspend (kind: String) -> Pair<String?, String>)? = null,
    /** 👍/👎 with an optional note, saved with this answer in Past answers (for review and grading). */
    val feedback: ((up: Boolean, note: String) -> Unit)? = null
)

/** Answer text size, chosen with A− / A+ and kept on this phone (21 Nov 2026 UI review: larger by default). */
object SopUiPrefs {
    private val SCALES = listOf(1.0f, 1.15f, 1.3f, 1.5f)
    var scale by mutableFloatStateOf(1.15f)
    private var loaded = false
    fun load(c: Context) { if (!loaded) { loaded = true; scale = runCatching { c.getSharedPreferences("sop_ui", Context.MODE_PRIVATE).getFloat("text_scale", 1.15f) }.getOrDefault(1.15f) } }
    fun canGrow() = scale < SCALES.last() - 0.01f
    fun canShrink() = scale > SCALES.first() + 0.01f
    fun step(c: Context, up: Boolean) {
        val i = SCALES.indexOfFirst { it >= scale - 0.01f }.coerceAtLeast(0)
        scale = SCALES[(i + if (up) 1 else -1).coerceIn(0, SCALES.lastIndex)]
        runCatching { c.getSharedPreferences("sop_ui", Context.MODE_PRIVATE).edit().putFloat("text_scale", scale).apply() }
    }
}

/** The guideline text behind an answer, folded under one button (23 Nov 2026, project owner: cleaner answer screen). */
@Composable
private fun SopCitedToggle(cards: List<SopEvidenceCard>, hindi: Boolean, onOpen: (SopNavSource, String) -> Unit) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    var open by remember(cards) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
            Text((if (open) "▾ " else "▸ ") + t("Guideline text used (${cards.size})", "गाइड का मूल पाठ (${cards.size})"))
        }
        if (open) cards.groupBy { it.concern }.forEach { (concern, group) ->
            if (concern.isNotBlank()) Text(concern.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            group.forEach { SopEvidenceCardView(it, hindi, onOpen) }
        }
    }
}

/** Text inside scaled by her chosen size. */
@Composable
fun SopScaledText(content: @Composable () -> Unit) {
    SopUiPrefs.load(LocalContext.current)
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * SopUiPrefs.scale)) { content() }
}

/** Small badge saying who wrote the answer: phone (offline) or online, with the model. */
@Composable
internal fun SopEngineBadge(answeredBy: String, hindi: Boolean) {
    if (answeredBy.isBlank()) return
    val online = answeredBy.endsWith("(online)")
    val model = (if (online) answeredBy.removeSuffix(" (online)").trim() else answeredBy.substringAfter("): ", "").trim())
        .replace(Regex("^Gemini (gemini-[\\w.-]+) via Firebase$"), "Gemini")
    val label = (if (online) (if (hindi) "🌐 ऑनलाइन" else "🌐 Online") else (if (hindi) "📱 इसी फ़ोन पर (ऑफ़लाइन)" else "📱 On this phone (offline)")) +
        (if (model.isNotBlank()) " · " + model.take(32) else "")
    Surface(shape = RoundedCornerShape(50), color = if (online) Color(0xFFE3EEFB) else Color(0xFFE6F4EA)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = if (online) Color(0xFF1E3A8A) else Color(0xFF14532D),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Gemma's answer, written on the phone from the numbered passages shown under it, laid out as headings, numbered
 *  steps and bullets, with each line's passage numbers as buttons that open that passage. Listen, copy, share,
 *  Hindi/English and an online check with the same passages. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SopAnswerCard(answer: String, hindi: Boolean, sources: Map<Int, SopNavSource>, onOpen: (SopNavSource, String) -> Unit,
                          extras: SopAnswerExtras? = null, answeredBy: String = "", autoHindi: Boolean = false, autoSection: String? = null,
                          action: String = "") {
    SopScaledText { SopAnswerCardBody(answer, hindi, sources, onOpen, extras, answeredBy, autoHindi, autoSection, action) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SopAnswerCardBody(answer: String, hindi: Boolean, sources: Map<Int, SopNavSource>, onOpen: (SopNavSource, String) -> Unit,
                          extras: SopAnswerExtras?, answeredBy: String, autoHindi: Boolean, autoSection: String? = null, action: String = "") {
    fun t(en: String, hi: String) = if (hindi) hi else en
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val original = remember(answer) { sopSummaryText(answer) }
    val answerIsHindi = remember(answer) { original.any { it in '\u0900'..'\u097F' } }
    var translated by remember(answer) { mutableStateOf<String?>(null) }
    var showTranslated by remember(answer) { mutableStateOf(false) }
    var translator by remember(answer) { mutableStateOf("") }
    var transBusy by remember(answer) { mutableStateOf(false) }
    var transNote by remember(answer) { mutableStateOf("") }
    var online by remember(answer) { mutableStateOf<String?>(null) }
    var onlineModel by remember(answer) { mutableStateOf("") }
    var onlineBusy by remember(answer) { mutableStateOf(false) }
    var onlineNote by remember(answer) { mutableStateOf("") }
    var family by remember(answer) { mutableStateOf<String?>(null) }
    var familyBy by remember(answer) { mutableStateOf("") }
    var familyBusy by remember(answer) { mutableStateOf(false) }
    var familyNote by remember(answer) { mutableStateOf("") }
    val parts = remember(answer) { mutableStateMapOf<String, String>() }      // kind -> cited lines ("" = not covered)
    val partBy = remember(answer) { mutableStateMapOf<String, String>() }
    var partBusy by remember(answer) { mutableStateOf("") }
    var partNote by remember(answer) { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var rated by remember(answer) { mutableStateOf<Boolean?>(null) }
    var rateNote by remember(answer) { mutableStateOf("") }
    var rateSaved by remember(answer) { mutableStateOf(false) }
    val text = if (showTranslated) translated ?: original else original
    val blocks = remember(text) { sopSummaryBlocks(text) }
    var expanded by remember(answer) { mutableStateOf(false) }
    val long = blocks.size > SUMMARY_PREVIEW_BLOCKS
    val tts = remember { mutableStateOf<TextToSpeech?>(null) }
    var speaking by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val key = Any()
        ArogyaSpeakers.register(key) { tts.value?.stop(); speaking = false }
        onDispose { ArogyaSpeakers.unregister(key); tts.value?.run { stop(); shutdown() } }
    }
    val plain = remember(blocks) { sopPlain(blocks) }
    suspend fun runTranslation(ex: SopAnswerExtras) {
        try {
            val (out, label) = ex.translate(original, !answerIsHindi)
            if (out != null) { translated = out; translator = label; showTranslated = true }
            else transNote = t("Translation could not be checked (a number was lost), so it is not shown.", "अनुवाद में कोई संख्या छूट गई, इसलिए नहीं दिखाया गया।")
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { transNote = t("Translation failed. Try again.", "अनुवाद नहीं हो सका। फिर से कोशिश करें।") }
        finally { transBusy = false }
    }
    // Asked in Hindi but the phone model answered in English (seen in real runs): the Hindi version is prepared
    // automatically and replaces the English one when ready (numbers checked); "Original" switches back.
    LaunchedEffect(answer) {
        if (autoHindi && !answerIsHindi && extras != null && translated == null && !transBusy) { transBusy = true; runTranslation(extras) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFFBF5)), border = BorderStroke(1.dp, Color(0xFFF1D7B0)),
        modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t("Answer", "जवाब"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                // Text size for her eyes (kept on this phone).
                TextButton(onClick = { SopUiPrefs.step(ctx, false) }, enabled = SopUiPrefs.canShrink(), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("A−") }
                TextButton(onClick = { SopUiPrefs.step(ctx, true) }, enabled = SopUiPrefs.canGrow(), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("A+", fontWeight = FontWeight.Bold) }
            }
            // 23 Nov 2026 (project owner): what to do now, first, as a coloured strip (from the answer's ACTION line).
            val strip = when (action) {
                SopRagAnswer.ACTION_REFER -> Triple(t("🚨 Refer today", "🚨 आज ही रेफ़र करें"), Color(0xFFB91C1C), Color(0xFFFEE2E2))
                SopRagAnswer.ACTION_ANM -> Triple(t("📞 Tell the ANM", "📞 ANM को बताएँ"), Color(0xFF92400E), Color(0xFFFEF3C7))
                SopRagAnswer.ACTION_HOME -> Triple(t("🏠 Care at home", "🏠 घर पर देखभाल"), Color(0xFF166534), Color(0xFFDCFCE7))
                else -> null
            }
            strip?.let { (label, fg, bg) ->
                Surface(color = bg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = fg,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
            // 28 Nov 2026 (owner: "UI is very cluttered"): who wrote it, from how many official pages, and the caution, in one line.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SopEngineBadge(answeredBy, hindi)
                Text(t("${sources.size} official page${if (sources.size == 1) "" else "s"} · AI draft, check before acting",
                    "${sources.size} सरकारी पन्ने · AI मसौदा, काम से पहले जाँचें"), style = MaterialTheme.typography.labelSmall, color = Color(0xFF6B4E16))
            }
            if (transBusy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(t("Translating… (on the phone this can take a minute)", "अनुवाद हो रहा है… (फ़ोन पर एक मिनट लग सकता है)"), style = MaterialTheme.typography.labelSmall)
            }
            if (transNote.isNotBlank()) Text(transNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            if (showTranslated) Text(t("Machine translation", "मशीन अनुवाद") + (if (translator.isNotBlank()) " · " + translator.substringBefore(":").take(40) else "") +
                t(" · numbers checked against the original", " · संख्याएँ मूल से मिलाई गईं"), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            val sections = remember(text) { sopSections(text) }
            // 28 Nov 2026: a red step means "refer today"; ordinary steps are never shown as an alarm.
            val refer = action == SopRagAnswer.ACTION_REFER
            if (sections.any { it.kind != SopSectionKind.OTHER }) SopSectionedSummary(sections, sources, onOpen, hindi, urgentAllowed = refer)
            else {
                SopSummaryBody(if (long && !expanded) blocks.take(SUMMARY_PREVIEW_BLOCKS) else blocks, sources, onOpen, hindi, lineTags = false, highlightUrgent = refer)
                if (long) TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) t("Show less", "कम दिखाएँ") else t("Show all steps", "सभी चरण दिखाएँ"))
                }
            }
            SopSourcesUsed(blocks, sources, onOpen, hindi)
            val sectionFn = extras?.section
            if (sectionFn != null) {
                // Asked only when tapped; one short call each over the same passages; the answer above never changes.
                fun runPart(kind: String) {
                    if (partBusy.isNotEmpty() || kind in parts) return
                    partBusy = kind; partNote = ""
                    scope.launch {
                        try {
                            val (lines, by) = sectionFn(kind)
                            if (lines == null) partNote = t("No reply from the AI. Try again.", "AI से जवाब नहीं मिला। फिर से कोशिश करें।")
                            else { parts[kind] = lines; partBy[kind] = by }
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { partNote = t("Could not prepare this part. Try again.", "यह हिस्सा नहीं बन सका। फिर से कोशिश करें।") }
                        finally { partBusy = "" }
                    }
                }
                // Demo only: this part is opened by itself once, as if she tapped it, so the audience sees it.
                LaunchedEffect(answer, autoSection) { autoSection?.let { delay(1500); runPart(it) } }
                // 28 Nov 2026 (owner: cluttered): the two extra parts side by side, short labels.
                val pending = listOf(SopRagAnswer.SECTION_DANGER to t("⚠ Danger signs", "⚠ खतरे के लक्षण"),
                    SopRagAnswer.SECTION_REFER to t("🏥 When to refer", "🏥 कब रेफ़र करें")).filter { it.first !in parts }
                if (pending.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    pending.forEach { (kind, label) ->
                        OutlinedButton(enabled = partBusy.isEmpty(), onClick = { runPart(kind) }, modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                if (partBusy.isNotEmpty()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(t("Reading the same guideline pages…", "उन्हीं गाइड पन्नों से तैयार हो रहा है…"), style = MaterialTheme.typography.labelSmall)
                }
                if (partNote.isNotBlank()) Text(partNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                listOf(SopRagAnswer.SECTION_DANGER, SopRagAnswer.SECTION_REFER).forEach { kind ->
                    val lines = parts[kind] ?: return@forEach
                    if (lines.isBlank()) Text(
                        if (kind == SopRagAnswer.SECTION_DANGER) t("No passage found clearly lists danger signs for this. Read the guideline text below, or ask your ANM.", "मिले किसी अंश में इसके खतरे के लक्षण साफ़ नहीं दिए हैं। नीचे गाइड का पाठ पढ़ें, या ANM से पूछें।")
                        else t("The guideline pages found do not say when to go to the ANM/PHC for this. If unsure, ask your ANM.", "मिले गाइड पन्नों में यह नहीं लिखा कि कब ANM/PHC जाएँ। संदेह हो तो ANM से पूछें।"),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else {
                        val kindUi = if (kind == SopRagAnswer.SECTION_DANGER) SopSectionKind.DANGER else SopSectionKind.REFER
                        SopSectionedSummary(listOf(SopSection(kindUi, sopSummaryBlocks(lines))), sources, onOpen, hindi)
                        partBy[kind]?.takeIf { it.isNotBlank() }?.let { Text(it.substringBefore(" ·").take(60), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
            HorizontalDivider(color = Color(0xFFF1D7B0))
            // 21 Nov 2026 UI review: three big actions she uses most; the rest under "More".
            val listen: () -> Unit = {
                val engine = tts.value
                val lang = if (plain.any { it in '\u0900'..'\u097F' }) java.util.Locale("hi", "IN") else java.util.Locale("en", "IN")
                if (speaking) { engine?.stop(); speaking = false }
                else if (engine != null) { speaking = ArogyaVoices.useOffline(ctx, engine, lang.language) && engine.speak(plain, TextToSpeech.QUEUE_FLUSH, ArogyaVoices.offlineParams(), "sop-answer") == TextToSpeech.SUCCESS }
                else tts.value = TextToSpeech(ctx) { ok ->
                    if (ok == TextToSpeech.SUCCESS) tts.value?.let { e -> speaking = ArogyaVoices.useOffline(ctx, e, lang.language) && e.speak(plain, TextToSpeech.QUEUE_FLUSH, ArogyaVoices.offlineParams(), "sop-answer") == TextToSpeech.SUCCESS }
                }
            }
            val share: () -> Unit = {
                val pages = sources.values.distinctBy { it.docId to it.page }.joinToString("\n") { "• " + it.title + (it.page?.let { p -> ", p. $p" } ?: "") }
                val body = t("AI summary (not verified):", "AI सारांश (पुष्टि नहीं):") + "\n" + plain + "\n\n" + t("Sources:", "स्रोत:") + "\n" + pages
                runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null)) }
            }
            val checkOnline: () -> Unit = {
                if (extras != null) { onlineBusy = true; onlineNote = ""
                    scope.launch {
                        try {
                            val (out, label) = extras.checkOnline()
                            if (out != null) { online = out; onlineModel = label }
                            else onlineNote = t("Online check not available: ", "ऑनलाइन जाँच नहीं हो सकी: ") + label
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { onlineNote = t("Online check failed. Try again.", "ऑनलाइन जाँच नहीं हो सकी। फिर से कोशिश करें।") }
                        finally { onlineBusy = false }
                    } }
            }
            val explain = extras?.explainFamily
            val explainFamily: () -> Unit = {
                if (explain != null) { familyBusy = true; familyNote = ""
                    scope.launch {
                        try {
                            val quote = sources.values.distinctBy { it.docId to it.chunkId }.joinToString("\n") { it.passage.take(600) }
                            val (txt, by) = explain(plain, quote, hindi)
                            family = txt; familyBy = by
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { familyNote = e.message ?: t("Could not make a simple explanation.", "आसान भाषा में नहीं बन सका।") }
                        finally { familyBusy = false }
                    } }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = listen, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(if (speaking) t("■ Stop", "■ रोकें") else t("🔊 Listen", "🔊 सुनें"), maxLines = 1) }
                if (extras != null) FilledTonalButton(enabled = !transBusy, onClick = {
                    if (translated != null) showTranslated = !showTranslated
                    else { transBusy = true; transNote = ""; scope.launch { runTranslation(extras) } }
                }, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(when { showTranslated -> t("↩ Original", "↩ मूल"); answerIsHindi -> "🔤 English"; else -> "🔤 हिंदी" }, maxLines = 1)
                }
                // 23 Nov 2026 (project owner): "Explain to family" is one of the three big actions; Share moves under ⋯.
                if (explain != null) FilledTonalButton(enabled = !familyBusy, onClick = explainFamily, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp)) { Text(t("👪 Family", "👪 परिवार"), maxLines = 1) }
                else FilledTonalButton(onClick = share, modifier = Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 6.dp)) {
                    Text(t("↗ Share", "↗ शेयर"), maxLines = 1) }
                Box {
                    OutlinedButton(onClick = { more = true }, modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 10.dp)) { Text("⋯") }
                    DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text(t("📋 Copy", "📋 कॉपी")) }, onClick = {
                            more = false
                            (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Ask SOP", plain))
                            Toast.makeText(ctx, t("Copied", "कॉपी हो गया"), Toast.LENGTH_SHORT).show()
                        })
                        if (extras != null && online == null && !answeredBy.endsWith("(online)")) DropdownMenuItem(enabled = !onlineBusy,
                            text = { Text(t("🌐 Check online", "🌐 ऑनलाइन जाँचें")) }, onClick = { more = false; checkOnline() })
                        if (explain != null) DropdownMenuItem(text = { Text(t("↗ Share", "↗ शेयर")) }, onClick = { more = false; share() })
                    }
                }
            }
            if (familyBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (familyNote.isNotBlank()) Text(familyNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            family?.let { f ->
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF7F1)), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(t("For the family (simple words)", "परिवार के लिए (आसान भाषा)"), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text(f, style = MaterialTheme.typography.bodyLarge)
                        if (familyBy.isNotBlank()) Text(familyBy, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (onlineBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (onlineNote.isNotBlank()) Text(onlineNote, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
            val fb = extras?.feedback
            if (fb != null) {
                if (rateSaved) Text(t("Thank you. Saved with this answer in Past answers (☰).", "धन्यवाद। यह पिछले जवाब (☰) में इस जवाब के साथ सहेजा गया।"),
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF14532D))
                else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("Was this helpful?", "क्या यह काम का था?"), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        FilterChip(selected = rated == true, onClick = { rated = true; fb(true, ""); rateSaved = true }, label = { Text("👍") })
                        Spacer(Modifier.width(6.dp))
                        FilterChip(selected = rated == false, onClick = { rated = false }, label = { Text("👎") })
                    }
                    if (rated == false) {
                        OutlinedTextField(value = rateNote, onValueChange = { rateNote = it.take(300) }, modifier = Modifier.fillMaxWidth(), maxLines = 3,
                            label = { Text(t("What was wrong? (optional, no names)", "क्या गलत था? (वैकल्पिक, नाम न लिखें)")) })
                        Button(onClick = { fb(false, rateNote.trim()); rateSaved = true }) { Text(t("Save", "सहेजें")) }
                    }
                }
            }
        }
    }
    online?.let { o ->
        val onlineBlocks = remember(o) { sopSummaryBlocks(sopSummaryText(o)) }
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F1FB)), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(t("Online AI check · ", "ऑनलाइन AI जाँच · ") + onlineModel + t(" · not verified", " · पुष्टि नहीं"),
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = Color(0xFF1E3A8A))
                Text(t("Written online from the same guideline passages. If it differs from the phone summary, follow the guideline text and ask your ANM.",
                    "उन्हीं गाइड अंशों से ऑनलाइन लिखा गया। फ़ोन के सारांश से अलग हो तो गाइड का पाठ मानें और ANM से पूछें।"),
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val onlineSections = remember(o) { sopSections(sopSummaryText(o)) }
                if (onlineSections.any { it.kind != SopSectionKind.OTHER }) SopSectionedSummary(onlineSections, sources, onOpen, hindi, urgentAllowed = false)
                else SopSummaryBody(onlineBlocks, sources, onOpen, hindi, highlightUrgent = false)
                // Same big actions as the main answer (21 Nov 2026): listen to or share the online check too.
                val onlinePlain = remember(onlineBlocks) { sopPlain(onlineBlocks) }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilledTonalButton(onClick = {
                        val lang = if (onlinePlain.any { it in '\u0900'..'\u097F' }) java.util.Locale("hi", "IN") else java.util.Locale("en", "IN")
                        val engine = tts.value
                        if (speaking) { engine?.stop(); speaking = false }
                        else if (engine != null) { speaking = ArogyaVoices.useOffline(ctx, engine, lang.language) && engine.speak(onlinePlain, TextToSpeech.QUEUE_FLUSH, ArogyaVoices.offlineParams(), "sop-online") == TextToSpeech.SUCCESS }
                        else tts.value = TextToSpeech(ctx) { ok -> if (ok == TextToSpeech.SUCCESS) tts.value?.let { e -> speaking = ArogyaVoices.useOffline(ctx, e, lang.language) && e.speak(onlinePlain, TextToSpeech.QUEUE_FLUSH, ArogyaVoices.offlineParams(), "sop-online") == TextToSpeech.SUCCESS } }
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(if (speaking) t("■ Stop", "■ रोकें") else t("🔊 Listen", "🔊 सुनें"), maxLines = 1) }
                    FilledTonalButton(onClick = {
                        val body = t("Online AI check (not verified):", "ऑनलाइन AI जाँच (पुष्टि नहीं):") + "\n" + onlinePlain
                        runCatching { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body), null)) }
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(t("↗ Share", "↗ शेयर"), maxLines = 1) }
                }
            }
        }
    }
    }
}

/** Lines that tell her to refer or act at once are shown first-glance (generic action words, display only). */
private val URGENT_LINE = Regex("(?i)\\b(refer|referral|referred|urgent|urgently|immediately|emergency|hospital|danger sign)\\b|रेफर|तुरंत|फौरन|अस्पताल|खतरे|turant|aspatal")

/** Short source name for a tag: "ASHA Job Aid: Home Visits for Newborn…" -> "ASHA Job Aid · p.26". */
internal fun sopShortSource(src: SopNavSource, hindi: Boolean): String {
    val title = src.title.substringBefore(" (").substringBefore(":").substringBefore(" – ").trim().let { if (it.length > 30) it.take(28).trimEnd() + "…" else it }
    return title + (src.page?.let { (if (hindi) " · पन्ना " else " · p.") + it } ?: "")
}

/** The summary as a guide: section labels, numbered steps in circles, sub-points, urgent lines highlighted; each line
 *  carries one small source tag (not repeated when the next line has the same source) that opens the passage. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SopSummaryBody(blocks: List<SopBlock>, sources: Map<Int, SopNavSource>, onOpen: (SopNavSource, String) -> Unit, hindi: Boolean,
                           lineTags: Boolean = true, highlightUrgent: Boolean = true) {
    var previous: List<Int> = emptyList()
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        blocks.forEach { b ->
            val cited = b.citations.filter { it in sources }
            val showTag = lineTags && cited.isNotEmpty() && cited != previous
            if (cited.isNotEmpty()) previous = cited
            val urgent = highlightUrgent && b.kind != SopBlockKind.HEADING && URGENT_LINE.containsMatchIn(b.text)
            when (b.kind) {
                SopBlockKind.HEADING -> Text(b.text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                else -> Row(
                    Modifier.fillMaxWidth().padding(start = (b.indent * 22).dp)
                        .then(if (urgent) Modifier.background(Color(0xFFFDECEA), RoundedCornerShape(8.dp)).padding(8.dp) else Modifier),
                    verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when {
                        b.kind == SopBlockKind.STEP && b.indent == 0 -> Box(Modifier.size(26.dp).background(
                            if (urgent) Color(0xFFC62828) else MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Text(b.marker.removeSuffix("."), color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                        b.marker.isNotBlank() -> Text(if (b.kind == SopBlockKind.STEP) b.marker else "•", style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 14.dp))
                        urgent -> Text("⚠", style = MaterialTheme.typography.bodyLarge, color = Color(0xFFC62828))
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(b.text, style = if (b.indent == 0 && b.kind != SopBlockKind.TEXT) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
                            fontWeight = if (urgent) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (urgent) Color(0xFF8E1B1B) else MaterialTheme.colorScheme.onSurface)
                        if (showTag) Text(cited.mapNotNull { sources[it] }.distinctBy { it.docId to it.page }
                                .joinToString("  ·  ") { "📄 " + sopShortSource(it, hindi) },
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { sources[cited.first()]?.let { onOpen(it, it.passage) } })
                    }
                }
            }
        }
    }
}

private data class SecStyle(val title: String, val tint: Color, val edge: Color, val color: Color)

internal enum class SopSectionKind { ANSWER, STEPS, DANGER, REFER, OTHER }
internal data class SopSection(val kind: SopSectionKind, val blocks: List<SopBlock>) {
    val citations: List<Int> get() = blocks.flatMap { it.citations }.distinct()
}

/** The four part names the answer prompt asks for, as Gemma may write them (English, Hindi, Roman Hindi). Layout only. */
private val SECTION_HEAD = Regex(
    "^\\s*[#*_\\s]*(answer|short answer|what to do|steps|danger signs?|warning signs?|when to refer|when to escalate|referral|" +
        "जवाब|उत्तर|क्या करें|खतरे के लक्षण|खतरे के संकेत|कब रेफर करें|रेफर कब करें|jawab|kya karein|kya karen|khatre ke lakshan|kab refer karein)" +
        "\\s*[*_]*\\s*[:：]\\s*[*_]*\\s*(.*)$", RegexOption.IGNORE_CASE)

private fun sectionKind(name: String): SopSectionKind = name.lowercase().let { n ->
    when {
        n.startsWith("danger") || n.startsWith("warning") || n.startsWith("खतरे") || n.startsWith("khatre") -> SopSectionKind.DANGER
        n.contains("refer") || n.contains("escalate") || n.contains("रेफर") -> SopSectionKind.REFER
        n.startsWith("what") || n.startsWith("steps") || n.startsWith("क्या") || n.startsWith("kya") -> SopSectionKind.STEPS
        else -> SopSectionKind.ANSWER
    }
}

/** Splits the summary into its parts (Answer, What to do, Danger signs, When to refer). Text before the first part name,
 *  or an answer without part names, is kept as OTHER, so nothing is ever dropped. Same-named parts are merged. */
internal fun sopSections(text: String): List<SopSection> {
    val parts = ArrayList<Pair<SopSectionKind, StringBuilder>>()
    for (line in text.lines()) {
        val m = SECTION_HEAD.find(line)
        if (m != null) parts += sectionKind(m.groupValues[1]) to StringBuilder(m.groupValues[2])
        else {
            if (parts.isEmpty()) parts += SopSectionKind.OTHER to StringBuilder()
            parts.last().second.append('\n').append(line)
        }
    }
    val merged = LinkedHashMap<SopSectionKind, StringBuilder>()
    parts.forEach { (k, sb) -> merged.getOrPut(k) { StringBuilder() }.append('\n').append(sb) }
    return merged.map { (k, sb) -> SopSection(k, sopSummaryBlocks(sb.toString())) }.filter { it.blocks.isNotEmpty() }
        .sortedBy { listOf(SopSectionKind.ANSWER, SopSectionKind.DANGER, SopSectionKind.STEPS, SopSectionKind.REFER, SopSectionKind.OTHER).indexOf(it.kind) }
}

/** The answer in phases: the direct answer, danger signs (red), what to do (numbered), when to refer (amber), each part
 *  ending with the official pages it came from, once. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SopSectionedSummary(sections: List<SopSection>, sources: Map<Int, SopNavSource>, onOpen: (SopNavSource, String) -> Unit, hindi: Boolean,
                                urgentAllowed: Boolean = true) {
    fun t(en: String, hi: String) = if (hindi) hi else en
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        sections.forEach { sec ->
            val (title, tint, edge, titleColor) = when (sec.kind) {
                SopSectionKind.ANSWER -> SecStyle(t("Answer", "जवाब"), Color.Transparent, Color.Transparent, Color(0xFF1F2937))
                SopSectionKind.DANGER -> SecStyle(t("⚠ Danger signs — refer at once if any", "⚠ खतरे के लक्षण — इनमें से कोई हो तो तुरंत रेफर करें"), Color(0xFFFDECEA), Color(0xFFF5C2BD), Color(0xFFB3261E))
                SopSectionKind.STEPS -> SecStyle(t("What to do", "क्या करें"), Color.Transparent, Color.Transparent, Color(0xFF00695C))
                SopSectionKind.REFER -> SecStyle(t("When to refer", "कब रेफर करें"), Color(0xFFFFF4E0), Color(0xFFF3D19C), Color(0xFF9A5B00))
                SopSectionKind.OTHER -> SecStyle(t("More from the guidelines", "गाइड से और"), Color.Transparent, Color.Transparent, Color(0xFF1F2937))
            }
            val boxed = tint != Color.Transparent
            Column(
                Modifier.fillMaxWidth()
                    .then(if (boxed) Modifier.background(tint, RoundedCornerShape(10.dp)).border(1.dp, edge, RoundedCornerShape(10.dp)).padding(12.dp) else Modifier),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = titleColor)
                if (sec.kind == SopSectionKind.ANSWER) sec.blocks.forEach { b ->
                    Text(b.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium, lineHeight = MaterialTheme.typography.titleMedium.lineHeight)
                } else SopSummaryBody(sec.blocks, sources, onOpen, hindi, lineTags = false, highlightUrgent = urgentAllowed && (sec.kind == SopSectionKind.STEPS || sec.kind == SopSectionKind.OTHER))
                val used = sec.citations.mapNotNull { sources[it] }.distinctBy { it.docId to it.page }
                if (used.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(t("From:", "स्रोत:"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically))
                    used.forEach { src ->
                        Text("📄 " + sopShortSource(src, hindi), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { onOpen(src, src.passage) }.padding(vertical = 4.dp))
                    }
                }
            }
        }
    }
}

/** Every guideline page the summary used, once, as tappable chips. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SopSourcesUsed(blocks: List<SopBlock>, sources: Map<Int, SopNavSource>, onOpen: (SopNavSource, String) -> Unit, hindi: Boolean) {
    val used = blocks.flatMap { it.citations }.distinct().mapNotNull { sources[it] }.distinctBy { it.docId to it.page }
    if (used.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(if (hindi) "इन सरकारी पन्नों से" else "From these official pages", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            used.forEach { src -> AssistChip(onClick = { onOpen(src, src.passage) }, label = { Text("📄 " + sopShortSource(src, hindi), style = MaterialTheme.typography.labelMedium) }) }
        }
    }
}

internal fun sopPlain(blocks: List<SopBlock>): String =
    blocks.joinToString("\n") { (if (it.marker.isNotBlank()) it.marker + " " else "") + it.text }

/** Passage number → source, as numbered in the prompt (citation [n] = n-th chosen passage). */
internal fun sopCitedSources(results: SopNavResults): Map<Int, SopNavSource> =
    results.cards.flatMap { c -> c.citations.map { it to c.source } }.toMap()

internal enum class SopBlockKind { HEADING, STEP, BULLET, TEXT }
internal data class SopBlock(val kind: SopBlockKind, val marker: String, val text: String, val citations: List<Int>, val indent: Int = 0)

private const val CITE = "\\[\\d+(?:\\s*[,–-]\\s*\\d+)*]"
/** A run of passage markers such as "[1], [2] and [4]" or "[1, 4,5]". */
private val CITE_RUN = Regex("\\s*$CITE(?:(?:\\s*(?:,|and|&|और|तथा))*\\s*$CITE)*")
/** Opening sentence that only announces the answer ("Based on the guidelines…, here are the steps…:"). Formatting only. */
private val LEAD_IN = Regex("^(based on|here are|here is|according to|following are|below are)\\b.*:$", RegexOption.IGNORE_CASE)
/** Opening sentence that only restates the question (seen in real Gemma answers: "The question asks what to do if...",
 *  "The ASHA worker is asking...", "Here's how the ASHA worker can respond..."). Dropped only when it cites nothing. */
private val RESTATES = Regex("^(the (asha worker|worker|question)\\b.{0,40}\\b(is asking|asks|is about)\\b|here'?s (how|a response|what|an answer)|okay,? let'?s)", RegexOption.IGNORE_CASE)

/** Layout only: splits the summary into headings, numbered steps, bullets and paragraphs and lifts the [n] markers
 *  out of each line (they become page buttons). The wording is not changed. */
internal fun sopSummaryBlocks(text: String): List<SopBlock> {
    val blocks = text.lines().filter { it.isNotBlank() }.map { rawLine ->
        val indent = if (rawLine.takeWhile { it == ' ' || it == '\t' }.length >= 2) 1 else 0
        val raw = rawLine.trim()
        val nums = CITE_RUN.findAll(raw).flatMap { run -> Regex("\\d+").findAll(run.value).map { it.value.toInt() } }.distinct().toList()
        val line = raw.replace(CITE_RUN, "").replace(Regex("\\s+([.,;:])"), "$1").replace(Regex("([,;])(?=[.,;:])"), "")
            .replace(Regex("\\s{2,}"), " ").trim()
        val heading = Regex("^#{1,6}\\s*").find(line)
        val step = Regex("^(\\d{1,2})[.)]\\s+").find(line)
        val bullet = Regex("^[-*•●]\\s+").find(line)
        when {
            heading != null -> SopBlock(SopBlockKind.HEADING, "", line.removeRange(heading.range).trim().removeSuffix(":"), nums)
            step != null -> SopBlock(SopBlockKind.STEP, step.groupValues[1] + ".", line.substring(step.range.last + 1).trim(), nums, indent)
            bullet != null -> SopBlock(SopBlockKind.BULLET, "•", line.substring(bullet.range.last + 1).trim(), nums, indent)
            line.endsWith(":") && line.length <= 80 -> SopBlock(SopBlockKind.HEADING, "", line.removeSuffix(":"), nums)
            else -> SopBlock(SopBlockKind.TEXT, "", line, nums, indent)
        }
    }.filter { it.text.isNotBlank() }
    val first = blocks.firstOrNull()
    val opener = blocks.size > 1 && first != null && first.kind != SopBlockKind.STEP && first.kind != SopBlockKind.BULLET && first.citations.isEmpty() &&
        (LEAD_IN.matches(first.text + if (first.kind == SopBlockKind.HEADING) ":" else "") || RESTATES.containsMatchIn(first.text))
    return if (opener) blocks.drop(1) else blocks
}

/** Guideline passage for display: PDF bullet glyphs (control characters, "¾ ¾", a lone "l") shown as bullets on their
 *  own lines, the index's repeated section line removed, spacing tidied. The words are not changed. */
internal fun sopPassageDisplay(text: String, heading: String = ""): String {
    var t = text.replace("\r", "")
    val h = heading.trim()
    if (h.isNotBlank() && t.trimStart().startsWith(h)) t = t.trimStart().removePrefix(h)
    t = t.replace(Regex("(?:[\\u0080-\\u009F]\\s*)+"), "\n• ")
        .replace(Regex("(?:¾\\s*¾\\s*)+"), "\n• ")
        .replace(Regex("(?<=^|\\s)[l●▪‣]\\s+(?=[A-Z0-9(])"), "\n• ")
        .replace(Regex("[ \\t\\u00A0\\u2003\\u202F]+"), " ")
    return t.lines().map { it.trim() }.filter { it.isNotBlank() && it != "•" }.joinToString("\n")
}

/** Processing stage of the current Ask SOP request, read from the engine trace (0 = understanding the question). */
/** 29 Nov 2026: the working notebook of the Ask SOP question being answered (one problem at a time), for the progress card. */
object SopLive {
    var work by mutableStateOf<SopProblemAnswers.Work?>(null)
}

object SopProgress {
    var stage by mutableIntStateOf(0)
    fun from(event: String) {
        stage = when {
            event.startsWith("rag infer stage=planning") -> 1
            event.startsWith("rag evidence") -> 2
            event.startsWith("rag infer stage=answer") -> 3
            else -> return
        }
    }
    /** Waiting for another AI task to finish or for the phone model to load (not counted in the 180 s). */
    const val PREPARING = 4
    fun label(stage: Int, hindi: Boolean) = when (stage) {
        PREPARING -> if (hindi) "फ़ोन पर AI तैयार हो रहा है…" else "Getting the AI ready on this phone…"
        2 -> if (hindi) "सबसे सही गाइड के अंश चुन रहे हैं…" else "Choosing the best guideline passages…"
        3 -> if (hindi) "अंशों से सारांश लिख रहे हैं…" else "Writing a summary from the passages…"
        else -> if (hindi) "सवाल समझ रहे हैं…" else "Understanding the question…"
    }
    fun steps(stage: Int, hindi: Boolean): String {
        val names = if (hindi) listOf("सवाल समझना", "गाइड खोजना", "सारांश लिखना") else listOf("Understand", "Find guidelines", "Write summary")
        val current = when (stage) { 3 -> 2; 2 -> 1; else -> 0 }
        return names.mapIndexed { i, n -> (if (i < current) "✓ " else if (i == current) "▶ " else "○ ") + n }.joinToString("   ")
    }
}

/** One card per guideline page: passages from the same page are joined, their numbers kept (deduplicated sources). */
fun sopMergedCards(cards: List<SopEvidenceCard>): List<SopEvidenceCard> =
    cards.groupBy { it.source.docId to it.source.page }.values.map { same ->
        if (same.size == 1) same[0] else same[0].copy(
            concern = same.map { it.concern }.filter { it.isNotBlank() }.distinct().joinToString(" · "),
            text = same.joinToString(" … ") { it.text.trim() },
            citations = same.flatMap { it.citations }.distinct().sorted())
    }

private const val PREVIEW_CHARS = 320
private const val SUMMARY_PREVIEW_BLOCKS = 8

/** Summary text for display: markdown emphasis removed. */
internal fun sopSummaryText(answer: String): String = answer.replace("**", "").replace("__", "").trim()

/** Who wrote the summary, in the screen's language. */
internal fun sopEngineLabel(answeredBy: String, hindi: Boolean): String {
    val model = answeredBy.substringAfter("): ", "").trim()
    return when {
        answeredBy.endsWith("(online)") -> (if (hindi) "ऑनलाइन लिखा: " else "Written online: ") + answeredBy.removeSuffix(" (online)")
        hindi -> "इसी फ़ोन पर लिखा (ऑफ़लाइन)" + if (model.isNotBlank()) " · $model" else ""
        else -> "Written on this phone (offline)" + if (model.isNotBlank()) " · $model" else ""
    }
}

/** The phone model's name as people know it, from its file name: "gemma-4-E2B-it.litertlm" -> "Gemma 4 E2B". */
fun gemmaDisplayName(fileName: String): String {
    val base = fileName.substringAfterLast('/').removePrefix("GEMMA_E2B_").substringBeforeLast('.')
    if (base.isBlank()) return ""
    val l = base.lowercase()
    val family = when {
        Regex("gemma[-_ ]?4").containsMatchIn(l) -> "Gemma 4"
        Regex("gemma[-_ ]?3n").containsMatchIn(l) -> "Gemma 3n"
        Regex("gemma[-_ ]?3").containsMatchIn(l) -> "Gemma 3"
        else -> return base
    }
    val size = Regex("(?i)\\b(e\\d+b|\\d+(?:\\.\\d+)?b)\\b").find(base.replace('_', '-'))?.value?.uppercase().orEmpty()
    val quant = if (l.contains("int4")) " int4" else if (l.contains("int8")) " int8" else ""
    return (family + (if (size.isNotBlank()) " $size" else "") + quant).trim()
}
