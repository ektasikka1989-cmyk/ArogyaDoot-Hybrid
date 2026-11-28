package com.example.arfas

/** Ask SOP's immutable worker request and source identities. */
data class SopNavNeed(val label: String, val originalSpan: String, val query: String = originalSpan)
data class SopNavPlan(val original: String)
data class SopQuestionReply(val question: String, val reply: String)
data class SopClarificationTurn(val questions: String, val reply: String,
                                val responses: List<SopQuestionReply> = emptyList())
data class SopNavSource(
    val chunkId: String,
    val docId: String,
    val title: String,
    val page: Int?,
    val locator: String,
    val heading: String,
    val passage: String,
    val url: String,
    val highlight: String = "",
    val authority: String = "",
    val documentStatus: String = "",
    val publicationDate: String = "",
    val effectiveDate: String = "",
    /** Retrieval similarity of this lane's query to the passage (E5 cosine); 0 for lexical fallback. Ranking only. */
    val score: Float = 0f
)
data class SopNavGroup(val need: SopNavNeed, val passages: List<SopNavSource>)
/**
 * One official guideline passage shown under the AI summary (V4, 21 Nov 2026): [text] is the original guideline text,
 * unchanged; [concern] is the planned concern it was chosen for ("" if none); [citations] is its number in the summary.
 * [before]/[after] and [contextResolved] are kept for the full-section view (V4 always passes "", "" and true).
 */
data class SopEvidenceCard(val concern: String, val text: String, val before: String, val after: String,
                           val citations: List<Int>, val source: SopNavSource, val contextResolved: Boolean)
data class SopNavResults(
    val original: String,
    val clarification: String,
    val groups: List<SopNavGroup>,
    val status: String = "candidates",
    val clarificationQuestion: String = "",
    val retrievalDegraded: Boolean = false,
    val planningFallback: Boolean = false,
    /** AI draft, not an independent clinical determination. Numbers match cards in group order. */
    val answer: String = "",
    val turns: List<SopClarificationTurn> = emptyList(),
    /** Prefix of displayed sources actually included in the answer prompt; null for legacy data. */
    val answerEvidenceCount: Int? = null,
    val medicationReviewRequired: Boolean = false,
    val conflictReviewRequired: Boolean = false,
    val factReviewRequired: Boolean = false,
    val clarificationLimitReached: Boolean = false,
    /** Guideline items per concern (status answer / partial / clarify). Empty for legacy data. */
    val cards: List<SopEvidenceCard> = emptyList(),
    /** Concerns for which no guideline text was found; shown explicitly, never silently dropped. */
    val uncovered: List<String> = emptyList(),
    /** What was searched for (planner concerns), shown to the worker with an Edit option. */
    val interpretation: List<String> = emptyList(),
    /** One fixed follow-up question in the worker's script, when the app established that a measure is missing. */
    val followUp: String = "",
    val followUpDimensions: List<String> = emptyList(),
    /** Which model wrote the summary ("On this phone (offline)" or the online model's name); "" when no summary. */
    val answeredBy: String = "",
    /** Answer choices for the follow-up question, taken from the passages (empty = free text only). */
    val followUpChoices: List<String> = emptyList(),
    /** Passage numbers that give different instructions for the same kind of patient (source-conflict screen). */
    val conflict: List<Int> = emptyList(),
    /** 23 Nov 2026: the answer's first line ACTION (SopRagAnswer.ACTION_*), shown as a coloured strip; "" = none given. */
    val action: String = ""
) {
    val citedSourceNumbers: Set<Int> get() = SopRagProvenance.references(answer, clarificationQuestion, answerEvidenceCount ?: 0)
    fun sourceRole(number: Int): SopRagProvenance.Role = SopRagProvenance.role(number, answerEvidenceCount ?: 0, citedSourceNumbers)
    val hasCandidates: Boolean get() = groups.any { it.passages.isNotEmpty() }
    val workerStatement: String get() = listOf(original.trim(), clarification.trim())
        .filter { it.isNotBlank() }.joinToString(" — ")
}

/** Ranked candidate lane; degraded retrieval never implies that the KB lacks evidence. */
/** [best] = the search's best E5 cosine (the weak-concern test); the first source's score when not given. */
data class SopRetrievalLane(val sources: List<SopNavSource>, val degraded: Boolean = false, val best: Float = sources.firstOrNull()?.score ?: 0f)

/** A deadline does not mean that evidence is absent. Never attach an uncompleted draft. */
internal fun deadlineResult(plan: SopNavPlan, turns: List<SopClarificationTurn>, sources: List<SopNavSource> = emptyList()): SopNavResults =
    SopNavResults(plan.original, turns.joinToString("\n") { it.reply },
        listOf(SopNavGroup(SopNavNeed(plan.original.take(80),plan.original),sources)),
        status="deadline", retrievalDegraded=true, turns=turns, answerEvidenceCount=0)
