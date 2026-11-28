package com.example.arfas

/**
 * Ask SOP only. Structured planning step: turns the worker's message (English, Hindi, Roman Hindi or mixed)
 * into English search concerns, without answering. Prompt text = "structured v1", tested on Gemma 3n E2B on
 * 20 Nov 2026 (100-question development set). No disease words or symptom lists are used in code; the two
 * examples in the prompt are format demonstrations on topics outside the benchmark.
 * The request type is parsed for information only and is never used as a routing decision.
 */
internal object SopRagPlan {
    data class Plan(val scope: String?, val request: String?, val concerns: List<String>, val facts: List<String>, val parsed: Boolean) {
        val outOfScope: Boolean get() = scope == "out"
    }
    const val MAX_CONCERNS = 3

    private val INSTRUCTIONS = """
        |You prepare a search of an English library of official ASHA health guidelines. Do not answer the question.
        |Read the ASHA worker's message (English, Hindi, Roman Hindi or mixed) and write ONLY these lines:
        |REQUEST: advice, documents or information (documents = the worker asks to see guideline pages; advice = a patient's problem is described)
        |SCOPE: in or out (out = not about health or ASHA work)
        |CONCERN: ONE separate problem or question, in the plain English words a health guideline would use for it
        |FACT: one patient detail the worker stated, in English
        |Rules:
        |- Write one CONCERN line for each separate problem, at most 3. Never join two problems in one line. Never repeat the same problem in other words.
        |- Translate the meaning into plain English medical words. Every CONCERN and FACT must be in English.
        |- Keep negation: if the worker says something is NOT happening, say "not".
        |- Do not add any sign, disease, age or number the worker did not say.
        |- Patient details such as age, month of pregnancy or days since birth or delivery go in FACT lines, not in CONCERN lines. Keep a number in a CONCERN only when it is what she asks about (for example the vaccines due at 6 weeks).
        |- If SCOPE is out, write no CONCERN lines.
        |
        |Example message: kutte ne pair pe kaata hai aur khoon aa raha hai, 10 saal ka ladka
        |REQUEST: advice
        |SCOPE: in
        |CONCERN: dog bite wound first aid
        |CONCERN: bleeding from a wound
        |FACT: patient is a 10-year-old boy
        |
        |Example message: 3 din ke bacche ko bukhar hai aur doodh nahi pee raha
        |REQUEST: advice
        |SCOPE: in
        |CONCERN: fever in a newborn baby
        |CONCERN: newborn baby not feeding
        |FACT: baby is 3 days old
        |
        |Example message: संस्थागत प्रसव के लिए आशा प्रोत्साहन राशि के सरकारी पन्ने दिखाइए
        |REQUEST: documents
        |SCOPE: in
        |CONCERN: ASHA incentive for institutional delivery
        """.trimMargin()

    /** First turn: identical to the tested prompt. Later turns add the worker's replies and reviewed attachment as data. */
    fun prompt(original: String, replies: List<String> = emptyList(), attachment: String = ""): String = buildString {
        append(INSTRUCTIONS).append("\n\nWorker's message: ").append(original)
        replies.filter { it.isNotBlank() }.forEach { append("\nWorker's later reply: ").append(it) }
        if (attachment.isNotBlank()) append("\nWorker-reviewed attachment text: ").append(attachment)
    }

    private val LINE = Regex("^\\s*(REQUEST|SCOPE|CONCERN|FACT)\\s*\\d*\\s*[:\uFF1A]\\s*(.*)$", RegexOption.IGNORE_CASE)
    private val DEVANAGARI = Regex("[\\u0900-\\u097F]")
    private val NONE = Regex("(?i)^(?:no|none|n/a|-|no concern.*)$")

    fun parse(raw: String?): Plan {
        val text = SopOnDeviceRag.clean(raw)
        var scope: String? = null
        var request: String? = null
        val concerns = mutableListOf<String>()
        val facts = mutableListOf<String>()
        var seen = false
        for (line in text.lines()) {
            // Markdown such as "**CONCERN:** ..." or "- CONCERN: ..." (seen from larger online models) is tolerated.
            val m = LINE.find(line.replace("**", "").replace("__", "").trim().trimStart('-', '*', '#', '•', ' ').trim()) ?: continue
            seen = true
            val value = m.groupValues[2].trim().removeSurrounding("**").trim()
            when (m.groupValues[1].uppercase()) {
                "SCOPE" -> scope = value.split(Regex("[\\s,.;]+")).firstOrNull()?.lowercase()
                "REQUEST" -> request = value.split(Regex("[\\s,.;]+")).firstOrNull()?.lowercase()
                "CONCERN" -> if (value.isNotBlank() && !NONE.matches(value) && !DEVANAGARI.containsMatchIn(value) &&
                    value.length <= 180 && concerns.none { SopRagRetrieval.signature(it) == SopRagRetrieval.signature(value) }) concerns += value
                "FACT" -> if (value.isNotBlank() && !NONE.matches(value)) facts += value
            }
        }
        return Plan(scope, request, concerns.take(MAX_CONCERNS), facts, seen)
    }
}
