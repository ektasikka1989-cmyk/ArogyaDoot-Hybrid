package com.example.arfas

/**
 * 21 Nov 2026 Ask SOP answer stage (replaces Gemma block selection, decided by the project owner after real
 * Gemma 3n tests): the app's own cross-encoder re-ranks the retrieved candidates, at most [MAX_PASSAGES] passages
 * go to Gemma, and Gemma writes a direct cited answer for the ASHA worker from them (the OnDeviceRAG design with
 * the app's re-ranker and an ASHA prompt). No word lists; the worker's question is passed unchanged.
 */
object SopRagAnswer {
    /** 23 Nov 2026 (project owner: send only the best few passages). Measured on question_set_25 with the app's E5 and
     *  re-ranker: the old 4th-5th passages were mostly unrelated; top 3 kept every concern covered and raised keyword
     *  precision 84% -> 92%. A score cut-off was tried and rejected: re-ranker scores are too close and it dropped useful pages. */
    const val MAX_PASSAGES = 3
    /** Follow-up dimension: the passages give different instructions and her question does not say which applies. */
    const val DIFFERENCE = "guideline_difference"

    internal fun text(s: SopNavSource) = (s.heading.trim() + "\n" + s.passage.trim()).trim()

    /**
     * Ranks [pool] (E5 lane order, distinct) for the worker's question and each planned concern and keeps at most [k].
     * Score per passage and concern = mean of the re-ranker logit for (original question) and for (concern + facts);
     * concerns take turns so every concern gets its best passage. Without the re-ranker the lane order is kept.
     */
    suspend fun choose(original: String, facts: List<String>, concerns: List<String>, pool: List<SopNavSource>,
                       rerank: suspend (List<Pair<String, String>>) -> FloatArray?, k: Int = MAX_PASSAGES): List<SopNavSource> =
        chooseWithConcerns(original, facts, concerns, pool, rerank, k).map { it.first }

    /** As [choose], with the planned concern each passage was chosen for ("" when no concern ranking was available). */
    suspend fun chooseWithConcerns(original: String, facts: List<String>, concerns: List<String>, pool: List<SopNavSource>,
                       rerank: suspend (List<Pair<String, String>>) -> FloatArray?, k: Int = MAX_PASSAGES): List<Pair<SopNavSource, String>> {
        if (pool.isEmpty()) return emptyList()
        val texts = pool.map(::text)
        val factText = facts.joinToString(" ").trim()
        val queries = listOf(original.trim()) + concerns.map { (it + " " + factText).trim() }
        val scores = try { rerank(queries.flatMap { q -> texts.map { q to it } }) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { null }
        if (scores == null || scores.size != queries.size * texts.size) return pool.take(k).map { it to "" }
        val n = texts.size
        val rankings = if (concerns.isEmpty()) listOf(pool.indices.sortedByDescending { scores[it] })
            else concerns.indices.map { c -> pool.indices.sortedByDescending { i -> (scores[i] + scores[(c + 1) * n + i]) / 2f } }
        val out = LinkedHashMap<Int, String>()
        for (r in 0 until n) for ((c, rank) in rankings.withIndex()) {
            val i = rank[r]; if (i !in out) out[i] = concerns.getOrElse(c) { "" }
            if (out.size >= k) return out.map { (i, label) -> pool[i] to label }
        }
        return out.map { (i, label) -> pool[i] to label }
    }

    /** 23 Nov 2026 (project owner): the re-ranker shortlists [SHORTLIST] passages and Gemma, which reads them, picks the
     *  ones that answer her question (at most [MAX_PASSAGES], best first). Measured: the small re-ranker scored the guide's
     *  own "Danger signs during ante-natal period... Vaginal bleeding" list -4.1 for "pregnant woman bleeding in the 8th
     *  month", below unrelated pages; reading the passages is the step a small re-ranker cannot do. */
    const val SHORTLIST = 6
    const val PICK_OUTPUT_TOKENS = 64
    const val PICK_HEAD = "You are helping an ASHA worker in India find the right pages in official ASHA guidelines. Do not answer her question."
    private val PICK_LINE = Regex("(?i)PICK\\s*[:\uFF1A]\\s*(.*)")

    fun pickPrompt(original: String, replies: List<String>, shortlist: List<SopNavSource>): String {
        val quotes = shortlist.mapIndexed { i, s -> "[${i + 1}] ${text(s)}" }.joinToString("\n\n")
        val added = replies.filter { it.isNotBlank() }.joinToString("") { "\nShe later added: ${it.trim()}" }
        return "$PICK_HEAD\n" +
            "Read her question and the numbered passages. Choose only the passages that directly help with her patient's problem " +
            "(the same kind of patient and the same problem). Leave out passages about a different person, stage or problem.\n" +
            "Reply with ONE line only: PICK: followed by the passage numbers, best first, at most $MAX_PASSAGES. Example: PICK: 4, 1\n" +
            "If no passage helps, reply: PICK: none\n\nPassages:\n$quotes\n\nASHA worker's question: ${original.trim()}$added"
    }

    /** Zero-based picks (valid, distinct, at most [MAX_PASSAGES]); null when Gemma gave no usable pick (the shortlist order is then kept). */
    fun parsePick(raw: String?, count: Int): List<Int>? {
        val line = raw?.lineSequence()?.mapNotNull { PICK_LINE.find(it)?.groupValues?.get(1) }?.firstOrNull() ?: return null
        val picks = Regex("\\d+").findAll(line).mapNotNull { it.value.toIntOrNull() }.filter { it in 1..count }
            .map { it - 1 }.distinct().take(MAX_PASSAGES).toList()
        return picks.ifEmpty { null }
    }

    /** Gemma 3n has no system role: the instructions open the single user turn (model-native chat template applied by the runtime). */
    const val INSTRUCTIONS = """You are helping an ASHA worker in a village in India. She has asked a question about a patient or about her work. Below are passages from official ASHA guidelines that were selected for her question. Help her using only these passages.

How to answer:
1. Read her question carefully. Note who the patient is (newborn, child and age, adolescent, pregnant woman, mother after delivery, adult or elderly) and every problem she mentions.
2. Find what the passages say for this patient and these problems. If a passage is about a different group of people (for example children when the patient is an adult) or about a different problem, do not use it.
3. Write practical steps she can follow now: what to check, what to do, and when and where to refer. If the patient has a danger sign that needs urgent referral, say that first.
4. Cover every problem she asked about. If the passages say nothing about one of them, say so for that problem.
5. Give a medicine dose only if a passage gives it for this patient's age or weight, and copy the numbers exactly. When a passage says a step is only for some people (an age group, a stage of pregnancy), say whom it is for.
6. Use only information from the passages. Do not add anything from your own knowledge. Do not say the ASHA does a task (uses an app or record, gives a medicine) unless a passage says so. Do not copy forms, checklists or long lists that do not fit her question.
7. End every sentence with the number of the passage that says it, like [2]. If no passage says it, leave it out.
8. Write in the same language and script as her question (Hindi, Roman Hindi, Hinglish or English), in simple words. The passages are in English; translate what you use.
9. Use only the passages that are about her situation (the same person, condition and stage). Ignore any passage about something else, even if it was given. If none is about her situation, tell her in one sentence that the guidelines found do not cover it.
10. Begin with one line, always in English: ACTION: followed by exactly one of REFER TODAY, TELL THE ANM, CARE AT HOME or INFORMATION, as the passages say for this patient. Then write the answer.
Keep the answer short and clear: a few sentences or a short numbered list."""

    /** 23 Nov 2026 (project owner, answer screen): what she must do, from the answer's first line (prompt rule 10). */
    /** Documents in the PoC guide database (knowledge_sources = 68, 23 Nov 2026); update when the KB changes. */
    const val KB_DOCUMENTS = 68
    /** When the guide's documents were collected (knowledge_sources.retrieved_at_utc); shown so readers know its age (gap F10). */
    const val KB_COLLECTED = "24 Oct 2026"
    const val ACTION_REFER = "refer"
    const val ACTION_ANM = "anm"
    const val ACTION_HOME = "home"
    const val ACTION_INFO = "info"
    private val ACTION_LINE = Regex("(?i)^[\\s*#_-]*ACTION\\s*[:\uFF1A]\\s*\\**\\s*(REFER TODAY|TELL THE ANM|CARE AT HOME|INFORMATION)\\b.*$")

    /** (action, answer without the ACTION line). Only the first three non-blank lines are looked at; no line = "". */
    fun splitAction(raw: String): Pair<String, String> {
        val lines = raw.lines()
        val idx = lines.withIndex().filter { it.value.isNotBlank() }.take(3).firstOrNull { ACTION_LINE.matches(it.value.trim()) }?.index
            ?: return "" to raw
        val word = ACTION_LINE.find(lines[idx].trim())!!.groupValues[1].uppercase()
        val code = when (word) { "REFER TODAY" -> ACTION_REFER; "TELL THE ANM" -> ACTION_ANM; "CARE AT HOME" -> ACTION_HOME; else -> ACTION_INFO }
        return code to lines.filterIndexed { i, _ -> i != idx }.joinToString("\n").trim()
    }

    fun prompt(original: String, replies: List<String>, passages: List<SopNavSource>): String {
        val quotes = passages.mapIndexed { i, s -> "[${i + 1}] (${s.title}, page ${s.page ?: "?"})\n${text(s)}" }.joinToString("\n\n")
        val added = replies.filter { it.isNotBlank() }.joinToString("") { "\nShe later added: ${it.trim()}" }
        return "$INSTRUCTIONS\n\nGuideline passages:\n$quotes\n\nASHA worker's question: ${original.trim()}$added\n\n${languageLine(original)}"
    }

    /**
     * 28 Nov 2026 (first Gemini Nano answer in airplane mode): an English question was answered in Roman Hindi; the small
     * model did not apply rule 8 by itself. The app already knows the question's script, so the language is named once
     * more at the end of the prompt, where a small model follows it. Rule 8 itself is unchanged.
     */
    fun languageLine(original: String): String = when (SopRagLanguage.style(original)) {
        SopRagLanguage.Style.HINDI_SCRIPT -> "Write the answer in Hindi, in Devanagari script."
        SopRagLanguage.Style.ROMAN_HINDI -> "Write the answer in Roman Hindi (Hindi words in English letters), like her question."
        else -> "Write the answer in English, like her question."
    }

    /**
     * 21 Nov 2026 (project owner): extra parts asked only when she taps them. The main answer and its prompt are not
     * changed. Each part is ONE short Gemma call over the SAME numbered passages and question (no new search or
     * re-ranking): the passages-and-question tail is taken from [prompt] itself, so it is identical.
     */
    const val SECTION_DANGER = "danger"
    const val SECTION_REFER = "refer"
    private fun sectionTask(kind: String) = when (kind) {
        SECTION_DANGER -> "List the danger signs for this patient and problem that mean she must refer the patient urgently."
        else -> "Say when she should refer the patient or contact the ANM or PHC, and where to send the patient."
    }
    fun sectionPrompt(kind: String, original: String, replies: List<String>, passages: List<SopNavSource>): String =
        "You are helping an ASHA worker in a village in India. Below are passages from official ASHA guidelines that were selected for her question.\n\n" +
            "Task: " + sectionTask(kind) + "\n\nRules:\n" +
            "- Use only these passages. Do not add anything from your own knowledge.\n" +
            "- Include only what applies to the patient in her question (the same group of people and the same problem).\n" +
            "- Write one short line per point and put the passage number after it, like [2].\n" +
            "- Write in the same language and script as her question, in simple words. The passages are in English; translate what you use.\n" +
            "- If the passages say nothing about this, write only: NONE" +
            prompt(original, replies, passages).removePrefix(INSTRUCTIONS)

    /** Lines of a part that are shown: each must cite one of the [count] passages; "NONE" or nothing cited -> "". */
    fun sectionLines(raw: String, count: Int): String {
        val text = trimLoop(raw).replace("**", "")
        if (text.lines().map { it.trim() }.firstOrNull { it.isNotBlank() }?.trim('.', ' ')?.equals("NONE", true) == true) return ""
        return text.lines().map { it.trim() }.filter { line ->
            Regex("\\[([\\d,\\s]+)]").findAll(line).flatMap { m -> Regex("\\d+").findAll(m.groupValues[1]).map { it.value.toInt() } }.any { it in 1..count }
        }.map { "- " + it.trimStart('-', '*', '•', ' ').replace(Regex("^\\d{1,2}[.)]\\s+"), "") }.joinToString("\n")
    }

    /**
     * 24 Nov 2026 (gap F5): the online ("Check online") answer gets the same citation discipline as the phone's answer.
     * Lines citing a passage that was sent are kept (numbers outside 1..[count] are removed from them); headings and
     * blank lines stay; any other line is dropped. "" when nothing cited is left.
     */
    /**
     * 28 Nov 2026: Gemini writes passage numbers in other shapes ("[Passage 2]", "[2-4]", "【2】"). They are rewritten to the
     * app's own "[2]" / "[2, 3, 4]" form so the citation checks read them. Only the bracket form changes, never a number;
     * numbers outside 1..[count] are left as written (the checks then ignore them).
     */
    const val UNCITED_RETRY_LINE = "Your reply had no passage numbers. Write the answer again from the passages above. End every sentence with the number of the passage that says it, like [2]. If no passage says it, leave it out."

    fun normalizeCitations(text: String, count: Int): String {
        var out = text.replace('【', '[').replace('】', ']')
        out = Regex("\\[\\s*(?:passage|source|ref|reference|अंश|स्रोत)\\s*#?\\s*(\\d+)\\s*]", RegexOption.IGNORE_CASE).replace(out) { "[" + it.groupValues[1] + "]" }
        out = Regex("\\[\\s*(\\d+)\\s*[-–]\\s*(\\d+)\\s*]").replace(out) { m ->
            val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toInt()
            if (a in 1..count && b in a..count && b - a <= 8) (a..b).joinToString(", ", "[", "]") else m.value
        }
        return out
    }

    fun onlineCited(answer: String, count: Int): String {
        val num = Regex("\\[([\\d,\\s]+)]")
        val kept = answer.lines().mapNotNull { line ->
            val t = line.trim()
            when {
                t.isBlank() -> ""
                !num.containsMatchIn(t) && (t.startsWith("#") || (t.endsWith(":") && t.length <= 60)) -> line
                else -> {
                    val fixed = num.replace(line) { m ->
                        val ok = Regex("\\d+").findAll(m.groupValues[1]).map { it.value.toInt() }.filter { it in 1..count }.distinct().toList()
                        if (ok.isEmpty()) "" else ok.joinToString(", ", "[", "]")
                    }
                    if (num.containsMatchIn(fixed)) fixed.replace(Regex(" +([.,;])"), "$1").trimEnd() else null
                }
            }
        }
        if (kept.none { num.containsMatchIn(it) }) return ""
        return kept.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim()
    }

    private val CITE = Regex("\\[[\\d,\\s]+]")
    private fun norm(s: String) = CITE.replace(s, "").replace(Regex("\\s+"), " ").trim().lowercase().trim('*', '-', '•', '.', ' ')

    /**
     * Genuine repetition loop in streamed prose (tested on 247 real Gemma answers: fired only on the 3 runaway answers
     * and one "Yes/No Yes/No ..." output). Returns where to cut (the useful text before the repeats is kept), or -1.
     * (a) the text ends with one short piece (2..120 chars) repeated at least 3 times, covering 40+ chars;
     * (b) the same sentence/line of 25+ characters appears a third time.
     */
    fun loopCut(t: CharSequence): Int {
        val s = t.toString(); val n = s.length
        for (p in 2..120) {
            val reps = maxOf(3, (40 + p - 1) / p)
            if (n < p * reps) break
            val unit = s.substring(n - p * reps, n - p * (reps - 1))
            if ((1 until reps).all { k -> s.regionMatches(n - p * (reps - k), unit, 0, p) }) {
                var start = n - p * reps
                while (start - p >= 0 && s.regionMatches(start - p, unit, 0, p)) start -= p
                return start + p
            }
        }
        val seen = HashMap<String, MutableList<Int>>()
        for (m in Regex("[^\\n.!?।]+[.!?।]?").findAll(s)) {
            val k = norm(m.value); if (k.length < 25) continue
            val at = seen.getOrPut(k) { ArrayList() }; at += m.range.first
            if (at.size >= 3) return at[1]
        }
        return -1
    }

    fun trimLoop(raw: String): String = loopCut(raw).let { if (it >= 0) raw.substring(0, it).trimEnd() else raw.trim() }
}
