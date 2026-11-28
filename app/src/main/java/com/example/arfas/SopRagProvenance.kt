package com.example.arfas

/** Ask SOP only. Metadata is not a clinical applicability or freshness determination. */
object SopRagProvenance {
    enum class Role { CITED, IN_PROMPT, ADDITIONAL }
    private val retired = Regex("(?i)\\b(?:superseded|repealed|obsolete|historical|withdrawn|draft|proposed|consultation|expired|rescinded)\\b")
    fun restricted(s: SopNavSource): Boolean = retired.containsMatchIn(s.documentStatus)
    fun eligible(s: SopNavSource): Boolean = s.docId.isNotBlank() && s.chunkId.isNotBlank() && s.passage.isNotBlank() && (s.page ?: 0) > 0 && !restricted(s)
    internal fun same(a: SopNavSource,b: SopNavSource): Boolean = a.copy(highlight="", score=0f) == b.copy(highlight="", score=0f)
    fun metadata(s: SopNavSource): String = listOf(
        "Authority: " + s.authority.ifBlank { "not recorded" },
        "Status: " + s.documentStatus.ifBlank { "not recorded" },
        "Published: " + s.publicationDate.ifBlank { "not recorded" },
        "Effective: " + s.effectiveDate.ifBlank { "not recorded" }
    ).joinToString(" · ")
    /** Omit repeated unknown labels in model context only. UI metadata stays unchanged. */
    internal fun promptMetadata(s: SopNavSource): String = listOf(
        "Authority" to s.authority, "Status" to s.documentStatus,
        "Published" to s.publicationDate, "Effective" to s.effectiveDate
    ).filter { (_, value) -> value.isNotBlank() && value.trim().lowercase(java.util.Locale.ROOT) !in setOf("unknown", "not recorded", "n/a") }
        .joinToString(" · ") { (label, value) -> "$label: $value" }
    fun references(answer: String, questions: String, count: Int): Set<Int> =
        (answer + "\n" + questions).lines().flatMap { SopOnDeviceRag.citations(it).orEmpty() }
            .filter { it in 1..count }.toSet()
    fun role(number: Int, count: Int, cited: Set<Int>): Role = when {
        number !in 1..count -> Role.ADDITIONAL
        number in cited -> Role.CITED
        else -> Role.IN_PROMPT
    }
    /** Return a unique original substring, never model-generated highlighting. Whitespace-normalised
     * matching is for display only; it is not a clinical grounding or PDF mapping check. */
    fun rawSpan(original: String, quote: String): IntRange? {
        if (original.isBlank() || quote.isBlank()) return null
        val normalized=StringBuilder()
        val offsets=ArrayList<Int>()
        for (i in original.indices) {
            val ch=original[i]
            if (ch.isWhitespace()) {
                if (normalized.isNotEmpty() && normalized.last() != ' ') { normalized.append(' '); offsets += i }
            } else { normalized.append(ch); offsets += i }
        }
        val q=quote.trim().replace(Regex("\\s+"), " ")
        if(q.isBlank()) return null
        val start=normalized.indexOf(q)
        if(start < 0 || normalized.indexOf(q,start+1) >= 0) return null
        // Reject partial-token matches.
        val end=start+q.length
        if(start>0 && normalized[start-1].isLetterOrDigit() && q.first().isLetterOrDigit()) return null
        if(end<normalized.length && normalized[end].isLetterOrDigit() && q.last().isLetterOrDigit()) return null
        return offsets[start]..offsets[end-1]
    }
    fun highlight(source: SopNavSource, number: Int, answer: String): String {
        if (number < 1) return ""
        val clauses=answer.lines().filter { number in SopOnDeviceRag.citations(it).orEmpty() }
            .map { it.replace(Regex("\\[[^\\[\\]]+]"), "").trim() }
            .map { claim ->
                val heading=source.heading.trim().replace(Regex("\\s+")," ")
                if (heading.isNotBlank()) claim.removePrefix("$heading — ") else claim
            }.distinct()
        if(clauses.size!=1) return ""
        return rawSpan(source.passage,clauses.single())?.let { source.passage.substring(it) }.orEmpty()
    }
}
