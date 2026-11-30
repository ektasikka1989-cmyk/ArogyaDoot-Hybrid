package com.example.arfas

import kotlin.coroutines.cancellation.CancellationException

/**
 * 30 Nov 2026 (acceptance review): citation-support check with the re-ranker the app already loads; no extra Gemini call.
 * Each numbered point is scored against the passage(s) it cites in one re-ranker call (about five pairs).
 * Measured on 50 hand-checked points (laptop, Gemma standing in for Nano): a cited-passage score below -1 marked 16 of 18
 * unsupported points and 6 of 26 supported ones. A point far below the line is withheld and the answer says how many;
 * one just below is kept and marked; the action line and the source passages stay on screen. Nothing is re-numbered to
 * another passage (owner rule: citations are never re-assigned by similarity). Hindi/Devanagari statements score about
 * 4 logits lower against English passages, so their threshold is lower. If the re-ranker is unavailable, the answer is
 * shown unchanged (the check never blocks an answer by failing).
 */
object SopCiteSupport {
    const val MIN_SCORE = -1f
    const val MIN_SCORE_DEVANAGARI = -5f
    private val CITE = Regex("\\[([\\d,\\s]+)]")
    private val NUMBERED = Regex("^(\\s*)\\d+[.)]\\s*")

    data class Result(val text: String, val withheld: Int, val checked: Int)

    private fun devanagari(s: String): Boolean {
        val letters = s.count { it.isLetter() }
        return letters > 0 && s.count { it in 'ऀ'..'ॿ' } * 10 >= letters * 3
    }

    fun statement(line: String): String = NUMBERED.replace(CITE.replace(line, ""), "").trim().trimStart('-', '*', '•').trim()

    fun cites(line: String, passages: Int): List<Int> =
        CITE.findAll(line).flatMap { m -> m.groupValues[1].split(',', ' ').mapNotNull { it.trim().toIntOrNull() } }.filter { it in 1..passages }.distinct().toList()

    data class Line(val index: Int, val statement: String, val cites: List<Int>)

    private fun threshold(line: String) = if (devanagari(line)) MIN_SCORE_DEVANAGARI else MIN_SCORE
    const val WITHHOLD_SCORE = -4f
    const val WITHHOLD_SCORE_DEVANAGARI = -8f
    private fun strong(line: String) = if (devanagari(line)) WITHHOLD_SCORE_DEVANAGARI else WITHHOLD_SCORE

    private suspend fun scores(pairs: List<Pair<String, String>>, score: suspend (List<Pair<String, String>>) -> FloatArray?): FloatArray? {
        if (pairs.isEmpty()) return FloatArray(0)
        val s = try { score(pairs) } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        return s?.takeIf { it.size == pairs.size }
    }

    /**
     * One re-ranker call: each cited point against the passage(s) it cites. Below -4 (Devanagari -8) it is withheld;
     * between that and -1 (-5) it keeps its text and its own citation, marked "cited page does not confirm this".
     */
    suspend fun check(answer: String, passages: List<String>, hindi: Boolean, score: suspend (List<Pair<String, String>>) -> FloatArray?): Result {
        val lines = answer.lines()
        val cited = lines.mapIndexedNotNull { i, l -> val st = statement(l); val c = cites(l, passages.size); if (st.length >= 8 && c.isNotEmpty()) Line(i, st, c) else null }
        if (cited.isEmpty()) return Result(answer, 0, 0)
        val p1 = cited.flatMap { c -> c.cites.map { c.statement to passages[it - 1] } }
        val s1 = scores(p1, score) ?: return Result(answer, 0, 0)
        var k = 0
        val weak = cited.filter { c -> val best = c.cites.maxOf { s1[k++] }; best < threshold(lines[c.index]) }
        if (weak.isEmpty()) return Result(answer, 0, cited.size)
        // 30 Nov 2026 (phone log: the check took 18 s, 1 s per re-ranker pair): no second call against all passages.
        // A point far below the line (cited page clearly does not say it) is withheld; one just below is kept and marked.
        val drop = HashSet<Int>(); val mark = HashSet<Int>()
        k = 0
        val best = cited.associate { c -> c.index to c.cites.maxOf { s1[k++] } }
        weak.forEach { c -> if (best.getValue(c.index) < strong(lines[c.index])) drop += c.index else mark += c.index }
        val tag = if (hindi) " (⚠ हवाला दिया पन्ना इसकी पुष्टि नहीं करता)" else " (⚠ cited page does not confirm this)"
        var n = 0
        val kept = lines.mapIndexedNotNull { i, l ->
            if (i in drop) return@mapIndexedNotNull null
            val renum = if (NUMBERED.containsMatchIn(l) && statement(l).isNotEmpty()) { n++; NUMBERED.replace(l) { m -> "${m.groupValues[1]}$n. " } } else l
            if (i in mark) renum.trimEnd() + tag else renum
        }
        if (drop.isEmpty()) return Result(kept.joinToString("\n"), 0, cited.size)
        val note = if (hindi) "⚠ ${drop.size} बात हटाई गई: जिस पन्ने का हवाला दिया, उसमें यह नहीं लिखा। नीचे के मूल अनुच्छेद देखें।"
            else "⚠ ${drop.size} point${if (drop.size > 1) "s" else ""} withheld: the page cited does not say this. Check the source passages below."
        return Result(kept.joinToString("\n").trimEnd() + "\n\n" + note, drop.size, cited.size)
    }

    /**
     * 30 Nov 2026 (acceptance review, R14): when the answer's own action line is REFER TODAY, a point that makes the
     * referral conditional ("refer if the fever persists", "agar ... na ho to refer", "अगर ... तो रेफर") contradicts it and
     * could delay care, so it is withheld. Only the app's referral wording is read, no medical terms.
     */
    private val DELAYED_REFERRAL = Regex("(?i)\\b(?:refer\\w*|send)\\b[^.\\n]{0,40}\\b(?:if|when|unless)\\b|\\b(?:if|agar)\\b[^.\\n]{0,80}\\b(?:persists?|continues?|not improv\\w*|does not get better|theek na)\\b[^.\\n]{0,40}\\brefer|अगर[^।\\n]{0,80}रेफ़?र")

    fun withoutDelayedReferral(r: Result, refer: Boolean, hindi: Boolean): Result {
        if (!refer) return r
        val lines = r.text.lines()
        val drop = lines.indices.filter { i -> cites(lines[i], 99).isNotEmpty() && DELAYED_REFERRAL.containsMatchIn(statement(lines[i])) }.toSet()
        if (drop.isEmpty()) return r
        var n = 0
        val kept = lines.filterIndexed { i, _ -> i !in drop }.map { l -> if (NUMBERED.containsMatchIn(l) && statement(l).isNotEmpty()) { n++; NUMBERED.replace(l) { m -> "${m.groupValues[1]}$n. " } } else l }
        val note = if (hindi) "⚠ ${drop.size} बात हटाई गई: आज ही रेफ़र करना है, शर्त वाली सलाह नहीं दिखाई गई।"
            else "⚠ ${drop.size} point${if (drop.size > 1) "s" else ""} withheld: refer today; advice that makes referral conditional is not shown."
        return Result(kept.joinToString("\n").trimEnd() + "\n\n" + note, r.withheld + drop.size, r.checked)
    }
}
