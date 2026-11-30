import com.example.arfas.*
import kotlinx.coroutines.runBlocking

// 30 Nov 2026: points whose cited page does not support them are withheld; one scorer call; never blocks on failure.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

fun main() = runBlocking {
    val passages = listOf("Refer the child urgently.", "Give first dose of antimalarial after making a smear.")
    val answer = "1. Refer to the nearest hospital. [1]\n2. Give first dose of antimalarial, after making a smear. [2]\n3. Give first dose of measles vaccine. [2]"
    var calls = 0
    // Fake re-ranker: a statement scores high only against a passage sharing its first two words.
    val score: suspend (List<Pair<String, String>>) -> FloatArray? = { pairs -> calls++
        FloatArray(pairs.size) { i -> val (s, p) = pairs[i]; if ((s.startsWith("Refer") && p.startsWith("Refer")) || (s.contains("antimalarial") && p.contains("antimalarial"))) 5f else -6f } }
    val r = SopCiteSupport.check(answer, passages, false, score)
    check("two-scorer-calls-when-a-point-fails", calls == 2, "calls=$calls")
    check("checked-3", r.checked == 3, "${r.checked}")
    check("withheld-measles", r.withheld == 1 && !r.text.contains("measles"), r.text)
    check("kept-supported", r.text.contains("Refer to the nearest hospital") && r.text.contains("antimalarial"), r.text)
    check("renumbered", r.text.lines().count { Regex("^\\d+\\. ").containsMatchIn(it) } == 2 && r.text.contains("2. Give first dose of antimalarial"), r.text)
    check("note-shown", r.text.contains("1 point withheld"), r.text)
    // Supported by another passage than the one cited: kept, own citation kept, marked.
    val mis = SopCiteSupport.check("1. Refer to the nearest hospital. [2]", passages, false, score)
    check("miscited-kept-and-marked", mis.withheld == 0 && mis.text.contains("Refer to the nearest hospital. [2]") && mis.text.contains("cited page does not confirm"), mis.text)
    var n2 = 0
    val half = SopCiteSupport.check(answer, passages, false) { p -> n2++; if (n2 == 1) score(p) else null }
    check("second-call-failure-withholds-nothing", half.withheld == 0 && half.text.contains("measles"), half.text)
    val hi = SopCiteSupport.check(answer, passages, true, score)
    check("hindi-note", hi.text.contains("बात हटाई गई"), hi.text)
    val dev = SopCiteSupport.check("1. बच्चे को अस्पताल भेजें। [1]", passages, true) { p -> FloatArray(p.size) { -3f } }
    check("devanagari-lower-threshold", dev.withheld == 0, dev.text)
    val down = SopCiteSupport.check(answer, passages, false) { null }
    check("scorer-unavailable-unchanged", down.text == answer && down.withheld == 0)
    val boom = SopCiteSupport.check(answer, passages, false) { throw IllegalStateException("x") }
    check("scorer-error-unchanged", boom.text == answer)
    check("uncited-untouched", SopCiteSupport.check("Some line without a citation.", passages, false, score).checked == 0)
    check("out-of-range-cite-ignored", SopCiteSupport.cites("x [7]", 2).isEmpty())
    val r14 = SopCiteSupport.Result("1. Refer to a hospital today. [3]\n2. Give Paracetamol tablet for two days and refer if the fever persists. [2]", 0, 2)
    val dr = SopCiteSupport.withoutDelayedReferral(r14, true, false)
    check("refer-today-drops-conditional-referral", dr.withheld == 1 && !dr.text.contains("persists") && dr.text.contains("1. Refer to a hospital today."), dr.text)
    check("not-refer-keeps-it", SopCiteSupport.withoutDelayedReferral(r14, false, false).text == r14.text)
    check("hindi-conditional", SopCiteSupport.withoutDelayedReferral(SopCiteSupport.Result("1. अगर बुखार ठीक न हो तो रेफर करें। [2]", 0, 1), true, true).withheld == 1)
    check("plain-referral-kept", SopCiteSupport.withoutDelayedReferral(SopCiteSupport.Result("1. Refer urgently to the nearest hospital. [1]", 0, 1), true, false).withheld == 0)
    println("SopCiteSupportTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
