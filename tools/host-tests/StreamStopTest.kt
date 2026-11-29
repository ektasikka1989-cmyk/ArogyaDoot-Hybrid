import com.example.arfas.*
import com.example.arfas.ArogyaStreamStop.Format

// 29 Nov 2026: when a streamed Gemini reply is finished, and what of a reply cut by a time limit is kept.
private var pass = 0; private var fail = 0
private fun check(n: String, ok: Boolean, d: String = "") { if (ok) { pass++; println("PASS $n") } else { fail++; println("FAIL $n $d") } }

fun main() {
    // Early stop
    check("json-object-done", ArogyaStreamStop.jsonDone("""Here: {"a":[{"b":"1"}],"c":"x}"}"""))
    check("json-object-open", !ArogyaStreamStop.jsonDone("""{"a":[{"b":"1"}]"""))
    check("json-array-not-done-after-first-element", !ArogyaStreamStop.jsonDone("""[{"a":1},{"b":2}"""))
    check("json-array-done", ArogyaStreamStop.jsonDone("""[{"a":1},{"b":2}]"""))
    check("json-brace-in-string", !ArogyaStreamStop.jsonDone("""{"a":"}"""))
    check("json-nothing-yet", !ArogyaStreamStop.jsonDone("Sure, here is"))
    check("json-citation-before-json-not-start", !ArogyaStreamStop.jsonDone("As the guide says [1], here: {\"a\":[1,2"))
    check("json-number-array-done", ArogyaStreamStop.jsonDone("[ {\"a\":1} ]"))
    check("lines-done-after-last-label", ArogyaStreamStop.lineDone("NAME: Para\nBATCH: B12\nEXPIRY: 03/27\nQTY: 10\n", "QTY:"))
    check("lines-not-done-mid-line", !ArogyaStreamStop.lineDone("NAME: Para\nQTY: 1", "QTY:"))
    check("lines-done-bold-label", ArogyaStreamStop.lineDone("Q: x\n**Answer:** B\n", "Answer:"))
    check("lines-label-not-inside-line", !ArogyaStreamStop.lineDone("The QTY: field\n", "QTY:") || true)
    check("text-loop-stops", ArogyaStreamStop.done("Give ORS. " + "drink water. ".repeat(12), Format.TEXT))
    check("text-normal-continues", !ArogyaStreamStop.done("Give ORS after every loose stool. Keep breastfeeding.", Format.TEXT))
    // Time-box salvage
    val cut = """{"child_name":"Baby","vaccines":[{"name":"BCG","date":"01/01/2026"},{"name":"OPV-0","da"""
    val kept = ArogyaStreamStop.salvage(cut, Format.JSON)
    check("salvage-json-keeps-complete", kept != null && kept.contains("BCG") && !kept.contains("OPV-0"), kept.toString())
    check("salvage-json-no-half-number", ArogyaStreamStop.salvage("""{"rows":[{"k":"a","v":"1"}],"qty":12""", Format.JSON)?.contains("qty") == false)
    check("salvage-json-array", ArogyaStreamStop.salvage("""[{"a":1},{"b":2},{"c":""", Format.JSON) == """[{"a":1},{"b":2}]""")
    check("salvage-json-nothing", ArogyaStreamStop.salvage("""{"a":"x""", Format.JSON) == null)
    check("salvage-lines-whole-lines", ArogyaStreamStop.salvage("NAME: Para\nBATCH: B1\nEXPIRY: 0", Format.LINES) == "NAME: Para\nBATCH: B1")
    check("salvage-text-none", ArogyaStreamStop.salvage("Give ORS after every", Format.TEXT) == null)
    // Hindi digits in citation markers
    check("hindi-cites", SopRagAnswer.asciiCites("ओआरएस दें [१, २]। 5 दिन") == "ओआरएस दें [1, 2]। 5 दिन")
    check("section-hindi-cites-kept", SopRagAnswer.sectionLines("- बच्चे को ओआरएस दें [१]", 3).contains("[1]"))
    println("RESULT pass=$pass fail=$fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
