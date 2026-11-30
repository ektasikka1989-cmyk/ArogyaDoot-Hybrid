import com.example.arfas.*

// 30 Nov 2026 (phone test, voice form): counts said in words fill the count rows; nothing else changes.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

fun main() {
    val note = "Baby of Neha, Day 7 visit. Baby weight 2650 grams. Baby temperature 38.4C. Baby is feeding less since morning and the cry is weak. " +
        "No pus on the cord. Eyes are clean. Baby is kept warm near the mother. Mother has taken four full meals. Change three pads today. " +
        "Mother temperature 37C. Gave mother 30 IFA tablets and 60 calcium tablets."
    val spec = ArogyaOfficialForms.byId("annex9")!!
    val rules = ArogyaOfficialForms.ruleValues(spec, 2, note)
    check("meals-from-words", rules["m_meals"]?.value == "4", rules["m_meals"].toString())
    check("pads-from-words", rules["m_pads"]?.value == "3", rules["m_pads"].toString())
    check("meals-evidence-is-her-sentence", rules["m_meals"]?.evidence?.contains("four full meals") == true, rules["m_meals"]?.evidence.orEmpty())
    check("digits-unchanged", rules["weight"]?.value == "2.65" && rules["temp"]?.value == "38.4", "${rules["weight"]} ${rules["temp"]}")
    // The AI reply with a count written in words in its evidence is no longer rejected by the number check.
    val ai = """{"fields":[{"id":"m_meals","value":"4","evidence":"Mother has taken four full meals"},{"id":"m_pads","value":"3 pads","evidence":"Change three pads today"},{"id":"m_temp","value":"5","evidence":"Mother temperature 37C"}]}"""
    val got = ArogyaOfficialForms.parse(ai, spec, 2, note)
    check("ai-meals-accepted", got["m_meals"]?.source == "ai" && got["m_meals"]?.value == "4", got["m_meals"].toString())
    check("ai-pads-accepted", got["m_pads"]?.source == "ai" && got["m_pads"]?.value == "3", got["m_pads"].toString())
    check("ai-wrong-number-still-rejected", got["m_temp"]?.source != "ai", got["m_temp"].toString())
    check("hindi-words", ArogyaOfficialForms.spelledCounts("माँ ने चार बार पूरा खाना खाया, तीन पैड") == "माँ ने 4 बार पूरा खाना खाया, 3 पैड")
    check("no-change-inside-words", ArogyaOfficialForms.spelledCounts("someone often tension") == "someone often tension")
    check("digits-text-untouched", ArogyaOfficialForms.spelledCounts("2650 grams, 38.4C") == "2650 grams, 38.4C")
    println("SpelledCountTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
