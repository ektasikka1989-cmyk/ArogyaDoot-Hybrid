import com.example.arfas.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

// 29 Nov 2026: Ask SOP answers a question with 2-3 problems one problem at a time (SopProblemAnswers).
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}
private fun syn(id: String, text: String, page: Int = 1, score: Float = 0.9f) =
    SopNavSource(chunkId = "d$id:$page:1", docId = "d$id", title = "Guide $id", page = page, locator = "", heading = "", passage = text, url = "", score = score)

private class Run(val r: SopNavResults, val stages: List<String>, val works: List<SopProblemAnswers.Work>, val answerPrompts: List<String>)

private val FEVER = syn("F", "Fever in a child: give paracetamol as per age and refer if fever lasts more than 7 days.", 64, 0.92f)
private val FEVER2 = syn("F2", "Managing fever: feed the child during illness and give extra fluids.", 65, 0.91f)
private val VOMIT = syn("V", "A child who vomits everything has a general danger sign and must be referred to hospital.", 14, 0.90f)
private val VOMIT2 = syn("V2", "Signs of dehydration in a child with vomiting: give ORS in small sips.", 26, 0.89f)
private val FEED = syn("D", "Not able to drink or breastfeed is a general danger sign: refer the child urgently.", 22, 0.88f)
private val FEED2 = syn("D2", "Counsel the mother on feeding a sick child; continue breastfeeding.", 27, 0.87f)
private val PLAN3 = "REQUEST: advice\nSCOPE: in\nCONCERN: fever in a child\nCONCERN: child vomiting\nCONCERN: child not drinking milk"

private fun lanes(q: String): List<SopNavSource> = when {
    q.startsWith("fever") -> listOf(FEVER, FEVER2)
    q.startsWith("child vomiting") -> listOf(VOMIT, VOMIT2)
    q.startsWith("child not drinking") -> listOf(FEED, FEED2)
    else -> listOf(FEVER, VOMIT, FEED)
}
/** Re-ranker: a passage scores high for the concern whose words it shares. */
private fun rr(pairs: List<Pair<String, String>>) = FloatArray(pairs.size) { i ->
    val (q, p) = pairs[i]; val t = p.lowercase()
    when {
        q.startsWith("fever") && t.contains("fever") -> 8f
        q.startsWith("child vomiting") && t.contains("vomit") -> 8f
        q.startsWith("child not drinking") && (t.contains("drink") || t.contains("feeding")) -> 8f
        else -> -4f
    }
}

private fun run(question: String, perProblem: Boolean, parallel: Boolean = false, deadline: Long = 60_000L, answerAll: Boolean = false,
                answer: suspend (String) -> String?): Run {
    val stages = mutableListOf<String>(); val works = mutableListOf<SopProblemAnswers.Work>(); val ap = mutableListOf<String>()
    var planned = false
    val engine = SopOnDeviceRag(
        infer = { p, _ ->
            when {
                p.startsWith(SopRagAnswer.PICK_HEAD) -> { synchronized(stages) { stages += "pick" }; "PICK: 1, 2, 3" }
                !planned -> { planned = true; synchronized(stages) { stages += "plan" }; PLAN3 }
                else -> { synchronized(stages) { stages += "answer"; ap += p }; answer(p) }
            }
        },
        retrieve = { q -> SopRetrievalLane(lanes(q), best = 0.95f) }, contextLimit = { 4000 }, deadlineMs = deadline,
        rerank = { pairs -> rr(pairs) }, perProblem = { perProblem }, parallel = { parallel }, answerAll = { answerAll }, answeredBy = { "Gemini Nano (test)" },
        onWork = { w -> synchronized(works) { works += w } })
    return Run(runBlocking { engine.search(SopNavPlan(question), emptyList(), "") }, stages, works, ap)
}

/** A fake model that answers the part named in "Answer ONLY this part of her question now: ...", citing passage 1. */
private fun partAnswer(p: String): String {
    val part = Regex("Answer ONLY this part of her question now: (.*?)\\. Her other").find(p)?.groupValues?.get(1).orEmpty()
    val action = if (part.contains("vomit") || part.contains("drink")) "REFER TODAY" else "CARE AT HOME"
    return "ACTION: $action\nFor $part, follow the guideline [1]. See also [2]."
}

fun main() {
    // ---- pure parts ----
    val labelled = listOf(FEVER to "fever", VOMIT to "vomit", FEVER2 to "fever", VOMIT2 to "vomit")
    check("applies-two-problems", SopProblemAnswers.applies(listOf("fever", "vomit"), labelled))
    check("not-for-one-problem", !SopProblemAnswers.applies(listOf("fever"), labelled.take(1)))
    check("not-without-labels", !SopProblemAnswers.applies(listOf("fever", "vomit"), listOf(FEVER to "", VOMIT to "")))
    val g = SopProblemAnswers.groups(listOf("fever", "vomit", "cough"), labelled)
    check("groups-in-worker-order", g.map { it.name } == listOf("fever", "vomit"), g.map { it.name }.toString())
    check("group-pages", g[0].pages == listOf(FEVER, FEVER2) && g[1].pages == listOf(VOMIT, VOMIT2))
    val all = SopProblemAnswers.allPages(g)
    check("all-pages-order", all == listOf(FEVER, FEVER2, VOMIT, VOMIT2))
    check("renumber-second-problem", SopProblemAnswers.renumber("Refer [1]. Give ORS [2]. Both [1, 2].", g[1], all) == "Refer [3]. Give ORS [4]. Both [3, 4].",
        SopProblemAnswers.renumber("Refer [1]. Give ORS [2]. Both [1, 2].", g[1], all))
    check("renumber-unknown-removed", SopProblemAnswers.renumber("Text [7].", g[1], all) == "Text.", SopProblemAnswers.renumber("Text [7].", g[1], all))
    check("renumber-devanagari-digits", SopProblemAnswers.renumber("रेफर करें [१]।", g[1], all) == "रेफर करें [3]।", SopProblemAnswers.renumber("रेफर करें [१]।", g[1], all))
    check("most-urgent", SopProblemAnswers.mostUrgent(listOf("home", "refer", "info")) == "refer" && SopProblemAnswers.mostUrgent(listOf("info", "anm")) == "anm")
    val merged = SopProblemAnswers.merge(listOf(g[0].copy(status = SopProblemAnswers.DONE, answer = "A [1]."),
        g[1].copy(status = SopProblemAnswers.NOT_FOUND)))
    check("merge-done-only", merged == "**1. Fever**\nA [1].", merged)
    val p = SopProblemAnswers.prompt("bacche ko bukhar hai", emptyList(), g[1])
    check("prompt-is-app-prompt-plus-one-line", p.startsWith(SopRagAnswer.prompt("bacche ko bukhar hai", emptyList(), g[1].pages)) &&
        p.endsWith("Rule 4 applies to this part only."))
    check("prompt-has-only-its-passages", p.contains("[1] (Guide V, page 14)") && p.contains("[2] (Guide V2, page 26)") && !p.contains("Guide F,"))

    // ---- engine: three problems, one at a time (offline, one after another) ----
    val q = "बच्चे को बुखार है, उल्टी हो रही है और वह दूध भी नहीं पी रहा।"
    val r = run(q, perProblem = true) { partAnswer(it) }
    check("no-picking-call", "pick" !in r.stages, r.stages.toString())
    check("one-answer-call-per-problem", r.stages == listOf("plan", "answer", "answer", "answer"), r.stages.toString())
    check("each-call-answers-its-part", r.answerPrompts.map { Regex("part of her question now: (.*?)\\.").find(it)?.groupValues?.get(1) } ==
        listOf("fever in a child", "child vomiting", "child not drinking milk"))
    check("each-call-fits-nano", r.answerPrompts.all { SopRagTokens.estimate(it) < 4000 - 64 })
    check("status-answer", r.r.status == "answer", r.r.status)
    check("three-sections", Regex("(?m)^\\*\\*[123]\\. ").findAll(r.r.answer).count() == 3, r.r.answer)
    check("citations-renumbered", r.r.answer.contains("For child vomiting, follow the guideline [3]") &&
        r.r.answer.contains("For child not drinking milk, follow the guideline [5]"), r.r.answer)
    check("cards-match-numbers", r.r.cards.size == 6 && r.r.cards.mapIndexed { i, c -> c.citations == listOf(i + 1) }.all { it } &&
        r.r.cards[2].source == VOMIT && r.r.cards[2].concern == "child vomiting")
    check("action-most-urgent", r.r.action == SopRagAnswer.ACTION_REFER, r.r.action)
    check("action-line-not-in-answer", !r.r.answer.contains("ACTION:"))
    val w = r.works.last()
    check("notebook-final", w.stage == "final" && w.finalStatus == "answer" && w.statement == q && w.problems.all { it.status == SopProblemAnswers.DONE })
    check("notebook-per-problem", w.problems.map { it.by }.all { it == "Gemini Nano (test)" } && w.problems[1].answer.contains("[3]"))
    check("notebook-shows-progress", r.works.any { it.problems[0].status == SopProblemAnswers.DONE && it.problems[2].status == SopProblemAnswers.WAITING })
    check("notebook-json", SopProblemAnswers.toJson(w).getJSONArray("problems").length() == 3)

    // ---- the same question with the switch off: the main app's single combined answer, unchanged ----
    val off = run(q, perProblem = false) { "ACTION: REFER TODAY\nRefer the child [1]." }
    check("switch-off-picks-and-answers-once", off.stages == listOf("plan", "pick", "answer"), off.stages.toString())
    check("switch-off-no-notebook", off.works.isEmpty())
    check("switch-off-three-passages", off.r.cards.size == 3)

    // ---- one answer from the whole shortlist (29 Nov 2026 default): no picking call, all 6 passages numbered 1..6 ----
    val all6 = run(q, perProblem = false, answerAll = true) { "ACTION: REFER TODAY\nRefer the child [1]. Give ORS [4]." }
    check("all6-no-pick", all6.stages == listOf("plan", "answer"), all6.stages.toString())
    check("all6-six-passages", all6.r.cards.size == 6 && all6.answerPrompts.single().contains("[6] ("), all6.r.cards.size.toString())
    check("all6-fits-nano", SopRagTokens.estimate(all6.answerPrompts.single()) < 4000 - 64)
    check("all6-answer", all6.r.status == "answer" && all6.r.answer.contains("[4]"), all6.r.status)
    // per-problem wins over answerAll when both are on (2+ problems)
    val both = run(q, perProblem = true, answerAll = true) { partAnswer(it) }
    check("per-problem-first", both.stages == listOf("plan", "answer", "answer", "answer"), both.stages.toString())

    // ---- a problem whose answer cites nothing is named as not found; the others are kept ----
    val nf = run(q, perProblem = true) { pr -> if (pr.contains("now: child vomiting")) "NOT FOUND: the passages do not cover this." else partAnswer(pr) }
    check("uncited-problem-not-shown", Regex("(?m)^\\*\\*").findAll(nf.r.answer).count() == 2 && !nf.r.answer.contains("vomiting, follow"), nf.r.answer)
    check("uncited-problem-uncovered", nf.r.uncovered == listOf("child vomiting"), nf.r.uncovered.toString())
    check("uncited-problem-status", nf.works.last().problems[1].status == SopProblemAnswers.NOT_FOUND)

    // ---- time limit: problems already answered are kept and the late one is named ----
    val late = run(q, perProblem = true, deadline = 1500L) { pr -> if (pr.contains("now: child not drinking")) { delay(5000); partAnswer(pr) } else partAnswer(pr) }
    check("deadline-keeps-finished", late.r.answer.contains("**1. Fever in a child**") && late.r.answer.contains("**2. Child vomiting**"), late.r.status + " " + late.r.answer)
    check("deadline-names-late-problem", late.r.answer.contains("समय पूरा होने से इसका जवाब नहीं बन पाया: child not drinking milk"), late.r.answer)
    check("deadline-status-partial", late.r.status == "partial", late.r.status)

    // ---- online: problems answered at the same time ----
    val t0 = System.currentTimeMillis()
    val par = run(q, perProblem = true, parallel = true) { pr -> delay(400); partAnswer(pr) }
    val ms = System.currentTimeMillis() - t0
    check("parallel-same-answer", par.r.answer == r.r.answer, par.r.answer)
    check("parallel-faster", ms < 1100, "ms=$ms")

    // ---- answer prompt V2 (29 Nov 2026): app names the answer language; V1 unchanged when off ----
    val pages = listOf(FEVER, VOMIT)
    val v1 = SopRagAnswer.prompt("bacche ko bukhar hai", emptyList(), pages)
    SopRagAnswer.useV2 = true
    val v2hi = SopRagAnswer.prompt("बच्चे को बुखार है", emptyList(), pages)
    val v2rh = SopRagAnswer.prompt("Bacche ko bukhar hai aur ulti ho rahi hai", emptyList(), pages)
    SopRagAnswer.useV2 = false
    check("v1-unchanged-when-off", v1 == SopRagAnswer.promptV1("bacche ko bukhar hai", emptyList(), pages) && v1.startsWith(SopRagAnswer.INSTRUCTIONS))
    check("v2-hindi-language", v2hi.startsWith(SopRagAnswer.INSTRUCTIONS_V2) && v2hi.endsWith("numbered points in Hindi, in Devanagari script."), v2hi.takeLast(80))
    check("v2-roman-hindi-language", v2rh.contains("in Roman Hindi"), v2rh.takeLast(120))
    check("v2-same-passages", v2hi.contains("[1] (Guide F, page 64)") && v2hi.contains("[2] (Guide V, page 14)"))
    check("section-prompt-stays-v1", run { SopRagAnswer.useV2 = true; val p = SopRagAnswer.sectionPrompt(SopRagAnswer.SECTION_DANGER, "q", emptyList(), pages); SopRagAnswer.useV2 = false; !p.contains("Steps:") })

    println("RESULT pass=$pass fail=$fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
