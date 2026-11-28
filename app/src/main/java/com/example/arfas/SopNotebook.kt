package com.example.arfas

import org.json.JSONArray
import org.json.JSONObject

/**
 * Ask SOP notebook (21 Nov 2026, CTO decision): a record on this phone of what the ASHA was told, kept separately from
 * the AI. Each answered question adds one line (question, her replies, the answer, the guideline pages it used, which
 * model wrote it, when); each part she taps ("Danger signs", "When to go to ANM/PHC") adds its own line under the same
 * id. Lines are only ever appended, never edited. Names, village, IDs, birth dates, phone numbers and e-mails are
 * removed before saving. The notebook is never used to answer a question: every question is answered fresh.
 * Shown under ☰ in Ask SOP and exportable as a text file; the last [MAX] questions are kept.
 */
object SopNotebook {
    const val MAX = 300

    data class Entry(
        val id: Long, val question: String, val replies: List<String>, val answer: String, val by: String,
        val sources: List<String>, val sections: Map<String, String> = emptyMap(), val sectionBy: Map<String, String> = emptyMap(),
        /** The first question of the chat this exchange belongs to (follow-ups share it), for showing whole conversations. */
        val conversation: String = question,
        /** The guideline passages used, so a past answer's page opens again in the reader. */
        val pages: List<SopNavSource> = emptyList(),
        /** "up" / "down" from 👍/👎 under the answer ("" = not rated) and her optional note. */
        val rating: String = "", val ratingNote: String = ""
    )

    // ---------- pure part (host-tested) ----------
    private fun used(r: SopNavResults) = r.cards.filter { it.citations.isNotEmpty() }.sortedBy { it.citations.first() }.map { it.source }.distinctBy { it.docId to it.chunkId }
    fun answerLine(id: Long, r: SopNavResults, clean: (String) -> String): String = JSONObject()
        .put("conv", clean(r.original.substringBefore("\nFollow-up question: ").trim()))
        .put("pages", JSONArray(used(r).map { s -> JSONObject().put("chunk", s.chunkId).put("doc", s.docId).put("title", s.title).put("page", s.page ?: -1)
            .put("loc", s.locator).put("heading", s.heading).put("passage", s.passage).put("url", s.url) }))
        .put("id", id).put("q", clean(r.original.replace("\nFollow-up question: ", " → Follow-up: ").trim()))
        .put("replies", JSONArray(r.turns.filter { it.reply.isNotBlank() }.map { t -> (if (t.questions.isNotBlank()) clean(t.questions) + " — " else "") + clean(t.reply) }))
        .put("answer", clean(r.answer)).put("by", r.answeredBy)
        .put("sources", JSONArray(r.cards.filter { it.citations.isNotEmpty() }.sortedBy { it.citations.first() }.map { it.source }
            .distinctBy { it.docId to it.chunkId }.mapIndexed { i, s -> "[${i + 1}] " + s.title + (s.page?.let { " · p. $it" } ?: "") }))
        .toString()

    fun sectionLine(id: Long, kind: String, lines: String, by: String, clean: (String) -> String): String = JSONObject()
        .put("id", id).put("section", kind).put("text", clean(lines)).put("by", by).toString()

    fun ratingLine(id: Long, up: Boolean, note: String, clean: (String) -> String): String = JSONObject()
        .put("id", id).put("rating", if (up) "up" else "down").put("note", clean(note)).toString()

    /** Merges answer lines and their section lines; newest first; unreadable lines are skipped. */
    fun parse(lines: List<String>): List<Entry> {
        val byId = LinkedHashMap<Long, Entry>()
        for (l in lines) {
            val o = runCatching { JSONObject(l) }.getOrNull() ?: continue
            val id = o.optLong("id", -1L).takeIf { it > 0 } ?: continue
            if (o.has("rating")) {
                val e = byId[id] ?: continue
                byId[id] = e.copy(rating = o.optString("rating"), ratingNote = o.optString("note"))
            } else if (o.has("section")) {
                val e = byId[id] ?: continue
                byId[id] = e.copy(sections = e.sections + (o.getString("section") to o.optString("text")),
                    sectionBy = e.sectionBy + (o.getString("section") to o.optString("by")))
            } else {
                fun arr(k: String) = o.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                val pages = o.optJSONArray("pages")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { p ->
                    SopNavSource(p.optString("chunk"), p.optString("doc"), p.optString("title"), p.optInt("page", -1).takeIf { it > 0 },
                        p.optString("loc"), p.optString("heading"), p.optString("passage"), p.optString("url")) } }.orEmpty()
                byId[id] = Entry(id, o.optString("q"), arr("replies"), o.optString("answer"), o.optString("by"), arr("sources"),
                    conversation = o.optString("conv").ifBlank { o.optString("q") }, pages = pages)
            }
        }
        return byId.values.sortedByDescending { it.id }
    }

    /** Lines to keep so that at most [max] questions remain (oldest questions and their parts dropped). */
    fun trim(lines: List<String>, max: Int = MAX): List<String> {
        val ids = lines.mapNotNull { runCatching { JSONObject(it) }.getOrNull()?.takeIf { o -> !o.has("section") && !o.has("rating") }?.optLong("id") }
        if (ids.size <= max) return lines
        val keep = ids.takeLast(max).toSet()
        return lines.filter { l -> runCatching { JSONObject(l).optLong("id") in keep }.getOrDefault(false) }
    }

    fun exportText(entries: List<Entry>, fmt: (Long) -> String): String = buildString {
        appendLine("ArogyaDoot - Ask SOP notebook (AI drafts from official ASHA guidelines; check with your ANM)")
        appendLine()
        for (e in entries) {
            appendLine("=== " + fmt(e.id) + " ===")
            appendLine("Question: " + e.question)
            e.replies.forEach { appendLine("Her reply: $it") }
            appendLine("Answer:"); appendLine(e.answer)
            e.sections[SopRagAnswer.SECTION_DANGER]?.let { appendLine("Danger signs:"); appendLine(it.ifBlank { "(not in the guideline pages found)" }) }
            e.sections[SopRagAnswer.SECTION_REFER]?.let { appendLine("When to go to ANM/PHC:"); appendLine(it.ifBlank { "(not in the guideline pages found)" }) }
            if (e.sources.isNotEmpty()) { appendLine("Guideline pages:"); e.sources.forEach { appendLine("  $it") } }
            if (e.by.isNotBlank()) appendLine("Written by: " + e.by)
            if (e.rating.isNotBlank()) appendLine("Rating: " + (if (e.rating == "up") "helpful" else "not helpful") + (if (e.ratingNote.isNotBlank()) " - " + e.ratingNote else ""))
            appendLine()
        }
    }
}
