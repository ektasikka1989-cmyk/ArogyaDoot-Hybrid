package com.example.arfas

/**
 * Ask SOP citation check (27 Nov 2026, project owner decision after the Ask SOP audit).
 *
 * Measured on 212 cited sentences of real Gemma 3n answers: 34 (16%) cited a passage that does not say it while
 * another given passage clearly does (33 of 34 confirmed by word overlap). Each cited sentence is scored by the app's
 * re-ranker against every passage that was given to Gemma. When another passage scores at least [MARGIN] logits
 * higher than every passage the sentence cites, the line is MARKED, never changed or removed:
 *   "... [1] (not in [1]; see [2])"      or, for a referral / danger-sign line, the neutral "... [1] (see [2])".
 * Gemma's own numbers stay (owner rule: never auto-assign citations based on similarity); nothing is dropped, so a
 * correct referral line with a wrong number is still shown. Only relative scores are used: Hindi statements score about
 * 4-5 logits lower than the same English statement, but the best passage stays the same (11 of 12 checked), so fixed
 * thresholds would misjudge Hindi lines. Uncited lines and weakly supported lines without a clearly better passage are
 * left alone.
 */
internal object SopRagCiteCheck {
    const val MARGIN = 3f
    const val MAX_STATEMENTS = 12
    private const val MIN_WORDS = 4
    private val CITE = Regex("\\[([\\d,\\s]+)]")
    /** "1." / "- 2." at the start of a list item is a number, not the end of a sentence. */
    private val LIST_NUMBER = Regex("^\\s*[-*•]?\\s*\\d{1,2}$")
    private val LEAD = Regex("^[\\s\\-*•#]*(?:\\d{1,2}[.)]\\s+)?")

    /** One sentence of the answer: [start, end) in the answer text, the passage numbers it cites, its words without them. */
    data class Statement(val start: Int, val end: Int, val cited: List<Int>, val body: String)
    data class Flag(val statement: Statement, val better: Int, val margin: Float, val neutral: Boolean)
    data class Result(val text: String, val flags: List<Flag>, val checked: Int)

    private fun nums(s: String): List<Int> =
        CITE.findAll(s).flatMap { m -> Regex("\\d+").findAll(m.groupValues[1]).map { it.value.toInt() } }.distinct().toList()

    /**
     * Sentences with their trailing citation groups ("text. [1]" and "text [1]." both end after the [1]).
     * A full stop between two digits (2.5 ml) does not end a sentence.
     */
    fun statements(answer: String): List<Statement> {
        val out = ArrayList<Statement>()
        var lineStart = 0
        for (line in answer.split('\n')) {
            var i = 0; var segStart = 0
            fun close(endExclusive: Int) {
                var end = endExclusive
                // absorb following citation groups: "text. [1][2]"
                while (true) {
                    var j = end; while (j < line.length && line[j] == ' ') j++
                    val m = CITE.find(line, j)
                    if (m != null && m.range.first == j) end = m.range.last + 1 else break
                }
                val seg = line.substring(segStart, end)
                val cited = nums(seg)
                val body = LEAD.replace(CITE.replace(seg, " "), "").replace(Regex("\\s+"), " ").trim().trim('*', ' ')
                if (seg.isNotBlank()) out += Statement(lineStart + segStart, lineStart + end, cited, body)
                segStart = end; i = end
            }
            while (i < line.length) {
                val c = line[i]
                val boundary = (c == '!' || c == '?' || c == '।' ||
                    (c == '.' && !(i > 0 && line[i - 1].isDigit() && i + 1 < line.length && line[i + 1].isDigit()) &&
                        !LIST_NUMBER.matches(line.substring(segStart, i))))
                if (boundary) { var e = i + 1; while (e < line.length && line[e] in ".!?।") e++; close(e) } else i++
            }
            if (segStart < line.length) close(line.length)
            lineStart += line.length + 1
        }
        return out.filter { it.body.isNotBlank() }
    }

    /** The statements worth checking: cite at least one given passage, at least [MIN_WORDS] words; at most [MAX_STATEMENTS]. */
    fun checkable(answer: String, passages: Int): List<Statement> =
        statements(answer).filter { s -> s.cited.any { it in 1..passages } && s.body.split(' ').size >= MIN_WORDS }.take(MAX_STATEMENTS)

    /** Decision for one statement from its re-ranker scores against passages 1..n (index 0 = passage 1). */
    fun judge(s: Statement, scores: FloatArray): Pair<Int, Float>? {
        val valid = s.cited.filter { it in 1..scores.size }
        if (valid.isEmpty()) return null
        val cited = valid.maxOf { scores[it - 1] }
        val best = scores.indices.maxByOrNull { scores[it] }!! + 1
        val margin = scores[best - 1] - cited
        return if (best !in valid && margin >= MARGIN) best to margin else null
    }

    /** Referral / urgency / danger-sign wording gets the neutral mark, so the line itself never looks doubtful. */
    fun neutral(body: String): Boolean = ArogyaClinicalText.conceptsIn(body).any { it == "referral" || it == "urgent" || it == "danger" }

    fun mark(original: String, cited: List<Int>, better: Int, neutral: Boolean): String {
        val c = cited.joinToString(", ", "[", "]")
        return when (SopRagLanguage.style(original)) {
            SopRagLanguage.Style.HINDI_SCRIPT -> if (neutral) " (देखें [$better])" else " ($c में नहीं; देखें [$better])"
            SopRagLanguage.Style.ROMAN_HINDI -> if (neutral) " (dekhein [$better])" else " ($c mein nahi; dekhein [$better])"
            else -> if (neutral) " (see [$better])" else " (not in $c; see [$better])"
        }
    }

    /** Inserts the marks after each flagged statement's citations; the rest of the text is unchanged. */
    fun apply(answer: String, original: String, flags: List<Flag>): String {
        val sb = StringBuilder(answer)
        for (f in flags.sortedByDescending { it.statement.end }) {
            // right after the statement's last citation group (before its own full stop when the stop follows it)
            val last = CITE.findAll(answer.substring(f.statement.start, f.statement.end)).lastOrNull() ?: continue
            val at = f.statement.start + last.range.last + 1
            sb.insert(at, mark(original, f.statement.cited.filter { it >= 1 }, f.better, f.neutral))
        }
        return sb.toString()
    }

    /**
     * Scores and marks [answer]. [passageTexts] = the texts the re-ranker reads for passages 1..n (heading + passage).
     * Returns the answer unchanged when there is nothing to check, fewer than two passages, or the re-ranker is unavailable.
     */
    suspend fun check(answer: String, original: String, passageTexts: List<String>,
                      rerank: suspend (List<Pair<String, String>>) -> FloatArray?): Result {
        val n = passageTexts.size
        if (n < 2 || answer.isBlank()) return Result(answer, emptyList(), 0)
        val todo = checkable(answer, n)
        if (todo.isEmpty()) return Result(answer, emptyList(), 0)
        val scores = rerank(todo.flatMap { s -> passageTexts.map { s.body to it } })
        if (scores == null || scores.size != todo.size * n) return Result(answer, emptyList(), 0)
        val flags = todo.mapIndexedNotNull { k, s ->
            judge(s, scores.copyOfRange(k * n, k * n + n))?.let { (better, margin) -> Flag(s, better, margin, neutral(s.body)) }
        }
        return Result(if (flags.isEmpty()) answer else apply(answer, original, flags), flags, todo.size)
    }
}
