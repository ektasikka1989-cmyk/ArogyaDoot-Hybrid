import com.example.arfas.*

// 29 Nov 2026: a card reply cut off by the phone model's token limit keeps every complete element.
private var pass = 0; private var fail = 0
private fun check(n: String, ok: Boolean, d: String = "") { if (ok) { pass++; println("PASS $n") } else { fail++; println("FAIL $n $d") } }

fun main() {
    val cut = """{"child_name":"Baby of Neha","mother_name":"Neha","birth_date":"22/11/2026","birth_weight_kg":"2.8","vaccines":[{"name":"Hep B","date":"22/11/2026"},{"name":"BCG","date":"22/11/2026"},{"name":"OPV-0","da"""
    val o = ArogyaAiExtras.salvageJson(cut)
    check("salvage-keeps-complete", o != null && o.getString("child_name") == "Baby of Neha" && o.getJSONArray("vaccines").length() == 2, o.toString())
    check("salvage-drops-half-element", o?.getJSONArray("vaccines")?.toString()?.contains("OPV-0") == false)
    check("salvage-null-for-nothing", ArogyaAiExtras.salvageJson("""{"child_name":"Ba""") == null)
    check("salvage-string-with-brace", ArogyaAiExtras.salvageJson("""{"a":"x}y","b":[{"c":"1"},{"c":"2""")?.getJSONArray("b")?.length() == 1)
    val ocr = "Baby of Neha\nMother Neha\nDOB 22/11/2026 Weight 2.8 kg\nHep B 22/11/2026\nBCG 22/11/2026\nOPV-0"
    val fields = ArogyaAiExtras.parseCard(cut, ocr)
    check("parse-cut-reply", fields.any { it.key == "child_name" } && fields.count { it.key == "vaccine" } >= 2, fields.map { it.label + "=" + it.value }.toString())
    // 29 Nov 2026: with no usable model reply (time box), the card's printed rows still give the dated vaccines.
    val rules = ArogyaAiExtras.parseCard("{}", ocr)
    check("rules-only-vaccines", rules.count { it.key == "vaccine" } >= 2 && rules.none { it.key == "child_name" }, rules.map { it.label + "=" + it.value }.toString())
    check("stop-when-json-complete", ArogyaExtractSplit.jsonComplete("""{"a":[{"b":"1"}]}""") && !ArogyaExtractSplit.jsonComplete("""{"a":[{"b":"1"}"""))
    check("prompt-lists-dated-only", ArogyaAiExtras.cardPrompt("x").contains("List only antigens that have a date written"))
    println("RESULT pass=$pass fail=$fail")
    if (fail > 0) kotlin.system.exitProcess(1)
}
