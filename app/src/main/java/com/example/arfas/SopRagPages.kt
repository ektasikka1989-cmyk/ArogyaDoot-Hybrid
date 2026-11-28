package com.example.arfas

/**
 * Ask SOP only. Display-side page grouping and a conservative heading check.
 * The knowledge base is never modified. The only text change is removing a leading heading line that is
 * nothing but a quantity (a KB extraction artefact such as "7.5 ml"); the PDF page stays the authority.
 */
internal object SopRagPages {
    private val quantityOnly = Regex("(?i)^[\\d\\s.,/%()\\-–]*(ml|mg|mcg|kg|g|gm|tsp|tab|tablets?|°c|°f)?[\\d\\s.,/%()\\-–]*$")

    /** True for headings such as "7.5 ml", "0.5 ml", "2.5 mg": a number with an optional unit and nothing else. */
    fun quantityOnlyHeading(heading: String): Boolean {
        val t = heading.trim()
        return t.isNotEmpty() && t.any { it.isDigit() } && quantityOnly.matches(t)
    }

    /** Heading to show or send to the model: blank when it is only a quantity. Other headings are kept unchanged. */
    fun usableHeading(heading: String): String = if (quantityOnlyHeading(heading)) "" else heading

    /** Passage text without a leading quantity-only heading line; any other passage is returned unchanged. */
    fun passageText(heading: String, passage: String): String {
        if (!quantityOnlyHeading(heading)) return passage
        val h = heading.trim()
        val p = passage.trimStart()
        return if (p.startsWith(h)) p.substring(h.length).trimStart() else passage
    }

    /** One retrieved window inside a page card; [start, end) are character offsets in [PageCard.text]. */
    data class Window(val citation: Int, val source: SopNavSource, val start: Int, val end: Int)

    /** One card per document page. Every retrieved window keeps its own citation number and chunk id. */
    data class PageCard(val docId: String, val page: Int?, val title: String, val text: String, val windows: List<Window>) {
        val citations: List<Int> get() = windows.map { it.citation }.filter { it > 0 }.distinct().sorted()
        val first: SopNavSource get() = windows.first().source
    }

    private fun ordinal(s: SopNavSource): Int = s.chunkId.substringAfterLast(':').toIntOrNull() ?: Int.MAX_VALUE

    /**
     * Joins overlapping windows of one page in order. A repeated first line (the page heading that the KB
     * prefixes to every window) is dropped from later windows, then the longest suffix/prefix overlap of at
     * least 20 characters is removed. Every window's text remains a substring of the result.
     */
    fun merge(texts: List<String>): Pair<String, List<IntRange>> {
        if (texts.isEmpty()) return "" to emptyList()
        val firstLine = texts.first().substringBefore('\n')
        val merged = StringBuilder(texts.first())
        val ranges = mutableListOf(0 until texts.first().length)
        for (raw in texts.drop(1)) {
            val headed = firstLine.isNotBlank() && raw.startsWith(firstLine + "\n") && raw.length > firstLine.length + 1
            val t = if (headed) raw.substring(firstLine.length + 1) else raw
            val current = merged.toString()
            var overlap = 0
            var k = minOf(current.length, t.length)
            while (k >= 20) {
                if (current.regionMatches(current.length - k, t, 0, k)) { overlap = k; break }
                k--
            }
            val start: Int
            if (overlap > 0) { start = current.length - overlap; merged.append(t, overlap, t.length) }
            else { merged.append(' '); start = merged.length; merged.append(t) }
            ranges += start until (start + t.length)
        }
        return merged.toString() to ranges
    }

    /** Groups sources by document and page, in order of first appearance; windows ordered by KB chunk ordinal. */
    fun cards(sources: List<SopNavSource>, citationOf: (SopNavSource) -> Int): List<PageCard> =
        sources.groupBy { it.docId to (it.page ?: -1) }.values.map { group ->
            val ordered = group.distinctBy { it.chunkId }.sortedBy(::ordinal)
            val (text, ranges) = merge(ordered.map { it.passage })
            PageCard(ordered.first().docId, ordered.first().page, ordered.first().title, text,
                ordered.mapIndexed { i, s -> Window(citationOf(s), s, ranges[i].first, ranges[i].last + 1) })
        }
}
