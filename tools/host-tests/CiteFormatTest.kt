import com.example.arfas.*

// 28 Nov 2026: Gemini's other citation shapes are read as the app's [n]; numbers are never changed.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

fun main() {
    val n = { s: String -> SopRagAnswer.normalizeCitations(s, 5) }
    check("passage word", n("Fill the form [Passage 2].") == "Fill the form [2].", n("Fill the form [Passage 2]."))
    check("range", n("Weigh the baby [2-4].") == "Weigh the baby [2, 3, 4].", n("Weigh the baby [2-4]."))
    check("full-width brackets", n("Refer today 【3】") == "Refer today [3]", n("Refer today 【3】"))
    check("normal form unchanged", n("Give ORS [1, 2].") == "Give ORS [1, 2].")
    check("range outside the passages unchanged", n("x [4-9]") == "x [4-9]")
    check("no brackets unchanged", n("Visit on day 3 and 7.") == "Visit on day 3 and 7.")
    check("cited() reads the normalized form", SopRagDecision.cited(n("a [Source 1]. b [2–3].")) == listOf(1, 2, 3))
    println("CiteFormatTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
