/*
Retrieval-first adaptation of OnDeviceRAG_Android RagPipeline.kt (MIT).
See SopRagPromptBuilder.kt for upstream attribution and licence.
*/
package com.example.arfas

import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

/** Upstream RagPipeline adapted for Ask SOP (V4): one planning call, E5 search, cross-encoder re-ranking to at most 3 passages, one cited answer call. */
internal class SopOnDeviceRag(
    private val infer: suspend (String, Int) -> String?,
    private val retrieve: suspend (String) -> SopRetrievalLane,
    private val trace: (String) -> Unit = {},
    private val contextLimit: () -> Int = { 4096 },
    private val deadlineMs: Long = OUTER_DEADLINE_MS,
    /** Cross-encoder logits for (question, passage) pairs, or null when the re-ranker is not ready (lane order is kept). */
    private val rerank: suspend (List<Pair<String, String>>) -> FloatArray? = { null },
    /** 30 Nov 2026: withhold points whose cited page does not support them (SopCiteSupport). Off unless the caller turns it on. */
    private val citeSupport: () -> Boolean = { false },
    /** 29 Nov 2026 (project owner): a question with 2-3 problems is answered one problem at a time (SopProblemAnswers).
     *  false = one combined answer, exactly as in the main ArogyaDoot app. */
    private val perProblem: () -> Boolean = { false },
    /** true when the answers go to the cloud: the problems are then answered at the same time instead of one by one. */
    private val parallel: () -> Boolean = { false },
    /** Who wrote the last answer (shown per problem in the working notebook). */
    private val answeredBy: () -> String = { "" },
    /** The working notebook after every step: problems, each problem's answer as it finishes, merged and final result. */
    private val onWork: (SopProblemAnswers.Work) -> Unit = {},
    /** The answer from the problems finished so far, after each problem (the caller keeps it if its own deadline ends first). */
    private val onPartial: (SopNavResults) -> Unit = {},
    /** 29 Nov 2026: one combined answer from the whole re-ranker shortlist (SopRagAnswer.SHORTLIST passages), no picking
     *  call. false = the 23 Nov design (the model picks at most SopRagAnswer.MAX_PASSAGES of the shortlist). */
    private val answerAll: () -> Boolean = { false },
    /** 29 Nov 2026: the worker's own words are always searched as one more lane, not only when a planned concern's
     *  search is weak. false = the main app's rule (only when weak). */
    private val alwaysOwnWords: () -> Boolean = { false },
    /** 29 Nov 2026: while the planner runs, search the worker's own words and score (question, passage) pairs for those
     *  passages in the background ([prefetchStart]). false = everything after the planner, as in the main app. */
    private val prefetch: () -> Boolean = { false }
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
        const val PLAN_OUTPUT_TOKENS = 512
        /** Pairs per background re-ranker call while the planner runs (the wait after the planner is at most one call). */
        const val PREFETCH_PAIRS = 4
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
        /** 29 Nov 2026: a problem not answered before the time limit is named in the question's language, never dropped. */
        internal fun lateLine(original: String, late: List<String>): String {
            val names = late.joinToString(", ")
            return when {
                Regex("[\\u0900-\\u097f]").containsMatchIn(original) -> "समय पूरा होने से इसका जवाब नहीं बन पाया: $names — इसके बारे में फिर से पूछें।"
                SopRagLanguage.hint(original).contains("Roman Hindi") -> "Samay poora hone se iska jawab nahi ban paya: $names — iske baare mein dobara poochhein."
                else -> "Not answered in time: $names. Please ask about it again."
            }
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

    /** One-problem-at-a-time: the answer built from the problems finished so far (returned if the deadline is reached). */
    @Volatile private var partialResult: SopNavResults? = null

    suspend fun search(plan: SopNavPlan, turns: List<SopClarificationTurn>, attachment: String): SopNavResults {
        var completedSources = emptyList<SopNavSource>()
        partialResult = null
        val started = System.nanoTime()
        val value = withTimeoutOrNull(deadlineMs) {
            searchWithinDeadline(plan, turns, attachment) { completedSources = it }
        }
        currentCoroutineContext().ensureActive()
        trace("rag elapsedMs=${(System.nanoTime()-started)/1_000_000} deadline=${value == null}")
        // 29 Nov 2026: with one problem at a time, problems already answered are kept when the deadline is reached.
        return value ?: partialResult ?: deadlineResult(plan, turns, completedSources)
    }
    /** Background search + re-ranker pairs while the planner runs (see [prefetch]). Errors only end the background work. */
    private suspend fun prefetchStart(original: String, facts: String, stop: java.util.concurrent.atomic.AtomicBoolean,
                                      got: (SopRetrievalLane) -> Unit): kotlinx.coroutines.Job =
        kotlinx.coroutines.CoroutineScope(currentCoroutineContext()).launch {
            val t = System.nanoTime()
            val lane = try { retrieve(facts) } catch (e: CancellationException) { throw e } catch (e: Exception) { null } ?: return@launch
            if (!lane.degraded) got(lane)   // a degraded lane is searched again later, as before
            val q = original.trim()
            val texts = lane.sources.take(LANE_DEPTH).filter { it.passage.isNotBlank() }.map(SopRagAnswer::rerankText).distinct()
            var scored = 0
            for (chunk in texts.chunked(PREFETCH_PAIRS)) {
                if (stop.get()) break
                val ok = try { rerank(chunk.map { q to it }) != null } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
                if (!ok) break
                scored += chunk.size
            }
            trace("rag prefetch lane=${lane.sources.size} pairs=$scored ms=${(System.nanoTime() - t) / 1_000_000}")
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
        /** The worker's own words, searched while the planner ran ([prefetch]); null = not searched yet. */
        var early: SopRetrievalLane? = null
        suspend fun fetch(q: String) {
            currentCoroutineContext().ensureActive()
            if (q.isBlank() || lanes.keys.any { norm(it)==norm(q) }) return
            val laneStarted = System.nanoTime()
            val reused = early != null && q == facts
            val lane = try { early?.takeIf { q == facts } ?: retrieve(q) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { trace("rag retrieval_failed type=${e.javaClass.simpleName}"); SopRetrievalLane(emptyList(),true) }
            trace("perf stage=retrieval ms=${(System.nanoTime() - laneStarted) / 1_000_000} reused=$reused candidates=${lane.sources.size}")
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
        // 29 Nov 2026 (project owner: "searching the guide takes 14-32 s before any AI writes, in Cloud mode too"). The
        // planner is a Gemini call (Nano's accelerator or the network), so the phone's CPU is idle while it runs. In that
        // time the worker's own words are searched (the same retrieve call the app makes after the planner when a concern's
        // search is weak) and the re-ranker reads (question, passage) pairs for those passages: chooseWithConcerns asks for
        // exactly these pairs whenever the passages reach the pool, and gets them from the re-ranker's cache. Nothing is
        // decided early: which lanes are used, the pool, the scores asked for and the ranking are the same code as before.
        val stopEarly = java.util.concurrent.atomic.AtomicBoolean(false)
        val earlyJob = if (prefetch()) prefetchStart(original, facts, stopEarly) { early = it } else null
        // Structured planning (tested on Gemma 3n E2B, 20 Nov 2026): English concern lines. The request type is
        // informational only and never routes clinical behaviour. Replies and reviewed attachment are data.
        calls++
        val plan=SopRagPlan.parse(ask("planning",SopRagPlan.prompt(original,turns.map { it.reply },attachment),PLAN_OUTPUT_TOKENS))
        // The background work stops after its current re-ranker call (at most PREFETCH_PAIRS pairs), so search and
        // re-ranking below never run at the same time as it.
        val joinStarted = System.nanoTime()
        stopEarly.set(true); earlyJob?.join()
        trace("perf stage=prefetch_join ms=${(System.nanoTime() - joinStarted) / 1_000_000} enabled=${earlyJob != null}")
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
        val weak=expanded.isEmpty() || expanded.any { c -> if (lanes[c].isNullOrEmpty()) true else (best[c] ?: 0f) < FALLBACK_SCORE } || alwaysOwnWords()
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
        val rankStarted = System.nanoTime()
        val shortlist=SopRagAnswer.chooseWithConcerns(original,emptyList(),expanded,pool,rerank,SopRagAnswer.SHORTLIST)
        trace("perf stage=shortlist ms=${(System.nanoTime() - rankStarted) / 1_000_000} candidates=${pool.size} concerns=${expanded.size} requestedPairs=${pool.size * (expanded.size + 1)}")
        // A reply to a follow-up question is passed with the question it answers, so "3 days" is not read on its own.
        val told=turns.map { t -> if (t.questions.isNotBlank()) "${t.reply.trim()} (her answer to: ${t.questions.trim()})" else t.reply }
        // 29 Nov 2026 (project owner): two or three problems -> each problem is answered on its own, from the shortlist
        // passages the re-ranker chose for that problem (no picking call: each call now has room for its own passages).
        if (perProblem() && SopProblemAnswers.applies(expanded, shortlist)) {
            val problems = SopProblemAnswers.groups(expanded, shortlist)
            val all = SopProblemAnswers.allPages(problems)
            val displayed = (all + refs).distinctBy(SopRagRetrieval::key)
            snapshot(displayed)
            trace("rag evidence candidates=${pool.size} chosen=${all.size} queries=${lanes.size} weak=$weak context=${contextLimit()} problems=${problems.size}")
            val cards = all.mapIndexed { i, src ->
                val owner = problems.firstOrNull { p -> p.pages.any { SopRagRetrieval.key(it) == SopRagRetrieval.key(src) } }?.name.orEmpty()
                SopEvidenceCard(owner, src.passage.trim(), "", "", listOf(i + 1), src, true)
            }
            val noPage = expanded.filter { c -> problems.none { it.name == c } }
            val lines = all.map { it.passage }
            val missing = SopRagClarify.need(original, said, plan.facts, lines)
            val asked = turns.map { it.questions.trim() }.filter { it.isNotBlank() }
            val lock = Any()
            var work = SopProblemAnswers.Work(original, System.currentTimeMillis(), problems, all, uncovered = noPage, stage = "answering")
            fun publish(change: (SopProblemAnswers.Work) -> SopProblemAnswers.Work): SopProblemAnswers.Work {
                val w = synchronized(lock) { work = change(work); work }
                runCatching { onWork(w) }
                return w
            }
            fun setProblem(i: Int, change: (SopProblemAnswers.Problem) -> SopProblemAnswers.Problem) =
                publish { w -> w.copy(problems = w.problems.mapIndexed { k, p -> if (k == i) change(p) else p }) }
            // The answer from the problems finished so far; unfinished problems are named at the end, not dropped.
            fun build(w: SopProblemAnswers.Work): SopNavResults? {
                val merged = SopProblemAnswers.merge(w.problems)
                if (merged.isBlank()) return null
                val notInSop = noPage + w.problems.filter { it.status == SopProblemAnswers.NOT_FOUND }.map { it.name }
                val late = w.problems.filter { it.status != SopProblemAnswers.DONE && it.status != SopProblemAnswers.NOT_FOUND }.map { it.name }
                val drafted = if (late.isEmpty()) merged else merged + "\n\n" + lateLine(original, late)
                val action = SopProblemAnswers.mostUrgent(w.problems.filter { it.status == SopProblemAnswers.DONE }.map { it.action })
                val d = SopRagDecision.decide(drafted, original, all, missing, SopRagClarify.fixedQuestion(original, missing.dimensions),
                    SopRagClarify.conditionChoices(lines, missing.dimensions), notInSop, asked)
                trace("rag decision kind=${d.kind} why=${d.why} asked=${asked.size} problems_done=${w.problems.count { it.status == SopProblemAnswers.DONE }} late=${late.size}")
                val full = !degraded && !fallback && notInSop.isEmpty() && late.isEmpty()
                return (when (d.kind) {
                    SopRagDecision.Kind.INSUFFICIENT_EVIDENCE -> result("insufficient", displayed, evidenceCount = all.size, cards = cards, uncovered = notInSop)
                    SopRagDecision.Kind.TECHNICAL_FAILURE -> result("sources", displayed, evidenceCount = all.size, cards = cards, uncovered = notInSop)
                    SopRagDecision.Kind.SOURCE_CONFLICT -> result("conflict", displayed, d.answer, evidenceCount = all.size, cards = cards, uncovered = notInSop, conflict = d.conflict)
                    SopRagDecision.Kind.CLARIFY -> result("clarify", displayed, d.answer, evidenceCount = all.size, cards = cards, uncovered = notInSop,
                        followUp = d.question, followUpDimensions = d.dimensions, followUpChoices = d.choices)
                    SopRagDecision.Kind.PARTIAL_ANSWER_WITH_QUESTION -> result("partial_clarify", displayed, d.answer, evidenceCount = all.size, cards = cards, uncovered = notInSop,
                        followUp = d.question)
                    SopRagDecision.Kind.ANSWER -> result(if (full) "answer" else "partial", displayed, d.answer,
                        evidenceCount = all.size, cards = cards, uncovered = notInSop, questionLimit = d.limitReached)
                }).copy(action = action)
            }
            publish { it }
            suspend fun answerOne(i: Int) {
                val p = problems[i]
                setProblem(i) { it.copy(status = SopProblemAnswers.WORKING) }
                val started = System.nanoTime()
                calls++
                val raw = ask("answer_p${i + 1}", SopProblemAnswers.prompt(original, told, p), ANSWER_OUTPUT_TOKENS)
                val failed = raw == null && lastInferFailed
                val (action, drafted) = SopRagAnswer.splitAction(raw?.let(SopRagAnswer::trimLoop).orEmpty())
                // Tag lines (ASK / DIFFERENT / NOT FOUND) are not acted on per problem; the sentence after NOT FOUND is kept.
                val text0 = SopProblemAnswers.renumber(SopRagDecision.tags(drafted).body, p, all)
                val text = if (!citeSupport()) text0 else (SopRagLanguage.style(original)==SopRagLanguage.Style.HINDI_SCRIPT).let { hi -> SopCiteSupport.withoutDelayedReferral(SopCiteSupport.check(text0, all.map(SopRagAnswer::rerankText), hi, rerank), action == SopRagAnswer.ACTION_REFER, hi).text }
                val ok = SopProblemAnswers.cited(text)
                val status = if (ok) SopProblemAnswers.DONE else if (failed || raw == null) SopProblemAnswers.NOT_FINISHED else SopProblemAnswers.NOT_FOUND
                val w = setProblem(i) { it.copy(status = status, answer = if (ok) text else "", action = action,
                    ms = (System.nanoTime() - started) / 1_000_000, by = answeredBy()) }
                trace("rag problem n=${i + 1} status=$status chars=${text.length} ms=${(System.nanoTime() - started) / 1_000_000}")
                build(w)?.let { partialResult = it; runCatching { onPartial(it) } }
            }
            if (parallel()) coroutineScope { problems.indices.forEach { i -> launch { answerOne(i) } } }
            else for (i in problems.indices) answerOne(i)
            val done = publish { it.copy(stage = "merged", merged = SopProblemAnswers.merge(it.problems)) }
            val final = build(done)
            publish { it.copy(stage = "final", finalStatus = final?.status ?: "sources", finalAnswer = final?.answer.orEmpty(),
                action = final?.action.orEmpty(), uncovered = final?.uncovered ?: noPage) }
            return final ?: result(if (done.problems.all { it.status == SopProblemAnswers.NOT_FINISHED }) "deadline" else "sources",
                displayed, evidenceCount = all.size, cards = cards, uncovered = noPage)
        }
        var labelled=if (answerAll()) shortlist else shortlist.take(SopRagAnswer.MAX_PASSAGES)
        if (!answerAll() && shortlist.size > SopRagAnswer.MAX_PASSAGES) {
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
        val raw=ask("answer",SopRagAnswer.prompt(original,told,chosen),ANSWER_OUTPUT_TOKENS)
        val timedOut=raw==null && lastInferFailed
        // 23 Nov 2026: the ACTION line (prompt rule 10) is taken off before the citation checks and shown as a strip.
        val (action,draft0)=SopRagAnswer.splitAction(raw?.let(SopRagAnswer::trimLoop).orEmpty())
        // 30 Nov 2026: points whose cited page does not support them are withheld (SopCiteSupport; one re-ranker call).
        val citeStarted = System.nanoTime()
        val cite=if (!citeSupport()) SopCiteSupport.Result(draft0,0,0) else SopCiteSupport.check(draft0,chosen.map(SopRagAnswer::rerankText),(SopRagLanguage.style(original)==SopRagLanguage.Style.HINDI_SCRIPT),rerank)
        trace("perf stage=citation_check ms=${(System.nanoTime() - citeStarted) / 1_000_000}")
        val drafted=if (!citeSupport()) cite.text else SopCiteSupport.withoutDelayedReferral(cite,action==SopRagAnswer.ACTION_REFER,(SopRagLanguage.style(original)==SopRagLanguage.Style.HINDI_SCRIPT)).text
        trace("rag cite_support checked=${cite.checked} withheld=${cite.withheld}")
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
        val d=SopRagDecision.decide(drafted,original,chosen,missing,SopRagClarify.fixedQuestion(original,missing.dimensions),
            SopRagClarify.conditionChoices(lines,missing.dimensions),uncovered,asked)
        trace("rag decision kind=${d.kind} why=${d.why} asked=${asked.size}")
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
