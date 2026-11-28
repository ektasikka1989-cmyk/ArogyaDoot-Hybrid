import com.example.arfas.*
import kotlinx.coroutines.runBlocking

// 27 Nov 2026: Ask SOP citation check marks wrong passage numbers; it never changes or removes Gemma's lines.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

// Fake re-ranker: a statement scores high against the passage that contains its key word.
private val P = listOf(
    "Anaemia in pregnancy. Check if the mother is pale and enable her Hb test.",
    "Give at least 100 IFA tablets, starting after three months of pregnancy.",
    "Refer urgently to the hospital if she has convulsions.")
private fun fake(pairs: List<Pair<String, String>>): FloatArray = FloatArray(pairs.size) { i ->
    val (s, p) = pairs[i]
    val key = listOf("pale", "IFA", "convulsions", "पीली", "आयरन").firstOrNull { s.contains(it, true) }
    val passageKey = mapOf("पीली" to "pale", "आयरन" to "IFA")[key] ?: key
    if (passageKey != null && p.contains(passageKey, true)) 6f else -4f
}

fun main() = runBlocking {
    val st = SopRagCiteCheck.statements("1. Give 2.5 ml ORS after every stool [1]. Check if she is pale [2].\nRefer her today. [3]")
    check("statements: decimal does not split", st[0].body.startsWith("Give 2.5 ml ORS"), st.map { it.body }.toString())
    check("statements: citation after the full stop belongs to the sentence", st.last().cited == listOf(3), st.map { it.cited }.toString())
    check("statements: list number removed from body", !st[0].body.startsWith("1."), st[0].body)

    val en = "ACTION is split earlier.\nGive at least 100 IFA tablets to the woman [1].\nCheck if the mother is pale and get her Hb test [1].\nShe must be referred urgently if she has convulsions [1]."
    val r = SopRagCiteCheck.check(en, "pregnant woman looks pale", P) { fake(it) }
    check("wrong number marked with the passage that says it", r.text.contains("woman [1] (not in [1]; see [2])."), r.text)
    check("correct number left alone", r.text.contains("Hb test [1].\n"), r.text)
    check("referral line gets the neutral mark", r.text.contains("convulsions [1] (see [3])."), r.text)
    check("nothing removed: every original line still there", en.lines().all { line -> r.text.contains(line.substringBefore(" [1]")) })
    check("two flags", r.flags.size == 2, "${r.flags.size}")

    val hi = "महिला को कम से कम 100 आयरन की गोलियाँ दें [1]।"
    val h = SopRagCiteCheck.check(hi, "गर्भवती महिला पीली दिखती है", P) { fake(it) }
    check("Hindi question gets a Hindi mark", h.text.contains("[1] ([1] में नहीं; देखें [2])।"), h.text)
    val ro = SopRagCiteCheck.mark("garbhwati mahila ko khoon ki kami hai kya karein", listOf(1), 2, false)
    check("Roman Hindi mark", ro == " ([1] mein nahi; dekhein [2])", ro)

    val margin = SopRagCiteCheck.judge(SopRagCiteCheck.Statement(0, 1, listOf(1), "x y z w"), floatArrayOf(1f, 3.5f, 0f))
    check("a passage less than 3 logits better is not flagged", margin == null)
    val multi = SopRagCiteCheck.judge(SopRagCiteCheck.Statement(0, 1, listOf(1, 2), "x y z w"), floatArrayOf(-5f, 6f, 0f))
    check("one of several cited passages supports it: not flagged", multi == null)
    val none = SopRagCiteCheck.check(en, "q", P) { null }
    check("re-ranker unavailable: answer unchanged", none.text == en && none.flags.isEmpty())
    val one = SopRagCiteCheck.check(en, "q", P.take(1)) { fake(it) }
    check("one passage: nothing to compare, unchanged", one.text == en)
    var asked = 0
    SopRagCiteCheck.check("Short line [1]. Uncited sentence about IFA tablets here.", "q", P) { asked += it.size; fake(it) }
    check("short and uncited lines are not scored", asked == 0, "$asked")
    // In the engine: the answer's wrong number is marked, the decision and other lines are unchanged.
    val engine = SopOnDeviceRag(
        infer = { prompt, _ -> when {
            prompt.startsWith(SopRagAnswer.PICK_HEAD) -> "PICK: 1, 2, 3"
            prompt.startsWith("You prepare a search") -> "REQUEST: advice\nSCOPE: in\nCONCERN: pale pregnant woman"
            else -> {
                val ifa = Regex("\\[(\\d)] \\(Guide[^\\n]*\\n([^\\n]*)").findAll(prompt).first { it.groupValues[2].contains("IFA") }.groupValues[1].toInt()
                val wrong = if (ifa == 1) 2 else 1
                "ACTION: CARE AT HOME\nGive at least 100 IFA tablets to the woman [$wrong]."
            }
        } },
        retrieve = { SopRetrievalLane(P.mapIndexed { i, t -> SopNavSource(chunkId = "d$i:1:1", docId = "d$i", title = "Guide $i", page = 1, locator = "", heading = "", passage = t, url = "", score = 0.9f) }) },
        rerank = { fake(it) })
    val res = engine.search(SopNavPlan("pregnant woman looks pale"), emptyList(), "")
    check("engine: wrong number marked in the shown answer", Regex("woman \\[\\d] \\(not in \\[\\d]; see \\[\\d]\\)\\.").containsMatchIn(res.answer), res.status + " | " + res.answer)
    println("SopCiteCheckTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
