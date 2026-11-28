import com.example.arfas.*
import kotlinx.coroutines.runBlocking

// 27 Nov 2026 (Ask SOP audit): hybrid lanes = RRF of E5 and BM25 within one search; weak-concern test on the E5 best.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}
private fun src(id: String, score: Float) =
    SopNavSource(chunkId = "d$id:1:1", docId = "d$id", title = "Guide $id", page = 1, locator = "", heading = "", passage = "passage $id about care", url = "", score = score)

private fun searched(best: Float, firstScore: Float): List<String> {
    val asked = mutableListOf<String>()
    val engine = SopOnDeviceRag(
        infer = { p, _ -> when {
            p.startsWith(SopRagAnswer.PICK_HEAD) -> "PICK: 1"
            p.startsWith("You prepare a search") -> "REQUEST: advice\nSCOPE: in\nCONCERN: vaginal bleeding in pregnancy"
            else -> "ACTION: REFER TODAY\nRefer her today [1]."
        } },
        retrieve = { q -> asked += q; SopRetrievalLane(listOf(src("a", firstScore), src("b", 0.4f)), best = if (q.startsWith("vaginal")) best else 0.9f) })
    runBlocking { engine.search(SopNavPlan("pregnant woman bleeding in 8th month"), emptyList(), "") }
    return asked
}

fun main() {
    // RRF k=60: row 7 is 2nd in both arms -> 2/62 beats row 1 (1st in E5 only, 1/61) and row 9 (1st in BM25 only).
    val f = SopRagRetrieval.fuse(listOf(1, 7, 3), listOf(9, 7, 4), 10)
    check("rrf: a row found by both arms ranks first", f.first() == 7, "$f")
    check("rrf: ties keep the E5 order before BM25", f.subList(1, 3) == listOf(1, 9), "$f")
    check("rrf: every row of both arms kept once", f.sorted() == listOf(1, 3, 4, 7, 9), "$f")
    check("rrf: limit respected", SopRagRetrieval.fuse((1..20).toList(), (21..40).toList(), 10).size == 10)
    check("rrf: lexical arm empty = E5 order unchanged", SopRagRetrieval.fuse(listOf(5, 2, 8), emptyList(), 10) == listOf(5, 2, 8))
    check("rrf: duplicate rows in one arm counted once", SopRagRetrieval.fuse(listOf(1, 1, 2), listOf(2), 10) == listOf(2, 1))
    check("lane best defaults to first score", SopRetrievalLane(listOf(src("x", 0.7f))).best == 0.7f)
    // The planner prompt is the first infer call; asked is filled by retrieve.
    val strong = searched(best = 0.92f, firstScore = 0.5f)
    check("weak test uses the lane's E5 best, not the fused first passage", strong.size == 1, "$strong")
    val weak = searched(best = 0.80f, firstScore = 0.95f)
    check("a concern whose E5 best is below 0.86 adds the worker's own words", weak.size == 2 && weak[1].contains("8th month"), "$weak")
    println("SopHybridTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
