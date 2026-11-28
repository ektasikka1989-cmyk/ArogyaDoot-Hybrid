package com.example.arfas

/**
 * Ask SOP clarification decision layer (21 Nov 2026, project owner's "Intelligent Clarification" spec).
 * Answer when possible, clarify when necessary, say so when the guidelines found do not settle it.
 *
 * Gemma writes the answer from the chosen passages and may end it with one tag line:
 *   DIFFERENT: [n] [m]                       passages disagree for the same kind of patient
 *   NOT FOUND: <sentence>                    no passage is about her question
 * A tag is never acted on alone. The APP checks structural evidence before showing anything:
 *   - an applicability question (SopRagClarify: the passages give two or more different age/weight conditions and
 *     she gave none) is established by the app; Gemma's tags are not needed for it;
 *   - Gemma-written questions are not used (21 Nov 2026, owner decision after the confirmation run's first 16 answers:
 *     Gemma wrote an ASK line in 10 of 16, mostly asking for details already given or about another patient). An ASK
 *     line, if one still appears, is removed from the answer and ignored;
 *   - DIFFERENT is shown only when the numbers name passages from two different documents;
 *   - NOT FOUND is accepted only when the answer cites no passage.
 * No word lists about diseases or symptoms. At most [SopRagClarify.MAX_QUESTIONS] questions per conversation, never
 * the same question twice; after that the limitation is stated with the sources.
 */
internal object SopRagDecision {
    enum class Kind { ANSWER, PARTIAL_ANSWER_WITH_QUESTION, CLARIFY, SOURCE_CONFLICT, INSUFFICIENT_EVIDENCE, TECHNICAL_FAILURE }

    data class Tags(val body: String, val ask: String, val choices: List<String>, val different: List<Int>, val notFound: Boolean)

    data class Decision(
        val kind: Kind,
        val answer: String,
        val question: String = "",
        val choices: List<String> = emptyList(),
        val dimensions: List<String> = emptyList(),
        val conflict: List<Int> = emptyList(),
        val limitReached: Boolean = false,
        val why: String
    )

    private val ASK = Regex("^\\s*[*_#]*\\s*ASK\\s*[:：]\\s*[*_]*\\s*", RegexOption.IGNORE_CASE)
    private val DIFF = Regex("^\\s*[*_#]*\\s*DIFFERENT\\s*[:：]\\s*[*_]*\\s*", RegexOption.IGNORE_CASE)
    private val NOT_FOUND = Regex("^\\s*[*_#]*\\s*NOT\\s+FOUND\\s*[:：]\\s*[*_]*\\s*", RegexOption.IGNORE_CASE)
    private val CITED = Regex("\\[([\\d,\\s]+)]")

    /** Splits Gemma's tag lines from the answer text shown to the worker. */
    fun tags(raw: String): Tags {
        var ask = ""; var choices = emptyList<String>(); var different = emptyList<Int>(); var notFound = false
        val keep = ArrayList<String>()
        for (line in raw.lines()) when {
            ASK.containsMatchIn(line) -> {
                val parts = ASK.replace(line, "").replace("**", "").split('|').map { it.trim() }.filter { it.isNotBlank() }
                ask = parts.firstOrNull().orEmpty(); choices = parts.drop(1)
            }
            DIFF.containsMatchIn(line) -> different = Regex("\\d+").findAll(DIFF.replace(line, "")).map { it.value.toInt() }.distinct().toList()
            NOT_FOUND.containsMatchIn(line) -> { notFound = true; NOT_FOUND.replace(line, "").trim().takeIf { it.isNotBlank() }?.let { keep += it } }
            else -> keep += line
        }
        return Tags(keep.joinToString("\n").trim(), ask, choices, different, notFound)
    }

    fun cited(text: String): List<Int> =
        CITED.findAll(text).flatMap { m -> Regex("\\d+").findAll(m.groupValues[1]).map { it.value.toInt() } }.distinct().toList()

    private fun words(s: String) = s.lowercase().split(Regex("[^\\p{L}\\p{M}\\p{Nd}]+")).filter { it.length > 1 }.toSet()
    private fun repeats(q: String, asked: List<String>): Boolean = asked.any { a ->
        val x = words(q); val y = words(a)
        x.isNotEmpty() && y.isNotEmpty() && x.intersect(y).size.toDouble() / x.union(y).size >= 0.6
    }

    /** Answer choices: 2 to 4 short options, otherwise none (free text only). */
    fun validChoices(choices: List<String>): List<String> {
        val c = choices.map { it.trim().trim('"', '*', '.') }.filter { it.length in 1..40 }.distinctBy { it.lowercase() }
        return if (c.size in 2..4) c else emptyList()
    }

    /** Question for a concern that got no guideline passage: not a clinical question, it asks her to describe it again. */
    fun describeQuestion(original: String): String = when {
        Regex("[\\u0900-\\u097f]").containsMatchIn(original) -> "इसके बारे में थोड़ा और बताएं: क्या हुआ और कब से?"
        SopRagLanguage.hint(original).contains("Roman Hindi") -> "Iske baare mein thoda aur batayein: kya hua aur kab se?"
        else -> "Can you tell me a little more about it: what happened and since when?"
    }

    fun decide(
        raw: String,
        original: String,
        passages: List<SopNavSource>,
        need: SopRagClarify.Need,
        needQuestion: String,
        needChoices: List<String>,
        uncovered: List<String>,
        asked: List<String>,
        maxQuestions: Int = SopRagClarify.MAX_QUESTIONS
    ): Decision {
        if (raw.isBlank()) return Decision(Kind.TECHNICAL_FAILURE, "", why = "no_answer")
        val t = tags(raw)
        val body = t.body
        val cites = cited(body).filter { it in 1..passages.size }
        // Limits: at most [maxQuestions] questions about which instruction applies, and the "tell me more" question
        // for a concern without a passage at most once; never the same question twice.
        val describe = describeQuestion(original)
        val canAsk = asked.count { !repeats(it, listOf(describe)) } < maxQuestions
        // F. Nothing relevant: Gemma says so and cites nothing. No clinical question, no generated advice.
        if (t.notFound && cites.isEmpty()) return Decision(Kind.INSUFFICIENT_EVIDENCE, "", why = "not_found")
        // An answer that cites no passage is not grounded (seen in real Gemma runs as meta-text such as "Here's how to
        // answer the question..."): no summary is shown, the passages are shown as search results.
        if (cites.isEmpty()) return Decision(Kind.TECHNICAL_FAILURE, "", why = "uncited")
        // E. The passages disagree for the same kind of patient: a question to the worker cannot settle that.
        val conflict = t.different.filter { it in 1..passages.size }
        if (conflict.size >= 2 && conflict.map { passages[it - 1].docId }.distinct().size >= 2)
            return Decision(Kind.SOURCE_CONFLICT, body, conflict = conflict, why = "sources_differ")
        // A/C. App-established missing detail: the passages give different age/weight conditions and she gave none.
        if (need.ask) {
            if (!canAsk) return Decision(Kind.ANSWER, body, dimensions = need.dimensions, limitReached = true, why = "limit")
            val q = needQuestion
            if (!repeats(q, asked)) return Decision(Kind.CLARIFY, body, q, validChoices(needChoices), need.dimensions, why = "measure_missing")
        }
        // D. Some concerns have guidance, one has no passage: answer what is supported, ask her to describe the rest once.
        if (uncovered.isNotEmpty() && body.isNotBlank()) {
            if (!repeats(describe, asked)) return Decision(Kind.PARTIAL_ANSWER_WITH_QUESTION, body, describe, why = "concern_uncovered")
        }
        return Decision(Kind.ANSWER, body, why = "answered")
    }
}
