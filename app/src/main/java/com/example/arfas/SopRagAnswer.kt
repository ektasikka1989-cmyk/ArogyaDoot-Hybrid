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

    private fun text(s: SopNavSource) = (s.heading.trim() + "\n" + s.passage.trim()).trim()
    /** The passage text the re-ranker reads (same as [chooseWithConcerns]); used to score pairs ahead of time. */
    fun rerankText(s: SopNavSource): String = text(s)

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
5. Give a medicine dose only if a passage gives it for this patient's age or weight, and copy the numbers exactly.
6. Use only information from the passages. Do not add anything from your own knowledge. Do not copy forms, checklists or long lists that do not fit her question.
7. Put the passage number after each fact, like [2].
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
    private val LABELS = Regex("(?i)REFER TODAY|TELL THE ANM|CARE AT HOME|INFORMATION")
    private val SICK_LINE = Regex("(?i)^[\\s*#_-]*SICK NOW\\s*[:\uFF1A]\\s*\\**\\s*(YES|NO)\\b.*$")

    /** (action, answer without the ACTION line). Only the first three non-blank lines are looked at; no line = "".
     *  With [sickCheck] a "SICK NOW: YES/NO" line among them is also taken off (see [SICK_FIRST_FORMAT]). */
    fun splitAction(raw: String): Pair<String, String> {
        val lines = raw.lines()
        val top = lines.withIndex().filter { it.value.isNotBlank() }.take(3)
        val sickIdx = if (sickCheck) top.firstOrNull { SICK_LINE.matches(it.value.trim()) }?.index else null
        val sickNo = sickIdx != null && SICK_LINE.find(lines[sickIdx].trim())!!.groupValues[1].equals("NO", true)
        val idx = top.firstOrNull { ACTION_LINE.matches(it.value.trim()) }?.index
        if (idx == null && sickIdx == null) return "" to raw
        val rest = lines.filterIndexed { i, _ -> i != idx && i != sickIdx }.joinToString("\n").trim()
        if (idx == null) return "" to rest
        // 29 Nov 2026: a line that names more than one label ("CARE AT HOME, REFER TODAY", seen in tests) counts as the most
        // urgent of them, never the mildest.
        val codes = LABELS.findAll(lines[idx].substringAfter(':').substringAfter('\uFF1A')).map { m ->
            when (m.value.uppercase()) { "REFER TODAY" -> ACTION_REFER; "TELL THE ANM" -> ACTION_ANM; "CARE AT HOME" -> ACTION_HOME; else -> ACTION_INFO }
        }.toList()
        val code = listOf(ACTION_REFER, ACTION_ANM, ACTION_HOME, ACTION_INFO).firstOrNull { it in codes } ?: ACTION_INFO
        // 29 Nov 2026: a question the model itself marked as describing no patient with a problem now (SICK NOW: NO) is not
        // shown as "Refer today" but as information. Any referral the passages mention stays in the cited points.
        return (if (sickNo && code == ACTION_REFER) ACTION_INFO else code) to rest
    }

    /**
     * 29 Nov 2026 (project owner: "one last attempt, a better prompt for Nano"): a shorter answer prompt written for
     * small on-device models. Same rules as [INSTRUCTIONS] (only these passages, right patient, cite every point, cover
     * every problem, ACTION line first), written as fewer, plainer steps with an explicit output format, plus the
     * answer language stated by the app from the question's script (a small model ignored "same language as her
     * question" for almost every Hindi and Hinglish question). No disease or symptom words. Switch: [useV2].
     */
    const val INSTRUCTIONS_V2 = """You help an ASHA worker in a village in India. Answer her question using ONLY the guideline passages below.

Steps:
1. Find who the patient is (newborn, child and age, adolescent, pregnant woman, mother after delivery, adult or elderly) and every problem she mentions.
2. Read all passages. Use the passages about this kind of patient and these problems. Skip a passage about a different patient or problem, even if it was given.
3. If a passage says her patient's problem is a danger sign or needs referral, say first that she must refer, and where.
4. Copy numbers exactly as the passage writes them: doses, ages, days, weeks, and how often (daily, weekly).
5. Cover every problem she asked about. If no passage covers one of them, say so in one short line. Most questions are answered by at least one passage.
6. Do not add anything that is not in the passages.
7. Use advice only for the exact problem the passage names, not for a similar one. If she must refer today, give only what to do before and on the way to referral: no home treatment and no "refer if it does not improve".

Write exactly in this format:
ACTION: one of REFER TODAY, TELL THE ANM, CARE AT HOME, INFORMATION
(REFER TODAY only when a passage says this patient must be referred now. INFORMATION for questions about a schedule, a dose, or how to do a task.)
Then 2 to 6 short numbered points. End every point with the number of the passage it comes from, like [2]."""

    /**
     * 29 Nov 2026 (project owner: "REFER TODAY shows up too often"). Measured with prompt V2 on 50 questions (Gemma 3n
     * standing in for Nano): REFER TODAY on 34 of 50, including 6 of 20 questions that only ask for a fact, a schedule or
     * a method (IFA tablets, first breastfeed, finding a low-birth-weight baby, MUAC, TT timing, malaria test); all 17
     * emergencies were labelled REFER. With [sickCheck] the model first answers one plain question about her question
     * (not the passages): SICK NOW, does she describe a patient with a problem now? A REFER TODAY label on a question the
     * model marked SICK NOW: NO is shown as Information ([splitAction]). Both lines come first, so a reply cut short or
     * stopped at a repetition loop keeps them (tested: writing the label last lost it on such replies). No disease or
     * symptom words; the answer text is unchanged.
     */
    const val SICK_FIRST_FORMAT = """Write exactly in this format:
SICK NOW: YES if her question describes a patient who has a problem now, NO if she only asks for a fact, a schedule, a dose or how to do a task
ACTION: one of REFER TODAY, TELL THE ANM, CARE AT HOME, INFORMATION
(REFER TODAY only when a passage says this patient must be referred now. INFORMATION for questions about a schedule, a dose, or how to do a task.)
Then 2 to 6 short numbered points. End every point with the number of the passage it comes from, like [2]."""

    /** true = prompt V2 with the SICK NOW line ([SICK_FIRST_FORMAT]; set from ArogyaFlags.sopSickCheck). */
    @Volatile var sickCheck = false

    /** Prompt V2 instructions with the output format in use. */
    fun instructionsV2(): String = if (!sickCheck) INSTRUCTIONS_V2 else INSTRUCTIONS_V2.substringBefore("Write exactly in this format:") + SICK_FIRST_FORMAT

    /** Answer language named by the app from the question's script (prompt V2). */
    fun answerLanguage(original: String): String = when (SopRagLanguage.style(original)) {
        SopRagLanguage.Style.HINDI_SCRIPT -> "Hindi, in Devanagari script"
        SopRagLanguage.Style.ROMAN_HINDI -> "Roman Hindi (Hindi words written in English letters), like her question"
        else -> "simple English"
    }

    /** true = [INSTRUCTIONS_V2] (set from ArogyaFlags.sopPromptV2 in the hybrid build). */
    @Volatile var useV2 = false

    fun promptV2(original: String, replies: List<String>, passages: List<SopNavSource>): String {
        val quotes = passages.mapIndexed { i, s -> "[${i + 1}] (${s.title}, page ${s.page ?: "?"})\n${text(s)}" }.joinToString("\n\n")
        val added = replies.filter { it.isNotBlank() }.joinToString("") { "\nShe later added: ${it.trim()}" }
        return "${instructionsV2()}\n\nGuideline passages:\n$quotes\n\nASHA worker's question: ${original.trim()}$added" +
            (if (sickCheck) "\n\nNow write the SICK NOW and ACTION lines in English, then the numbered points in ${answerLanguage(original)}."
            else "\n\nNow write the ACTION line in English, then the numbered points in ${answerLanguage(original)}.")
    }

    fun prompt(original: String, replies: List<String>, passages: List<SopNavSource>): String =
        if (useV2) promptV2(original, replies, passages) else promptV1(original, replies, passages)

    fun promptV1(original: String, replies: List<String>, passages: List<SopNavSource>): String {
        val quotes = passages.mapIndexed { i, s -> "[${i + 1}] (${s.title}, page ${s.page ?: "?"})\n${text(s)}" }.joinToString("\n\n")
        val added = replies.filter { it.isNotBlank() }.joinToString("") { "\nShe later added: ${it.trim()}" }
        return "$INSTRUCTIONS\n\nGuideline passages:\n$quotes\n\nASHA worker's question: ${original.trim()}$added"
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
            promptV1(original, replies, passages).removePrefix(INSTRUCTIONS)

    /** Lines of a part that are shown: each must cite one of the [count] passages; "NONE" or nothing cited -> "". */
    fun sectionLines(raw: String, count: Int): String {
        val text = asciiCites(trimLoop(raw).replace("**", ""))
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
    fun onlineCited(answer: String, count: Int): String {
        val num = Regex("\\[([\\d,\\s]+)]")
        val kept = asciiCites(answer).lines().mapNotNull { line ->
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

    /** 29 Nov 2026: citation markers written with Hindi digits ([१], [२, ३]) read as [1], [2, 3]; nothing else is changed
     *  (before, a Hindi section whose lines cited [१] was dropped as "cites nothing"). */
    fun asciiCites(t: String): String = Regex("\\[[\\p{Nd},\\s]+]").replace(t) { SopRagLanguage.digits(it.value) }

    fun trimLoop(raw: String): String = loopCut(raw).let { if (it >= 0) raw.substring(0, it).trimEnd() else raw.trim() }
}
