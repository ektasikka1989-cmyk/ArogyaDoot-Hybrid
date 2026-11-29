import com.example.arfas.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking

// 29 Nov 2026: (1) the worker's own words are searched and their re-ranker pairs read while the planner runs, with the
// same results as without; (2) prompt V2 with the SICK NOW line: REFER TODAY on a question with no sick patient is Information.
private var pass = 0; private var fail = 0
private fun check(n: String, ok: Boolean, d: String = "") { if (ok) { pass++; println("PASS $n") } else { fail++; println("FAIL $n $d") } }
private fun src(id: String, text: String, page: Int) =
    SopNavSource(chunkId = "d$id:$page:1", docId = "d$id", title = "Guide $id", page = page, locator = "", heading = "", passage = text, url = "", score = 0.8f)

private val A = src("A", "Fever in a child: give paracetamol as per age and refer if fever lasts more than 7 days.", 64)
private val B = src("B", "A child who vomits everything has a general danger sign and must be referred.", 14)
private val C = src("C", "Signs of dehydration: give ORS in small sips.", 26)
private val D = src("D", "Feed the child during illness and give extra fluids.", 65)
private val E = src("E", "Not able to drink is a danger sign: refer urgently.", 22)
private const val Q = "Child has fever and vomiting, what to do?"
private const val PLAN = "REQUEST: advice\nSCOPE: in\nCONCERN: fever in a child\nCONCERN: child vomiting"

private class Out(val r: SopNavResults, val retrieves: List<String>, val computed: List<Pair<String, String>>, val duringPlan: Int, val trace: List<String>)

private fun run(prefetch: Boolean, planMs: Long, best: Float): Out {
    val retrieves = mutableListOf<String>(); val computed = mutableListOf<Pair<String, String>>(); val cache = HashMap<Pair<String, String>, Float>()
    val trace = mutableListOf<String>()
    var planning = false; var duringPlan = 0
    val engine = SopOnDeviceRag(
        infer = { p, _ ->
            if (p.contains("CONCERN") && !p.contains("Guideline passages")) { planning = true; delay(planMs); planning = false; PLAN }
            else "1. Give paracetamol as per age [1].\n2. Give ORS in small sips [2]."
        },
        retrieve = { q -> synchronized(retrieves) { retrieves += q }; delay(5)
            SopRetrievalLane(when { q.startsWith("fever") -> listOf(A, D); q.startsWith("child vomiting") -> listOf(B, C); else -> listOf(A, B, E) }, false, best) },
        trace = { synchronized(trace) { trace += it } },
        contextLimit = { 4000 }, deadlineMs = 60_000L,
        rerank = { pairs -> FloatArray(pairs.size) { i ->
            val k = pairs[i]
            synchronized(cache) { cache.getOrPut(k) { computed += k; if (planning) duringPlan++; (k.first.length * 31 + k.second.length * 7 % 23).toFloat() % 17f } }
        } },
        answerAll = { true }, prefetch = { prefetch })
    val r = runBlocking { engine.search(SopNavPlan(Q), emptyList(), "") }
    return Out(r, retrieves, computed, duringPlan, trace)
}

private fun same(a: SopNavResults, b: SopNavResults) = a.answer == b.answer && a.status == b.status && a.action == b.action &&
    a.cards.map { it.source.chunkId to it.concern } == b.cards.map { it.source.chunkId to it.concern } &&
    a.groups.flatMap { g -> g.passages.map { it.chunkId } } == b.groups.flatMap { g -> g.passages.map { it.chunkId } }

fun main() {
    // Weak concern search (best E5 0.5 < 0.86): the worker's own words are searched as a lane, as before.
    val off = run(prefetch = false, planMs = 200, best = 0.5f)
    val on = run(prefetch = true, planMs = 200, best = 0.5f)
    check("weak-same-result", same(off.r, on.r), "${off.r.answer} | ${on.r.answer}")
    check("weak-own-words-searched-once", on.retrieves.count { !it.startsWith("fever") && !it.startsWith("child vomiting") } == 1, on.retrieves.toString())
    check("weak-same-pairs-asked", off.computed.toSet() == on.computed.toSet(), "${off.computed.size} vs ${on.computed.size}")
    check("weak-no-pair-read-twice", on.computed.size == on.computed.toSet().size)
    check("weak-pairs-read-during-planning", on.duringPlan > 0 && off.duringPlan == 0, "on=${on.duringPlan}")
    check("prefetch-traced", on.trace.any { it.startsWith("rag prefetch") })
    // Strong concern search: own words not used as a lane; question pairs read early are reused when the passages reach the pool.
    val off2 = run(prefetch = false, planMs = 200, best = 0.95f)
    val on2 = run(prefetch = true, planMs = 200, best = 0.95f)
    check("strong-same-result", same(off2.r, on2.r))
    check("strong-pool-pairs-all-asked", off2.computed.toSet().all { it in on2.computed.toSet() })
    // A planner faster than the background work: still the same result.
    val on3 = run(prefetch = true, planMs = 0, best = 0.5f)
    check("fast-planner-same-result", same(off.r, on3.r))

    // ---- SICK NOW check (prompt V2) ----
    val pages = listOf(A, B)
    SopRagAnswer.useV2 = true
    SopRagAnswer.sickCheck = false
    val v2 = SopRagAnswer.prompt(Q, emptyList(), pages)
    SopRagAnswer.sickCheck = true
    val v3 = SopRagAnswer.prompt(Q, emptyList(), pages)
    check("v2-unchanged-when-off", v2.startsWith(SopRagAnswer.INSTRUCTIONS_V2) && v2.endsWith("then the numbered points in simple English."))
    check("sick-format", v3.contains(SopRagAnswer.SICK_FIRST_FORMAT) && v3.endsWith("Now write the SICK NOW and ACTION lines in English, then the numbered points in simple English."), v3.takeLast(100))
    check("sick-format-keeps-v2-steps-and-labels", v3.startsWith(SopRagAnswer.INSTRUCTIONS_V2.substringBefore("Write exactly in this format:")) &&
        SopRagAnswer.SICK_FIRST_FORMAT.contains(SopRagAnswer.INSTRUCTIONS_V2.substringAfter("Write exactly in this format:\n")))
    check("sick-no-refer-is-info", SopRagAnswer.splitAction("SICK NOW: NO\nACTION: REFER TODAY\n1. One tablet daily for 180 days [1].") ==
        (SopRagAnswer.ACTION_INFO to "1. One tablet daily for 180 days [1]."))
    check("sick-yes-refer-kept", SopRagAnswer.splitAction("SICK NOW: YES\nACTION: REFER TODAY\n1. Refer now [1].") == (SopRagAnswer.ACTION_REFER to "1. Refer now [1]."))
    check("sick-no-home-kept", SopRagAnswer.splitAction("SICK NOW: NO\nACTION: CARE AT HOME\n1. Keep warm [1].").first == SopRagAnswer.ACTION_HOME)
    check("sick-no-anm-kept", SopRagAnswer.splitAction("**SICK NOW:** NO\n**ACTION:** TELL THE ANM\n1. Ask the ANM [1].").first == SopRagAnswer.ACTION_ANM)
    check("sick-line-removed-without-action", SopRagAnswer.splitAction("SICK NOW: NO\n1. Keep warm [1].") == ("" to "1. Keep warm [1]."))
    check("no-sick-line-v2-behaviour", SopRagAnswer.splitAction("ACTION: REFER TODAY\n1. Refer now [1].").first == SopRagAnswer.ACTION_REFER)
    check("sick-line-deep-in-answer-not-taken", SopRagAnswer.splitAction("ACTION: REFER TODAY\n1. a [1]\n2. b [1]\nSICK NOW: NO").first == SopRagAnswer.ACTION_REFER)
    check("two-labels-most-urgent", SopRagAnswer.splitAction("SICK NOW: YES\nACTION: CARE AT HOME, REFER TODAY\n1. x [1].").first == SopRagAnswer.ACTION_REFER)
    check("two-labels-anm-over-home", SopRagAnswer.splitAction("SICK NOW: YES\nACTION: CARE AT HOME, TELL THE ANM\n1. x [1].").first == SopRagAnswer.ACTION_ANM)
    check("two-labels-sick-no-refer-info", SopRagAnswer.splitAction("SICK NOW: NO\nACTION: INFORMATION, REFER TODAY\n1. x [1].").first == SopRagAnswer.ACTION_INFO)
    SopRagAnswer.sickCheck = false
    check("sick-check-off-line-kept", SopRagAnswer.splitAction("SICK NOW: NO\nACTION: REFER TODAY\n1. x [1].") == (SopRagAnswer.ACTION_REFER to "SICK NOW: NO\n1. x [1]."))
    check("action-only-near-top", SopRagAnswer.splitAction("a [1]\nb [1]\nc [1]\nACTION: REFER TODAY").first == "")
    SopRagAnswer.useV2 = false
    println("RESULT pass=$pass fail=$fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
