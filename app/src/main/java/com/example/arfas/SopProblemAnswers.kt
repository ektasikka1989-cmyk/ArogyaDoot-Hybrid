package com.example.arfas

import org.json.JSONArray
import org.json.JSONObject

/**
 * 29 Nov 2026 (project owner): Ask SOP answers a question with two or three problems ONE PROBLEM AT A TIME.
 *
 * Why: Gemini Nano takes at most 4000 tokens per request (prompt + answer), so one combined answer gets only
 * SopRagAnswer.MAX_PASSAGES (3) passages for all problems together, about one page per problem. Measured on the
 * 36 hybrid test questions and the 133-question retrieval sets (app E5 + BM25 + re-ranker, tools/eval/hybrid_sop/
 * per_problem): the re-ranker's 6-passage shortlist already holds a right page for each problem, but the first 3 often
 * drop one problem (fever + vomiting + not drinking: the vomiting and not-drinking pages were 5th and 6th). Each
 * problem now gets its own shortlist passages (the ones the existing round-robin chose FOR that problem) in its own
 * call, which fits Nano (largest prompt 2,235 tokens of 4,000). Search, re-ranking and the shortlist are unchanged.
 *
 * The app joins the sections (no extra model call, so no citation can be lost in a rewrite). Each problem's answer is
 * kept in a working notebook: the statement, the problems, each problem's pages / answer / status / time, the merged
 * answer and the final result.
 */
object SopProblemAnswers {
    const val WAITING = "waiting"
    const val WORKING = "working"
    const val DONE = "done"
    const val NOT_FOUND = "not_in_sop"
    const val NOT_FINISHED = "not_finished"

    data class Problem(
        val name: String,
        /** Passages chosen for this problem (citation numbers are their positions in [Work.pages]). */
        val pages: List<SopNavSource>,
        val status: String = WAITING,
        /** This problem's answer with citations renumbered to the whole answer's passage numbers. */
        val answer: String = "",
        val action: String = "",
        val ms: Long = 0L,
        val by: String = ""
    )

    /** The working notebook of one question. */
    data class Work(
        val statement: String,
        val started: Long,
        val problems: List<Problem> = emptyList(),
        /** All passages in citation order (problem 1's first). */
        val pages: List<SopNavSource> = emptyList(),
        val merged: String = "",
        val finalStatus: String = "",
        val finalAnswer: String = "",
        val action: String = "",
        val uncovered: List<String> = emptyList(),
        val stage: String = "plan"
    ) {
        val finished: Boolean get() = problems.isNotEmpty() && problems.none { it.status == WAITING || it.status == WORKING }
    }

    /** Use one-problem-at-a-time only when the plan has 2+ problems and the shortlist says which passage is for which. */
    fun applies(concerns: List<String>, labelled: List<Pair<SopNavSource, String>>): Boolean =
        concerns.size >= 2 && labelled.isNotEmpty() && labelled.all { it.second.isNotBlank() } &&
            labelled.map { it.second }.distinct().size >= 2

    /** Problems in the worker's order, each with the shortlist passages chosen for it; a problem with none is left out
     *  (it is reported as uncovered, as before). */
    fun groups(concerns: List<String>, labelled: List<Pair<SopNavSource, String>>): List<Problem> =
        concerns.mapNotNull { c ->
            val pages = labelled.filter { it.second == c }.map { it.first }.distinctBy(SopRagRetrieval::key)
            if (pages.isEmpty()) null else Problem(c, pages)
        }

    /** All passages in citation order: problem 1's, then problem 2's, ... (a passage chosen twice is numbered once). */
    fun allPages(problems: List<Problem>): List<SopNavSource> =
        problems.flatMap { it.pages }.distinctBy(SopRagRetrieval::key)

    /** The answer prompt for one problem: the app's answer prompt over this problem's passages, unchanged, plus one line
     *  that says which part of the question to answer now (the other parts are answered in their own calls). */
    fun prompt(original: String, replies: List<String>, problem: Problem): String =
        SopRagAnswer.prompt(original, replies, problem.pages) +
            "\n\nAnswer ONLY this part of her question now: ${problem.name.trim()}. Her other problems are answered separately, so do not write about them. Rule 4 applies to this part only."

    private val CITES = Regex("\\[([sS]?[\\p{Nd}]+(?:\\s*[,;]\\s*[sS]?[\\p{Nd}]+)*)]")

    /** Local passage numbers [1..n] of one problem's answer -> the whole answer's numbers. Unknown numbers are removed;
     *  a bracket left empty is removed. */
    fun renumber(text: String, problem: Problem, all: List<SopNavSource>): String {
        val map = problem.pages.map { p -> all.indexOfFirst { SopRagRetrieval.key(it) == SopRagRetrieval.key(p) } + 1 }
        return CITES.replace(text) { m ->
            val nums = m.groupValues[1].split(Regex("\\s*[,;]\\s*")).mapNotNull {
                SopRagLanguage.digits(it.trim().trimStart('s', 'S')).toIntOrNull()?.let { n -> map.getOrNull(n - 1)?.takeIf { g -> g > 0 } }
            }.distinct()
            if (nums.isEmpty()) "" else nums.joinToString(", ", "[", "]")
        }.replace(Regex("[ \\t]+([.,;।])"), "$1")
    }

    /** True when the problem's answer cites at least one of its passages (an uncited section is not shown). */
    fun cited(answer: String): Boolean = SopRagDecision.cited(answer).isNotEmpty()

    /** Most urgent action of the sections: refer > ANM > home > information. */
    fun mostUrgent(actions: List<String>): String = listOf(SopRagAnswer.ACTION_REFER, SopRagAnswer.ACTION_ANM,
        SopRagAnswer.ACTION_HOME, SopRagAnswer.ACTION_INFO).firstOrNull { it in actions }.orEmpty()

    /** The answered sections under numbered headings in the worker's order. */
    fun merge(problems: List<Problem>): String =
        problems.withIndex().filter { it.value.status == DONE && it.value.answer.isNotBlank() }.joinToString("\n\n") { (i, p) ->
            "**${i + 1}. ${p.name.trim().replaceFirstChar { it.uppercase() }}**\n" + p.answer.trim()
        }

    fun toJson(w: Work): JSONObject {
        fun page(s: SopNavSource) = JSONObject().put("title", s.title).put("page", s.page ?: -1).put("chunk", s.chunkId).put("heading", s.heading)
        return JSONObject().put("statement", w.statement).put("started", w.started).put("stage", w.stage)
            .put("problems", JSONArray(w.problems.map { p ->
                JSONObject().put("name", p.name).put("status", p.status).put("ms", p.ms).put("by", p.by).put("action", p.action)
                    .put("answer", p.answer).put("pages", JSONArray(p.pages.map { s ->
                        page(s).put("n", w.pages.indexOfFirst { SopRagRetrieval.key(it) == SopRagRetrieval.key(s) } + 1) }))
            }))
            .put("merged", w.merged).put("final_status", w.finalStatus).put("final_answer", w.finalAnswer)
            .put("action", w.action).put("uncovered", JSONArray(w.uncovered))
    }
}
