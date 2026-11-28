/*
Retrieval-first adaptation of OnDeviceRAG_Android RagPipeline.kt (MIT).
See SopRagPromptBuilder.kt for upstream attribution and licence.
*/
package com.example.arfas

import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.async

/** Upstream RagPipeline adapted for Ask SOP (V4): one planning call, E5 search, cross-encoder re-ranking to at most 3 passages, one cited answer call. */
internal class SopOnDeviceRag(
    private val infer: suspend (String, Int) -> String?,
    private val retrieve: suspend (String) -> SopRetrievalLane,
    private val trace: (String) -> Unit = {},
    private val contextLimit: () -> Int = { 4096 },
    private val deadlineMs: Long = OUTER_DEADLINE_MS,
    /** Cross-encoder logits for (question, passage) pairs, or null when the re-ranker is not ready (lane order is kept). */
    private val rerank: suspend (List<Pair<String, String>>) -> FloatArray? = { null }
) {
    companion object {
        // Original RagPipeline.TOP_K; never silently increase the model context.
        const val TOP_K = 5
        /** Passages fetched per search lane: the candidates the re-ranker chooses from (depth 10 = the approved Option A, 85/92 dev). */
        const val LANE_DEPTH = 10
        /** Original-question lane is added only when a concern's best E5 score is below this (development-set value). */
        const val FALLBACK_SCORE = 0.86f
        /** 21 Nov 2026 (approved by the project owner): up to three minutes for one Ask SOP request, measured from submit.
         *  The outer, core and per-inference deadlines all end at this same instant, so none cancels valid work earlier. */
        const val OUTER_DEADLINE_MS = 180_000L
        /** 4500-token MAXIMUM (project owner, 21 Nov 2026; not a target length). [ask] clamps it to the room left in the context.
         *  Do not change without measured evidence and the project owner's approval. */
        const val ANSWER_OUTPUT_TOKENS = 4500
        /** Time that must be left before an uncited draft is asked again (the citation check keeps its own reserve). */
        const val UNCITED_RETRY_MIN_MS = 60_000L
        const val PLAN_OUTPUT_TOKENS = 512
        /** Citation check: at most this long, and only when at least the reserve is left before the request deadline. */
        const val CITE_CHECK_MAX_MS = 15_000L
        const val CITE_CHECK_RESERVE_MS = 20_000L
        const val MAX_CONVERSATION_CHARS = SopRagConversation.MAX_WORKER_CHARS
        private val CONTROL = Regex("(?i)</?(?:start_of_turn|end_of_turn|eos|bos|pad)>|<\\|(?:end_of_turn|eot_id|im_end|endoftext)\\|>")
        private val CITES = Regex("\\[([sS]?\\p{Nd}+(?:\\s*[,;]\\s*[sS]?\\p{Nd}+)*)]")
        internal fun clean(raw: String?): String = CONTROL.replace(raw.orEmpty(), "").trim()
            .lines().filterNot { it.trim().matches(Regex("^```(?:text|markdown|plaintext)?$", RegexOption.IGNORE_CASE)) }
            .joinToString("\n").trim()
        private fun norm(t: String) = t.lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")

        // Citations must already exist in the output; never auto-assign citations based on similarity.
        internal fun citations(line: String): List<Int>? {
            val matches = CITES.findAll(line).toList()
            // Reject unknown/malformed bracketed references, not just those our regex recognises.
            if (CITES.replace(line, "").any { it == '[' || it == ']' }) return null
            return matches.flatMap { it.groupValues[1].split(Regex("\\s*[,;]\\s*")) }
                .map { SopRagLanguage.digits(it.trim().trimStart('s','S')).toIntOrNull() ?: return null }.distinct()
        }
        internal fun workerFacts(original: String, turns: List<SopClarificationTurn>, attachment: String): String =
            listOf(original, turns.joinToString("\n") { turn ->
                val mapped = SopRagConversation.replies(turn)
                if (mapped.isNotEmpty()) mapped.joinToString("\n") { it.reply } else turn.reply
            }, attachment).filter { it.isNotBlank() }.joinToString("\n")
        internal fun conversation(original: String, turns: List<SopClarificationTurn>, attachment: String): String = buildString {
            append("Original worker question: ").append(original)
            for (turn in turns) {
                val mapped = SopRagConversation.replies(turn)
                if (mapped.isNotEmpty()) for (pair in mapped) {
                    append("\nAssistant asked (not facts): ").append(SopRagConversation.body(pair.question))
                        .append("\nWorker replied: ").append(pair.reply)
                } else {
                    if (turn.questions.isNotBlank()) append("\nAssistant asked (not facts; reply not mapped): ").append(SopRagConversation.body(turn.questions))
                    append("\nWorker replied: ").append(turn.reply)
                }
            }
            if (attachment.isNotBlank()) append("\nWorker-reviewed attachment: ").append(attachment)
        }
    }

    @Volatile private var lastInferFailed = false
    @Volatile private var deadlineAtNs = 0L

    /** Citation check (SopRagCiteCheck): marks lines whose number names a passage that does not say them. Never delays
     *  past the request deadline: skipped when less than [CITE_CHECK_RESERVE_MS] is left, otherwise capped. */
    private suspend fun citeChecked(answer: String, original: String, chosen: List<SopNavSource>): String {
        if (answer.isBlank() || chosen.size < 2) return answer
        val left = (deadlineAtNs - System.nanoTime()) / 1_000_000
        if (deadlineAtNs == 0L || left < CITE_CHECK_RESERVE_MS) { trace("rag cite_check skipped leftMs=$left"); return answer }
        val t0 = System.nanoTime()
        val r = try {
            // 28 Nov 2026 (phone log: a 15 s cap took 35 s): the re-ranker runs native code that a timeout cannot stop, so it
            // runs on its own and the answer is shown when the cap is reached; a late result is dropped.
            val job = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).async {
                SopRagCiteCheck.check(answer, original, chosen.map(SopRagAnswer::text), rerank)
            }
            withTimeoutOrNull(minOf(CITE_CHECK_MAX_MS, left - CITE_CHECK_RESERVE_MS / 2)) { job.await() }
        } catch (e: CancellationException) { throw e } catch (e: Exception) { trace("rag cite_check failed type=${e.javaClass.simpleName}"); null }
        trace("rag cite_check statements=${r?.checked ?: -1} marked=${r?.flags?.size ?: 0} margins=${r?.flags?.joinToString(",") { "%.1f".format(java.util.Locale.US, it.margin) }.orEmpty()} ms=${(System.nanoTime() - t0) / 1_000_000}")
        return r?.text ?: answer
    }
    private suspend fun ask(stage: String, prompt: String, requested: Int, inputTokens: Int? = null): String? {
        currentCoroutineContext().ensureActive()
        val estimate = inputTokens ?: SopRagTokens.estimate(prompt)
        val room = contextLimit() - estimate
        val cap = minOf(requested, room)
        if (cap < 64) { trace("rag stage=$stage context_limited estimate=$estimate context=${contextLimit()}"); return null }
        trace("rag infer stage=$stage inputEstimate=$estimate outputCeiling=$cap context=${contextLimit()}")
        lastInferFailed = false
        val inferStarted = System.nanoTime()
        val raw = try { infer(prompt, cap) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { lastInferFailed = true; trace("rag infer_failed stage=$stage type=${e.javaClass.simpleName}"); null }
        currentCoroutineContext().ensureActive()
        trace("rag infer_finished stage=$stage chars=${raw?.length ?: 0} inferMs=${(System.nanoTime() - inferStarted) / 1_000_000} inputEstimate=$estimate failed=$lastInferFailed")
        return clean(raw).takeIf { it.isNotBlank() }
    }

    suspend fun search(plan: SopNavPlan, turns: List<SopClarificationTurn>, attachment: String): SopNavResults {
        var completedSources = emptyList<SopNavSource>()
        val started = System.nanoTime()
        deadlineAtNs = started + deadlineMs * 1_000_000
        val value = withTimeoutOrNull(deadlineMs) {
            searchWithinDeadline(plan, turns, attachment) { completedSources = it }
        }
        currentCoroutineContext().ensureActive()
        trace("rag elapsedMs=${(System.nanoTime()-started)/1_000_000} deadline=${value == null}")
        return value ?: deadlineResult(plan, turns, completedSources)
    }
    private suspend fun searchWithinDeadline(plan: SopNavPlan, turns: List<SopClarificationTurn>, attachment: String,
                                            snapshot: (List<SopNavSource>) -> Unit): SopNavResults {
        val original = plan.original.trim()
        require(original.isNotBlank() && original.length <= 700) { "Please enter a shorter question." }
        val facts = workerFacts(original, turns, attachment)
        require(!SopRagConversation.exceeds(original,turns,attachment)) { "Question, replies and reviewed text exceed the safe context limit. Shorten the reviewed text or start a narrower case; no information was truncated." }
        val need = SopNavNeed(original.take(80), original)
        val replies = turns.joinToString("\n") { it.reply }
        var degraded = false
        var fallback = false
        var calls = 0
        var interpretation = emptyList<String>()
        fun result(status: String, sources: List<SopNavSource>, answer: String = "", questions: String = "", evidenceCount: Int = 0, medicationReview: Boolean = false, conflictReview: Boolean = false, factReview: Boolean = false, questionLimit: Boolean = false,
                   cards: List<SopEvidenceCard> = emptyList(), uncovered: List<String> = emptyList(), followUp: String = "", followUpDimensions: List<String> = emptyList(),
                   followUpChoices: List<String> = emptyList(), conflict: List<Int> = emptyList()): SopNavResults {
            trace("rag result status=$status selected=${sources.size} evidence=$evidenceCount calls=$calls cards=${cards.size} uncovered=${uncovered.size} followUp=${followUp.isNotBlank()} degraded=$degraded")
            return SopNavResults(original,replies,listOf(SopNavGroup(need,sources)),status,questions,degraded,fallback,answer,turns,evidenceCount,medicationReview,conflictReview,factReview,questionLimit,
                cards,uncovered,interpretation,followUp,followUpDimensions,followUpChoices=followUpChoices,conflict=conflict)
        }
        // 21 Nov 2026 (project owner: no gates that stop an answer): a question about more than one person (mother and
        // baby, two children) is answered; prompt rules 1-2 ask Gemma who each problem is about.
        val identity = linkedMapOf<Pair<String,String>,SopNavSource>()
        val ambiguous = hashSetOf<Pair<String,String>>()
        val restricted = linkedMapOf<Pair<String,String>,SopNavSource>()
        val lanes = linkedMapOf<String,List<SopNavSource>>()
        val best = hashMapOf<String,Float>()
        suspend fun fetch(q: String) {
            currentCoroutineContext().ensureActive()
            if (q.isBlank() || lanes.keys.any { norm(it)==norm(q) }) return
            val lane = try { retrieve(q) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { trace("rag retrieval_failed type=${e.javaClass.simpleName}"); SopRetrievalLane(emptyList(),true) }
            degraded = degraded || lane.degraded
            best[q] = lane.best
            for (source in lane.sources.take(LANE_DEPTH)) {
                if (source.docId.isBlank() || source.chunkId.isBlank() || source.passage.isBlank()) { degraded=true; continue }
                val key = SopRagRetrieval.key(source)
                val old = identity.putIfAbsent(key,source)
                if (old != null && !SopRagProvenance.same(old,source)) { ambiguous += key; degraded=true }
                if (!SopRagProvenance.eligible(source)) restricted[key]=source
            }
            lanes[q] = lane.sources.take(LANE_DEPTH).filter {
                val key=SopRagRetrieval.key(it)
                key in identity && key !in restricted && key !in ambiguous
            }.distinctBy(SopRagRetrieval::key)
            if (ambiguous.isNotEmpty()) lanes.replaceAll { _, rows -> rows.filterNot { SopRagRetrieval.key(it) in ambiguous } }
            snapshot((lanes.values.flatten()+restricted.values).filterNot { SopRagRetrieval.key(it) in ambiguous }.distinctBy(SopRagRetrieval::key).take(TOP_K))
        }
        // Structured planning (tested on Gemma 3n E2B, 20 Nov 2026): English concern lines. The request type is
        // informational only and never routes clinical behaviour. Replies and reviewed attachment are data.
        calls++
        val plan=SopRagPlan.parse(ask("planning",SopRagPlan.prompt(original,turns.map { it.reply },attachment),PLAN_OUTPUT_TOKENS))
        trace("rag plan parsed=${plan.parsed} scope=${plan.scope} concerns=${plan.concerns.size}")
        // The planner's "not a health question" no longer stops the search (21 Nov 2026): a misjudged real question
        // would get nothing. With no concerns the worker's own words are searched; Gemma says when nothing fits.
        fallback=plan.concerns.isEmpty()
        interpretation=plan.concerns
        val expanded=plan.concerns
        expanded.forEach { fetch(it) }
        // The worker's own words are searched only when a concern search is weak or the plan failed. Tested as the
        // best use of the original question: added to every turn it used budget without improving coverage.
        // The lane's best E5 cosine (not its first fused passage's) decides, as before hybrid lanes (27 Nov 2026).
        val weak=expanded.isEmpty() || expanded.any { c -> if (lanes[c].isNullOrEmpty()) true else (best[c] ?: 0f) < FALLBACK_SCORE }
        if (weak) fetch(facts)
        val refs=restricted.values.filterNot { SopRagRetrieval.key(it) in ambiguous }.take(3)
        val focus=expanded.mapNotNull { lanes[it] }
        val orderLanes=focus+(if (weak) listOfNotNull(lanes[facts]) else emptyList())
        val ordered=SopRagRetrieval.roundRobin(orderLanes)
        // Passages whose identity was ambiguous are already left out of every lane; the rest are still used.
        if (ordered.isEmpty()) return result(if (refs.isNotEmpty()) "answer_limited" else if (degraded) "search_limited" else "insufficient",refs)
        // 21 Nov 2026 (project owner decision after real Gemma 3n tests): the app's cross-encoder re-ranks the retrieved
        // candidates, at most SopRagAnswer.MAX_PASSAGES go to Gemma, and Gemma writes a direct cited answer for the worker.
        // Replaces token-budget packing and Gemma block selection.
        val pool=ordered.distinctBy(SopRagRetrieval::key)
        val said=turns.map { it.reply }
        // 23 Nov 2026: worker facts (ages, months) are not added to re-ranker queries; measured on the 8th-month bleeding
        // question they pulled the antenatal page out of the top 3. Facts still reach Gemma through the question and replies.
        val shortlist=SopRagAnswer.chooseWithConcerns(original,emptyList(),expanded,pool,rerank,SopRagAnswer.SHORTLIST)
        // A reply to a follow-up question is passed with the question it answers, so "3 days" is not read on its own.
        val told=turns.map { t -> if (t.questions.isNotBlank()) "${t.reply.trim()} (her answer to: ${t.questions.trim()})" else t.reply }
        var labelled=shortlist.take(SopRagAnswer.MAX_PASSAGES)
        if (shortlist.size > SopRagAnswer.MAX_PASSAGES) {
            calls++
            val picks=SopRagAnswer.parsePick(ask("picking",SopRagAnswer.pickPrompt(original,told,shortlist.map { it.first }),SopRagAnswer.PICK_OUTPUT_TOKENS),shortlist.size)
            trace("rag pick shortlist=${shortlist.size} picked=${picks?.joinToString(",") ?: "none_kept_order"}")
            if (picks != null) labelled=picks.map { shortlist[it] }
        }
        val chosen=labelled.map { it.first }
        val displayed=(chosen+refs).distinctBy(SopRagRetrieval::key)
        snapshot(displayed)
        trace("rag evidence candidates=${pool.size} chosen=${chosen.size} queries=${lanes.size} weak=$weak context=${contextLimit()}")
        if (chosen.isEmpty()) return result("insufficient",displayed)
        calls++
        val answerPrompt=SopRagAnswer.prompt(original,told,chosen)
        var raw=ask("answer",answerPrompt,ANSWER_OUTPUT_TOKENS)?.let { SopRagAnswer.normalizeCitations(it,chosen.size) }
        // 28 Nov 2026: a draft with no passage number at all is never shown (it is not grounded). When there is time,
        // the model is asked once more, with one line reminding it of the numbering rule; same passages, same budget.
        val leftForRetry=(deadlineAtNs - System.nanoTime()) / 1_000_000
        if (raw!=null && SopRagDecision.cited(raw).none { it in 1..chosen.size } && !SopRagDecision.tags(raw).notFound
            && deadlineAtNs!=0L && leftForRetry > UNCITED_RETRY_MIN_MS) {
            trace("rag answer_retry reason=uncited leftMs=$leftForRetry")
            calls++
            ask("answer_retry",answerPrompt+"\n\n"+SopRagAnswer.UNCITED_RETRY_LINE,ANSWER_OUTPUT_TOKENS)?.let { SopRagAnswer.normalizeCitations(it,chosen.size) }
                ?.takeIf { r -> SopRagDecision.cited(r).any { it in 1..chosen.size } }?.let { raw=it }
        }
        val timedOut=raw==null && lastInferFailed
        // 23 Nov 2026: the ACTION line (prompt rule 10) is taken off before the citation checks and shown as a strip.
        val (action,drafted)=SopRagAnswer.splitAction(raw?.let(SopRagAnswer::trimLoop).orEmpty())
        val cards=labelled.mapIndexed { i,(src,concern) -> SopEvidenceCard(concern,src.passage.trim(),"","",listOf(i+1),src,true) }
        // A planned concern that got no passage of its own is named on screen (it may still be covered by a shared passage).
        val uncovered=if (labelled.any { it.second.isNotBlank() }) expanded.filter { c -> labelled.none { it.second==c } } else emptyList()
        trace("rag answer chars=${drafted.length} timedOut=$timedOut")
        if (drafted.isBlank()) return result(if (timedOut) "deadline" else "sources",displayed,evidenceCount=chosen.size,cards=cards,uncovered=uncovered)
        // 21 Nov 2026 clarification decision layer (SopRagDecision): the app checks the evidence before any question,
        // conflict or "not found" screen is shown; Gemma only proposes and words them.
        val lines=chosen.map { it.passage }
        val missing=SopRagClarify.need(original,said,plan.facts,lines)
        val asked=turns.map { it.questions.trim() }.filter { it.isNotBlank() }
        val d0=SopRagDecision.decide(drafted,original,chosen,missing,SopRagClarify.fixedQuestion(original,missing.dimensions),
            SopRagClarify.conditionChoices(lines,missing.dimensions),uncovered,asked)
        trace("rag decision kind=${d0.kind} why=${d0.why} asked=${asked.size}")
        // 27 Nov 2026 (owner decision): wrong passage numbers are marked "(not in [1]; see [2])", never changed or removed.
        val d=if (d0.answer.isNotBlank()) d0.copy(answer=citeChecked(d0.answer,original,chosen)) else d0
        return (when (d.kind) {
            SopRagDecision.Kind.INSUFFICIENT_EVIDENCE -> result("insufficient",displayed,evidenceCount=chosen.size,cards=cards,uncovered=uncovered)
            SopRagDecision.Kind.TECHNICAL_FAILURE -> result("sources",displayed,evidenceCount=chosen.size,cards=cards,uncovered=uncovered)  // uncited draft
            SopRagDecision.Kind.SOURCE_CONFLICT -> result("conflict",displayed,d.answer,evidenceCount=chosen.size,cards=cards,uncovered=uncovered,conflict=d.conflict)
            SopRagDecision.Kind.CLARIFY -> result("clarify",displayed,d.answer,evidenceCount=chosen.size,cards=cards,uncovered=uncovered,
                followUp=d.question,followUpDimensions=d.dimensions,followUpChoices=d.choices)
            SopRagDecision.Kind.PARTIAL_ANSWER_WITH_QUESTION -> result("partial_clarify",displayed,d.answer,evidenceCount=chosen.size,cards=cards,uncovered=uncovered,
                followUp=d.question)
            SopRagDecision.Kind.ANSWER -> result(if (!degraded && !fallback && uncovered.isEmpty()) "answer" else "partial",displayed,d.answer,
                evidenceCount=chosen.size,cards=cards,uncovered=uncovered,questionLimit=d.limitReached)
        }).copy(action=action)
    }
}
