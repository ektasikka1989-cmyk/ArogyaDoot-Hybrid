package com.example.arfas

/**
 * Item 4: answer presentation helpers. Pure Kotlin, host-testable.
 * - [isDuplicate]: the "guide says" quote is hidden when the answer already says
 *   the same thing (>= 70% token overlap after normalising), so no sentence shows twice.
 * - [sections]: the Answer: / What to do: / When to tell the ANM: shape (English or
 *   Hindi labels) into headed blocks; anything else renders as one plain block.
 * - [sentenceCount]: sentence pieces for the AROGYA_ANSWER_LEN log line.
 */
object ArogyaAnswerFormat {
    /** One headed block of an answer; [heading] is empty for plain (unlabelled) text. */
    data class Section(val heading: String, val body: String)

    /** Model-written labels (lowercased for Latin) to the canonical heading shown. */
    private val LABELS = linkedMapOf(
        "answer" to "Answer",
        "why it matters" to "Why it matters",
        "what to do" to "What to do",
        "when to tell the anm" to "When to tell the ANM",
        "when to tell anm" to "When to tell the ANM",
        "common mistakes to avoid" to "Common mistakes to avoid",
        "common mistakes" to "Common mistakes to avoid",
        "उत्तर" to "उत्तर",
        "क्यों ज़रूरी" to "क्यों ज़रूरी",
        "क्यों जरूरी" to "क्यों ज़रूरी",
        "क्या करें" to "क्या करें",
        "क्या करे" to "क्या करें",
        "anm को कब बताएं" to "ANM को कब बताएं",
        "anm को कब बताएँ" to "ANM को कब बताएं",
        "एएनएम को कब बताएँ" to "ANM को कब बताएं",
        "anm को कब बताये" to "ANM को कब बताएं",
        "एएनएम को कब बताएं" to "ANM को कब बताएं",
        "आम गलतियाँ" to "आम गलतियाँ",
        "आम गलतिया" to "आम गलतियाँ"
    )

    /** A numbered step after a finished sentence or a label colon, written on the same line. */
    private val INLINE_STEP = Regex("(?<=[.!?।:\\]])[ \\t]+(?=\\d{1,2}[.)]\\s+\\p{L})")

    /** A section label (not "Answer") with its colon in the middle of a line, after other text. */
    private val MID_LINE_LABEL = Regex(
        "(?i)(?<=\\S)[ \\t]+(?=(?:why it matters|what to do|when to tell (?:the )?anm|common mistakes(?: to avoid)?|" +
            "क्यों ज़रूरी|क्यों जरूरी|क्या करें|(?:anm|एएनएम) को कब बता(?:एं|एँ|ये)|आम गलतियाँ|आम गलतिया|उत्?तर)\\s*[:：])"
    )

    /** A line starting with a known label + colon opens a section; returns (heading, rest). */
    private fun matchLabel(line: String): Pair<String, String>? {
        val l = line.trimStart('•', '-', '–', '*', ' ', '#')
        for ((key, heading) in LABELS) {
            // Hindi labels also match without the joining mark "्" (Gemma wrote "उततर:" for "उत्तर:").
            val latin = key[0] in 'a'..'z'
            val hit = if (latin) l.lowercase(java.util.Locale.ROOT).startsWith(key)
                else l.startsWith(key) || l.replace("्", "").startsWith(key.replace("्", ""))
            if (!hit) continue
            val keyLen = if (latin || l.startsWith(key)) key.length else {
                // Length of the label as written: walk until its virama-free form is complete.
                val target = key.replace("्", ""); var i = 0; var n = 0
                while (i < l.length && n < target.length) { if (l[i] != '्') n++; i++ }
                i
            }
            val rest = l.drop(keyLen).trimStart()
            if (!rest.startsWith(":") && !rest.startsWith("：")) continue
            return heading to rest.drop(1).trim()
        }
        return null
    }

    fun sections(text: String): List<Section> {
        if (text.isBlank()) return emptyList()
        val out = ArrayList<Section>()
        var heading = ""
        val body = StringBuilder()
        fun flush() {
            val b = body.toString().trim()
            if (b.isNotEmpty() || heading.isNotEmpty()) out += Section(heading, b)
            body.clear()
        }
        // Gemma often writes the next label on the same line ("… [S1]. Why it matters: …");
        // start a new line there so the heading is recognised (Llama put labels on their own lines).
        // Inline numbered steps ("What to do: 1. Sponge … [S1]. 2. Give …") each start their own line.
        val lined = INLINE_STEP.replace(MID_LINE_LABEL.replace(ArogyaMarkdown.strip(text), "\n"), "\n")
        for (raw in lined.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) {
                if (body.isNotEmpty()) body.append('\n')
                continue
            }
            val label = matchLabel(line)
            if (label != null) {
                flush()
                heading = label.first
                if (label.second.isNotEmpty()) body.append(label.second)
            } else {
                if (body.isNotEmpty()) body.append('\n')
                body.append(line)
            }
        }
        flush()
        return out.ifEmpty { listOf(Section("", ArogyaMarkdown.strip(text).trim())) }
    }

    /** Lowercased word tokens (Devanagari matras kept: \\p{M}); one-letter bits dropped. */
    private fun tokens(t: String): Set<String> =
        Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(t.lowercase(java.util.Locale.ROOT))
            .map { it.value }.filter { it.length >= 2 }.toSet()

    /**
     * Containment of the shorter text in the longer one: shared tokens over the
     * smaller token set. 1.0 when the answer contains the whole quote.
     */
    fun overlap(a: String, b: String): Double {
        val ta = tokens(a)
        val tb = tokens(b)
        if (ta.isEmpty() || tb.isEmpty()) return 0.0
        val shared = ta.intersect(tb).size
        return shared.toDouble() / minOf(ta.size, tb.size)
    }

    /** True when the quote adds nothing over the answer: show the answer once, with the source line. */
    fun isDuplicate(answer: String, quote: String): Boolean {
        if (answer.isBlank() || quote.isBlank()) return false
        return overlap(answer, quote) >= 0.7
    }

    /** Sentence pieces: enumerators stripped, split on end marks (incl. । ॥) and newlines. */
    fun sentenceCount(text: String): Int {
        if (text.isBlank()) return 0
        var n = 0
        for (line in text.lines()) {
            val noEnum = line.trim().replace(Regex("^([•\\-*–]|\\d+[.)])\\s+"), "")
            n += noEnum.split(Regex("[.!?…।॥]+")).count { it.trim().length >= 3 }
        }
        return n
    }

    private val SUP = mapOf('0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴',
        '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹')

    /** Part B7: a citation id as inline superscript ("10" → "¹⁰"; other chars unchanged). */
    fun supDigits(id: String): String = buildString(id.length) { id.forEach { append(SUP[it] ?: it) } }

    /**
     * UI6: the model's own source tags ([S1], [S1, S2], [1], [1][2], 【1】, (S1), [W2], [Source: S1])
     * are removed from the shown text. The app shows its own tappable superscripts from the
     * checked citations instead, so the tags only duplicated them ("[S1] ¹"). Markdown links
     * ("[text](url)") and other bracketed text stay.
     */
    /**
     * 11 Nov 2026 (AO): Gemma sometimes writes the question again as a title before the labelled answer
     * ("किशिश को माहवारी में दर्द होने पर मदद कैसे करें" then "उत्तर: …"); it showed as the first line of the answer.
     * A first line with no label and no full stop, directly followed by a section label, that shares words with
     * the question (or ends with "?") is dropped. Anything else is left exactly as it is.
     */
    /**
     * 12 Nov 2026 (AU, phone run of 18 questions): sections the guide had nothing for came out as
     * "Common mistakes to avoid: This part is not covered in the selected knowledge base." and the same sentence
     * was tacked onto answers that were complete. The generic sentence (the app's replacement for the model's
     * [[NOT_IN_EVIDENCE]] marker) and the model's "there are no common mistakes mentioned in the evidence" are
     * removed, then any part label left with nothing after it. The app's own line naming an uncovered part
     * ("Not covered in the selected knowledge base: “…”") is a different sentence and stays. Returns [text]
     * unchanged when nothing else would remain.
     */
    fun dropNotCoveredFiller(text: String): String {
        var t = text
        FILLER.forEach { rx -> t = rx.replace(t, "") }
        // A label with nothing after it (end of line, end of text, or straight into the next label).
        repeat(3) { t = EMPTY_LABEL.replace(t, "") }
        t = t.replace(Regex("[ \\t]+\n"), "\n").replace(Regex("\n{3,}"), "\n\n").replace(Regex("[ \\t]{2,}"), " ").trim()
        return if (t.isBlank() || !t.any { it.isLetter() }) text else t
    }

    private val FILLER = listOf(
        Regex("(?i)\\s*This part is not covered in the selected knowledge base\\.?"),
        Regex("(?i)\\s*There (?:are|is) no [^.\\n]{0,80}?(?:mentioned|given|provided|listed|stated) in the (?:evidence|documents?|knowledge base|passages?)\\.?"),
        Regex("(?i)\\s*There is no mention of [^.\\n]{0,80}? in the (?:provided |given )?(?:evidence|documents?|knowledge base|passages?)\\.?"),
        Regex("(?i)\\s*(?:This|That) (?:part|section|information) is not (?:covered|mentioned|provided|given) in the (?:selected )?(?:knowledge base|evidence|documents?|passages?)\\.?")
    )
    private val LABEL_WORDS = "answer|why it matters|what to do|when to tell (?:the )?anm|common mistakes(?: to avoid)?|" +
        "उत्तर|क्यों ज़रूरी|क्यों जरूरी|क्या करें|(?:anm|एएनएम) को कब बता(?:एं|एँ|ये)|आम गलतियाँ|आम गलतिया"
    private val EMPTY_LABEL = Regex("(?i)(?:^|(?<=\\n)|(?<=[.!?।)\\]]))[ \\t]*(?:$LABEL_WORDS)\\s*[:：][ \\t]*(?=\\n|$|(?:$LABEL_WORDS)\\s*[:：])")

    fun dropEchoedQuestion(text: String, question: String): String {
        val lines = text.lines()
        val i = lines.indexOfFirst { it.isNotBlank() }
        if (i < 0) return text
        val firstRaw = lines[i].trim()
        if (firstRaw.length > 160 || matchLabel(firstRaw) != null) return text
        if (firstRaw.trimEnd().lastOrNull() in listOf('.', '।', '!', ':')) return text
        val j = (i + 1 until lines.size).firstOrNull { lines[it].isNotBlank() } ?: return text
        // Only before the ANSWER label: a first line followed by "Why it matters:" may be the answer itself.
        if (matchLabel(lines[j].trim())?.first !in setOf("Answer", "उत्तर")) return text
        fun words(t: String) = Regex("[\\p{L}\\p{M}\\p{N}]{2,}").findAll(t.lowercase(java.util.Locale.ROOT)).map { it.value }.toList()
        val fw = words(firstRaw)
        if (fw.isEmpty()) return text
        val qw = words(question).toSet()
        val overlap = fw.count { it in qw }.toDouble() / fw.size
        if (overlap < ECHO_MIN_OVERLAP && !firstRaw.endsWith("?")) return text
        return lines.drop(j).joinToString("\n")
    }
    private const val ECHO_MIN_OVERLAP = 0.34

    fun stripCitationMarkers(text: String): String {
        if (text.isBlank()) return text
        val id = "(?:[SW]?\\d{1,2})"
        // 8 Nov 2026: ids may also run together or be space-separated ("[S1S1]", "[S1 S2]").
        val list = "\\s*(?:(?:sources?|src)\\s*:?\\s*)?$id(?:\\s*(?:,|;|–|-|and|&)\\s*$id|\\s*[SW]\\d{1,2})*\\s*"
        var out = Regex("(?i)[\\[【]$list[\\]】](?!\\()").replace(text, "")
        out = Regex("(?i)\\((?:(?:sources?|src)\\s*:?\\s*)?[SW]\\d{1,2}(?:\\s*(?:,|;|and|&)\\s*[SW]\\d{1,2})*\\)").replace(out, "")
        // Tidy what the tags leave behind: "word ." → "word.", doubled spaces.
        out = out.replace(Regex("[ \\t]+([.,;:!?।])"), "$1").replace(Regex("[ \\t]{2,}"), " ")
        return out.lines().joinToString("\n") { it.trimEnd() }.trim()
    }

    /**
     * UI6: where a citation superscript is shown. A run of sentences from the same source(s)
     * gets one superscript at its end (like a footnote per paragraph), not one after every sentence.
     */
    fun citeAt(idsPerSentence: List<List<String>>): List<Boolean> =
        idsPerSentence.mapIndexed { i, ids -> ids.isNotEmpty() && (i == idsPerSentence.lastIndex || idsPerSentence[i + 1] != ids) }

    /** Part B7: a numbered step or bullet starts its own line; plain sentences flow together. */
    fun needsNewLine(sentence: String): Boolean =
        Regex("^([•\\-*–]|\\d+[.)])\\s+").containsMatchIn(sentence.trimStart())
}
