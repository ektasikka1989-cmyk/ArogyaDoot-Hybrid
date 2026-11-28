import com.example.arfas.*
import kotlinx.coroutines.runBlocking

// 21 Nov 2026: Ask SOP answer design (re-rank -> at most 3 passages -> one Gemma call writes a direct cited answer).
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}
private fun syn(id: String, text: String, page: Int = 1, score: Float = 0.9f) =
    SopNavSource(chunkId = "d$id:$page:1", docId = "d$id", title = "Guide $id", page = page, locator = "", heading = "", passage = text, url = "", score = score)

// The picking call (23 Nov 2026) is recorded separately so the planning/answer prompt order of older checks is unchanged.
private class Run(val r: SopNavResults, val prompts: List<String>, val caps: List<Int>, val reranked: List<Pair<String, String>>, val picks: List<String>)
private fun run(question: String, plan: String, answer: (String) -> String?, lanes: (String) -> List<SopNavSource>,
                rerank: ((List<Pair<String, String>>) -> FloatArray?)? = null, turns: List<SopClarificationTurn> = emptyList(), context: Int = 8192,
                pick: (String) -> String? = { null }): Run {
    val prompts = mutableListOf<String>(); val caps = mutableListOf<Int>(); val seen = mutableListOf<Pair<String, String>>(); val picks = mutableListOf<String>()
    val engine = SopOnDeviceRag(
        infer = { p, cap -> if (p.startsWith(SopRagAnswer.PICK_HEAD)) { picks += p; pick(p) ?: "" } else { prompts += p; caps += cap; if (prompts.size == 1) plan else answer(p) ?: throw RuntimeException("timeout") } },
        retrieve = { q -> SopRetrievalLane(lanes(q)) }, contextLimit = { context },
        rerank = { pairs -> seen += pairs; rerank?.invoke(pairs) })
    return Run(runBlocking { engine.search(SopNavPlan(question), turns, "") }, prompts, caps, seen, picks)
}

fun main() {
    val plan1 = "REQUEST: advice\nSCOPE: in\nCONCERN: heavy bleeding after delivery\nFACT: delivery at home"
    val good = syn("G", "If the mother is using more than five pads a day, refer her urgently. Ask her to begin breastfeeding.", 41, 0.80f)
    val noise = (1..7).map { syn("N$it", "Unrelated guideline text number $it about registers and forms.", it, 0.95f - it * 0.01f) }
    val pool = noise + good

    // 1. At most 3 passages reach Gemma, chosen by the re-ranker, and the worker's question is passed unchanged.
    val q1 = "ghar pe delivery ke baad aurat ka bahut khoon beh raha hai"
    val r1 = run(q1, plan1, { "Refer her urgently and start breastfeeding [1]." }, { pool },
        rerank = { pairs -> FloatArray(pairs.size) { i -> if (pairs[i].second.contains("five pads")) 9f else -3f } })
    val ap = r1.prompts.getOrElse(1) { "" }
    check("max-three-passages", Regex("(?m)^\\[\\d+] \\(").findAll(ap).count() == 3, Regex("(?m)^\\[\\d+] \\(").findAll(ap).count().toString())
    check("reranker-puts-best-first", ap.contains("[1] (Guide G, page 41)"))
    check("question-unchanged", ap.contains("ASHA worker's question: $q1"))
    check("asha-instructions", ap.startsWith("You are helping an ASHA worker"))
    check("answer-status", r1.r.status == "answer", r1.r.status)
    check("answer-text-kept", r1.r.answer == "Refer her urgently and start breastfeeding [1].", r1.r.answer)
    check("cards-numbered-like-prompt", r1.r.cards.size == 3 && r1.r.cards[0].citations == listOf(1) && r1.r.cards[0].source.chunkId == good.chunkId)
    check("reranker-reads-question-and-concern", r1.reranked.any { it.first == q1 } && r1.reranked.any { it.first.startsWith("heavy bleeding after delivery") })
    check("two-model-calls", r1.prompts.size == 2)
    check("answer-allowance-4500", r1.caps.getOrNull(1) == 4500, r1.caps.toString())

    // 1b. Gemma picks from a shortlist of 6: its pick (best first) replaces the re-ranker order; no usable pick keeps the top 3.
    val countP = { r: Run -> Regex("(?m)^\\[\\d+] \\(").findAll(r.prompts.getOrElse(1) { "" }).count() }
    val ranked = { pairs: List<Pair<String, String>> -> FloatArray(pairs.size) { i -> val t = pairs[i].second
        if (t.contains("number 1 ")) 9f else if (t.contains("number 2 ")) 8f else if (t.contains("five pads")) 7f else -3f } }
    val p1 = run(q1, plan1, { "Refer [1]." }, { pool }, rerank = ranked, pick = { "PICK: 3" })
    check("pick-call-made", p1.picks.size == 1 && p1.picks[0].contains("[6] ") && !p1.picks[0].contains("[7] ") && p1.picks[0].contains(q1), p1.picks.size.toString())
    check("pick-keeps-only-picked", countP(p1) == 1 && p1.prompts[1].contains("[1] (Guide G, page 41)"), countP(p1).toString())
    check("pick-cards-match", p1.r.cards.size == 1 && p1.r.cards[0].source.chunkId == good.chunkId)
    val p2 = run(q1, plan1, { "Refer [1]." }, { pool }, rerank = ranked, pick = { "PICK: 3, 1" })
    check("pick-order-best-first", countP(p2) == 2 && p2.prompts[1].contains("[1] (Guide G, page 41)") && p2.prompts[1].contains("[2] (Guide N1, page 1)"))
    val p3 = run(q1, plan1, { "Refer [1]." }, { pool }, rerank = ranked, pick = { "PICK: none" })
    check("pick-none-keeps-top-three", countP(p3) == 3 && p3.prompts[1].contains("[1] (Guide N1, page 1)"))
    val p4 = run(q1, plan1, { "Refer [1]." }, { pool }, rerank = ranked, pick = { "PICK: 9, 0, 3, 3" })
    check("pick-invalid-numbers-ignored", countP(p4) == 1 && p4.prompts[1].contains("[1] (Guide G, page 41)"))
    val p5 = run(q1, plan1, { "Refer [1]." }, { pool }, rerank = ranked, pick = { throw RuntimeException("timeout") })
    check("pick-failure-keeps-top-three", countP(p5) == 3 && p5.r.status == "answer", p5.r.status)
    val p6 = run(q1, plan1, { "Refer [1]." }, { pool.take(3) }, rerank = ranked, pick = { "PICK: 1" })
    check("pick-skipped-for-three-or-fewer", p6.picks.isEmpty() && countP(p6) == 3)
    check("facts-not-in-rerank-query", r1.reranked.none { it.first.contains("delivery at home") })
    // 1c. ACTION line (23 Nov 2026): parsed into the strip, removed from the answer before the citation checks.
    check("action-parse-refer", SopRagAnswer.splitAction("ACTION: REFER TODAY\nRefer her now [1].") == (SopRagAnswer.ACTION_REFER to "Refer her now [1]."))
    check("action-parse-markdown", SopRagAnswer.splitAction("**ACTION:** Care at home\n\nGive ORS [2].").first == SopRagAnswer.ACTION_HOME)
    check("action-missing-keeps-text", SopRagAnswer.splitAction("Give ORS [2].") == ("" to "Give ORS [2]."))
    check("action-only-near-top", SopRagAnswer.splitAction("a [1]\nb [1]\nc [1]\nACTION: REFER TODAY").first == "")
    check("action-rule-in-prompt", r1.prompts.getOrElse(1) { "" }.contains("ACTION: followed by exactly one of REFER TODAY"))
    val ra = run(q1, plan1, { "ACTION: REFER TODAY\nRefer her urgently and start breastfeeding [1]." }, { pool },
        rerank = { pairs -> FloatArray(pairs.size) { i -> if (pairs[i].second.contains("five pads")) 9f else -3f } })
    check("action-reaches-results", ra.r.action == SopRagAnswer.ACTION_REFER && ra.r.status == "answer", ra.r.action + "/" + ra.r.status)
    check("action-not-in-answer", !ra.r.answer.contains("ACTION") && ra.r.answer.contains("Refer her urgently"), ra.r.answer)
    // 1d. Check online (24 Nov 2026, gap F5): only lines citing a passage that was sent are shown.
    check("online-keeps-cited", SopRagAnswer.onlineCited("Refer today [1].\nGive ORS [2].", 3) == "Refer today [1].\nGive ORS [2].")
    check("online-drops-uncited", SopRagAnswer.onlineCited("Refer today [1].\nAlso eat well.", 3) == "Refer today [1].")
    check("online-strips-bad-numbers", SopRagAnswer.onlineCited("Refer today [1, 7].\nRest [9].", 3) == "Refer today [1].")
    check("online-keeps-headings", SopRagAnswer.onlineCited("Danger signs:\n- Fever [2]", 2) == "Danger signs:\n- Fever [2]")
    check("online-none-cited-empty", SopRagAnswer.onlineCited("Drink water.\nRest [5].", 3) == "")
    // 2. Without the re-ranker (not verified yet on this phone) the retrieval order is kept, still at most 3.
    val r2 = run(q1, plan1, { "Refer [1]." }, { pool }, rerank = null)
    val ap2 = r2.prompts.getOrElse(1) { "" }
    check("fallback-lane-order", ap2.contains("[1] (Guide N1, page 1)") && Regex("(?m)^\\[\\d+] \\(").findAll(ap2).count() == 3)

    // 3. Small context: the allowance is clamped to the room left, never a failed call.
    val r3 = run(q1, plan1, { "Refer [1]." }, { pool }, context = 4096)
    check("allowance-clamped-to-context", (r3.caps.getOrNull(1) ?: 0) in 64..4000, r3.caps.toString())
    check("small-context-still-answers", r3.r.status == "answer", r3.r.status)

    // 4. A repetition loop is cut; the useful text before it is kept.
    val loop = "Refer the mother urgently to the hospital [1].\n" + "Ask the mother to begin breastfeeding now please [1].\n".repeat(4)
    val r4 = run(q1, plan1, { loop }, { listOf(good) })
    check("loop-trimmed", r4.r.answer.startsWith("Refer the mother urgently") && Regex("begin breastfeeding").findAll(r4.r.answer).count() <= 2, r4.r.answer)
    check("loopcut-yes-no", SopRagAnswer.loopCut("The answer is: Yes/No Yes/No Yes/No Yes/No Yes/No Yes/No Yes/No") > 0)
    check("loopcut-leaves-normal-text", SopRagAnswer.loopCut("1. Refer urgently [1].\n2. Give ORS after each loose stool [2].\n3. Continue feeding [2].") == -1)

    // 5. Technical failure: never an empty screen, never a question to the worker.
    val r5 = run(q1, plan1, { null }, { listOf(good) })
    check("timeout-shows-passages", r5.r.status == "deadline" && r5.r.cards.isNotEmpty() && r5.r.followUp.isBlank(), r5.r.status)

    // 6. App-established missing measure: the answer is shown AND the fixed follow-up is attached.
    val dose = syn("C", "For infants 2 to 12 months give 2.5 ml. For children 1 to 3 years give 5 ml.")
    val dosePlan = "REQUEST: advice\nSCOPE: in\nCONCERN: paracetamol dose for child\nFACT: child has fever"
    val r6 = run("How much paracetamol should I give the child?", dosePlan, { "It depends on age: 2.5 ml for 2-12 months, 5 ml for 1-3 years [1]." }, { listOf(dose) })
    check("clarify-with-answer", r6.r.status == "clarify" && r6.r.answer.isNotBlank() && r6.r.followUp == "How old is the patient?", r6.r.status + " " + r6.r.followUp)
    val r6b = run("How much paracetamol should I give the child?", dosePlan, { "5 ml [1]." }, { listOf(dose) },
        turns = listOf(SopClarificationTurn("How old is the patient?", "3 years")))
    check("reply-passed-to-gemma", r6b.prompts.getOrElse(1) { "" }.contains("She later added: 3 years"))
    check("no-repeat-question", r6b.r.followUp.isBlank())
    val r6c = run("3 saal ke bacche ko paracetamol kitna dena hai", dosePlan, { "5 ml [1]." }, { listOf(dose) })
    check("no-question-when-age-given", r6c.r.followUp.isBlank(), r6c.r.followUp)

    // 7. Planner says out of scope: the search still runs.
    val r7 = run("cricket score kya hai", "REQUEST: other\nSCOPE: out\nCONCERN: none", { "x" }, { pool })
    // 21 Nov 2026 (owner: no gates): the planner's "not health" no longer stops the search.
    check("out-of-scope-not-a-gate", r7.r.status != "out_of_scope", r7.r.status)

    // 8. Nothing retrieved.
    val r8 = run(q1, plan1, { "x" }, { emptyList() })
    check("insufficient", r8.r.status == "insufficient" || r8.r.status == "search_limited", r8.r.status)

    // 9. Multiple concerns: a concern that gets no passage of its own is named and the answer is marked partial.
    val plan2 = "REQUEST: advice\nSCOPE: in\nCONCERN: diarrhoea in child\nCONCERN: fever in child\nFACT: child is 2 years old"
    val dia = syn("D", "Give ORS solution after each loose stool and continue feeding.")
    val r9 = run("bacche ko dast aur bukhar hai", plan2, { "Give ORS [1]." }, { listOf(dia) },
        rerank = { pairs -> FloatArray(pairs.size) { 1f } })
    check("uncovered-concern-named", r9.r.uncovered == listOf("fever in child") && r9.r.status == "partial_clarify" && r9.r.followUp.isNotBlank(), r9.r.uncovered.toString() + " " + r9.r.status + " " + r9.r.interpretation)
    check("cards-labelled-by-concern", r9.r.cards.firstOrNull()?.concern == "diarrhoea in child", r9.r.cards.firstOrNull()?.concern.orEmpty())

    // 10. Clarification decision layer (21 Nov 2026 spec): scripted state transitions.
    val pA = syn("A", "For children below 2 months give 1 tablet. For children 2 months to 12 months give 2 tablets.", 10)
    val pB = syn("B", "Refer urgently if there is chest indrawing.", 20)
    val pC = syn("C", "Give the first dose and inform the ANM.", 30)
    val five = listOf(pB, pC, pA) + noise.take(2)
    val none = SopRagClarify.Need(false, emptyList())
    fun dec(raw: String, original: String = "bachhe ki saans tez hai", need: SopRagClarify.Need = none, uncovered: List<String> = emptyList(),
            asked: List<String> = emptyList(), choices: List<String> = emptyList()) =
        SopRagDecision.decide(raw, original, five, need, SopRagClarify.fixedQuestion(original, need.dimensions), choices, uncovered, asked)
    check("d-clear-no-question", dec("Refer urgently if there is chest indrawing [1].").let { it.kind == SopRagDecision.Kind.ANSWER && it.question.isBlank() })
    val two = "If chest indrawing: refer urgently [1].\nIf fast breathing only: first dose, inform ANM [2].\nASK: Kya bachhe ki pasli chalti hai? | Haan | Nahi"
    // Gemma-written ASK lines are removed and ignored (owner decision, 21 Nov 2026).
    dec(two).let { check("d-gemma-ask-ignored", it.kind == SopRagDecision.Kind.ANSWER && it.question.isBlank() && !it.answer.contains("ASK"), it.toString()) }
    val needQ = SopRagClarify.Need(true, listOf("time"))
    check("d-no-repeat", dec("Give tablets [3].", "how many tablets should I give?", need = needQ, asked = listOf("How old is the patient?")).kind == SopRagDecision.Kind.ANSWER)
    check("d-limit", dec("Give tablets [3].", "how many tablets should I give?", need = needQ, asked = listOf("q one?", "q two?")).let { it.kind == SopRagDecision.Kind.ANSWER && it.limitReached })
    check("d-conflict-two-documents", dec("Refer [1]. Treat at home [2].\nDIFFERENT: [1] [2]").let { it.kind == SopRagDecision.Kind.SOURCE_CONFLICT && it.conflict == listOf(1, 2) && !it.answer.contains("DIFFERENT") })
    val sameDoc = listOf(pB, pB.copy(chunkId = "dB:21:1", page = 21)) + noise.take(3)
    check("d-conflict-same-document-ignored", SopRagDecision.decide("A [1]. B [2].\nDIFFERENT: [1] [2]", "q", sameDoc, none, "", emptyList(), emptyList(), emptyList()).kind == SopRagDecision.Kind.ANSWER)
    check("d-not-found", dec("NOT FOUND: The guidelines found do not cover this.").kind == SopRagDecision.Kind.INSUFFICIENT_EVIDENCE)
    check("d-not-found-with-citations-ignored", dec("Refer [1].\nNOT FOUND: nothing").kind == SopRagDecision.Kind.ANSWER)
    dec("Give ORS [1].", uncovered = listOf("fever in child")).let { check("d-partial-asks-once", it.kind == SopRagDecision.Kind.PARTIAL_ANSWER_WITH_QUESTION && it.question.startsWith("Iske baare"), it.toString()) }
    check("d-partial-not-repeated", dec("Give ORS [1].", uncovered = listOf("fever in child"), asked = listOf(SopRagDecision.describeQuestion("bachhe ki saans tez hai"))).kind == SopRagDecision.Kind.ANSWER)
    val needT = SopRagClarify.Need(true, listOf("time"))
    dec("Give tablets [3].", "how many tablets should I give?", need = needT, choices = SopRagClarify.conditionChoices(listOf(pA.passage), listOf("time"))).let {
        check("d-measure-question-app-established", it.kind == SopRagDecision.Kind.CLARIFY && it.question == "How old is the patient?", it.toString())
        check("d-choices-from-passages", it.choices.size == 2 && it.choices.any { c -> c.contains("below 2 months") }, it.choices.toString())
    }
    check("d-uncited-not-shown", dec("Here's how to answer the ASHA worker's question based on the guidelines.").let { it.kind == SopRagDecision.Kind.TECHNICAL_FAILURE && it.answer.isBlank() })
    check("d-empty-is-technical", dec("").kind == SopRagDecision.Kind.TECHNICAL_FAILURE)
    // Engine: the decision is applied and the reply goes back with the question it answers.
    val r10 = run("bachhe ki saans tez hai", plan1, { two }, { pool }, rerank = { pairs -> FloatArray(pairs.size) { 1f } })
    check("engine-gemma-ask-not-shown", r10.r.status != "clarify" && r10.r.followUp.isBlank() && !r10.r.answer.contains("ASK"), r10.r.status + " " + r10.r.followUp)
    val t10 = listOf(SopClarificationTurn("Kya bachhe ki pasli chalti hai?", "Nahi"))
    val r10b = run("bachhe ki saans tez hai", plan1, { two }, { pool }, rerank = { pairs -> FloatArray(pairs.size) { 1f } }, turns = t10)
    check("engine-reply-with-question", r10b.prompts.getOrElse(1) { "" }.contains("She later added: Nahi (her answer to: Kya bachhe ki pasli chalti hai?)"))
    check("engine-retrieval-reruns-after-reply", r10b.prompts.size == 2 && r10b.prompts[0].contains("Nahi"))
    check("engine-no-question-after-reply", r10b.r.status != "clarify", r10b.r.status)
    val r11 = run("bachhe ki saans tez hai", plan1, { "Refer [1]. Home care [2].\nDIFFERENT: [1] [2]" }, { pool }, rerank = { pairs -> FloatArray(pairs.size) { 1f } })
    check("engine-conflict", r11.r.status == "conflict" && r11.r.conflict == listOf(1, 2), r11.r.status)
    val r12 = run("tyre puncture kaise theek karein", plan1, { "NOT FOUND: The guidelines found do not cover this." }, { pool }, rerank = { pairs -> FloatArray(pairs.size) { 1f } })
    check("engine-insufficient-no-advice", r12.r.status == "insufficient" && r12.r.answer.isBlank() && r12.r.cards.isNotEmpty(), r12.r.status)

    // Screen 7: a corrected interpretation is a reply without a question; it reaches the planner and the answer, and is not counted as a question.
    val r13 = run("bachhe ki saans tez hai", plan1, { "Refer [1]." }, { pool }, rerank = { pairs -> FloatArray(pairs.size) { 1f } },
        turns = listOf(SopClarificationTurn("", "I mean: fast breathing in a 2 year old child")))
    check("correction-reaches-planner-and-answer", r13.prompts[0].contains("I mean: fast breathing") && r13.prompts.getOrElse(1) { "" }.contains("She later added: I mean: fast breathing in a 2 year old child"))
    check("plan-parses-markdown", SopRagPlan.parse("**REQUEST:** advice\n**SCOPE:** in\n- **CONCERN:** fast breathing in child").concerns == listOf("fast breathing in child"))
    check("limit-counts-only-applicability", dec("Give ORS [1].", uncovered = listOf("fever"), asked = listOf("q one?", "q two?")).kind == SopRagDecision.Kind.PARTIAL_ANSWER_WITH_QUESTION)

    // Parts on tap (21 Nov 2026): same passages and question tail as the answer prompt; uncited lines and NONE are not shown.
    val sp = SopRagAnswer.sectionPrompt(SopRagAnswer.SECTION_DANGER, q1, emptyList(), listOf(good))
    val ap1 = SopRagAnswer.prompt(q1, emptyList(), listOf(good))
    check("section-same-passages-and-question", sp.endsWith(ap1.removePrefix(SopRagAnswer.INSTRUCTIONS)) && sp.contains("danger signs"))
    check("section-answer-prompt-unchanged", ap1.startsWith(SopRagAnswer.INSTRUCTIONS) && SopRagAnswer.INSTRUCTIONS.endsWith("Keep the answer short and clear: a few sentences or a short numbered list."))
    check("section-none", SopRagAnswer.sectionLines("NONE", 5).isEmpty() && SopRagAnswer.sectionLines("**NONE.**", 5).isEmpty())
    check("section-cited-lines-only", SopRagAnswer.sectionLines("Danger signs:\n- Severe headache [3]\nI think rest helps\n2. Fits [3]\n- Bad [9]", 5) == "- Severe headache [3]\n- Fits [3]",
        SopRagAnswer.sectionLines("Danger signs:\n- Severe headache [3]\nI think rest helps\n2. Fits [3]\n- Bad [9]", 5))

    // Notebook (21 Nov 2026): append-only lines merged per question; scrubbed; trimmed to the last MAX questions.
    run {
        val r = SopNavResults(original = "Call 9876543210 about Sita fever", clarification = "", groups = emptyList(), answer = "Refer to PHC [1]", answeredBy = "On this phone")
        val clean: (String) -> String = { ArogyaOnlinePolicy.scrubGeneric(it).replace("Sita", "[removed]") }
        val a = SopNotebook.answerLine(5L, r, clean)
        val sct = SopNotebook.sectionLine(5L, SopRagAnswer.SECTION_DANGER, "- Fits [1]", "phone", clean)
        val e = SopNotebook.parse(listOf(a, "garbage", sct)).single()
        check("notebook-merge", e.answer == "Refer to PHC [1]" && e.sections[SopRagAnswer.SECTION_DANGER] == "- Fits [1]", e.toString())
        check("notebook-scrub", !e.question.contains("9876543210") && !e.question.contains("Sita"), e.question)
        val many = (1L..305L).map { SopNotebook.answerLine(it, r, clean) } + SopNotebook.sectionLine(1L, "danger", "x [1]", "", clean) + SopNotebook.sectionLine(305L, "danger", "y [1]", "", clean)
        val kept = SopNotebook.parse(SopNotebook.trim(many))
        check("notebook-trim", kept.size == SopNotebook.MAX && kept.first().id == 305L && kept.last().id == 6L && kept.first().sections.isNotEmpty())
        val rated = SopNotebook.parse(listOf(a, sct, SopNotebook.ratingLine(5L, false, "wrong age 9876543210", clean))).single()
        check("notebook-rating", rated.rating == "down" && rated.ratingNote.startsWith("wrong age") && !rated.ratingNote.contains("9876543210") && rated.sections.size == 1, rated.toString())
        check("notebook-rating-not-a-question", SopNotebook.trim(listOf(a, SopNotebook.ratingLine(5L, true, "", clean)), 1).size == 2)
        check("notebook-export", SopNotebook.exportText(listOf(e)) { "t" }.contains("Danger signs:"))
    }

    // Clarification audit (21 Nov 2026): ask only when needed; clean answer chips.
    check("clarify-hyphen-age-known", SopRagClarify.knownDimensions("my 10-year-old boy").contains("time"))
    check("clarify-devanagari-digits-known", SopRagClarify.knownDimensions("२ साल का बच्चा").contains("time"))
    check("clarify-no-ask-when-age-given", !SopRagClarify.need("10-year-old boy, how much paracetamol?", emptyList(), emptyList(),
        listOf("Children below 5 years: 2.5 ml", "Children aged 5 to 10 years: 5 ml")).ask)
    check("clarify-asks-when-age-missing", SopRagClarify.need("how much paracetamol?", emptyList(), emptyList(),
        listOf("Children below 5 years: 2.5 ml", "Children aged 5 to 10 years: 5 ml")).ask)
    val chips = SopRagClarify.conditionChoices(listOf("Paracetamol to be repeated every 6 hours for 3 days. Children (6-59 months) and children, 5–10 years", "Children 6–59 months"), listOf("time"))
    check("clarify-chips-clean", chips.none { it.contains("every") || it.startsWith("ated") || it.contains("(") || it.startsWith("for ") } &&
        chips.count { it.lowercase().replace('–', '-').replace(" ", "").contains("6-59months") } == 1, chips.toString())

    println("RESULT pass=$pass fail=$fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
