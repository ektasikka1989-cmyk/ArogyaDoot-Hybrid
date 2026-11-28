package com.example.arfas

import java.util.Locale

/** Domain-neutral lexical normalization shared by mobile retrieval and grounding. */
object KnowledgeLexicalText {
    private val stopWords = setOf(
        "a", "an", "and", "are", "as", "at", "be", "been", "being", "by", "can",
        "could", "describe", "different", "do", "does", "explain", "for", "from", "have",
        "how", "i", "in", "into", "is", "it", "ka", "kaise", "ke", "ki", "kya", "me",
        "mein", "my", "of", "on", "or", "our", "par", "please", "should", "something",
        "tell", "that", "the", "their", "this", "through", "to", "used", "was", "we",
        "were", "what", "when", "where", "which", "who", "why", "with", "work", "would",
        "you", "your", "about", "after", "before", "aur", "hai"
    )

    private fun stem(token: String): String {
        return if (token.length > 3 && token.endsWith("s") && !token.endsWith("ss")) {
            token.dropLast(1)
        } else token
    }

    private fun expanded(raw: String, stemTerms: Boolean): List<String> {
        val lowered = raw.lowercase(Locale.ROOT).trim('.', '_', '/', '-')
        val whole = if (stemTerms) stem(lowered) else lowered
        if (whole.length < 2) return emptyList()
        val components = whole.split(Regex("[._/-]+"))
            .map { if (stemTerms) stem(it) else it }
            .filter { it.length >= 2 }
        return if (components.size > 1) (components + whole).distinct() else listOf(whole)
    }

    fun tokens(text: String, dropStopWords: Boolean, maxTokens: Int = 1_200): List<String> =
        tokenize(text, dropStopWords, maxTokens, stemTerms = true)

    /** FTS5 indexes raw Unicode words, not the stemmed portable-postings vocabulary.
     * Searching both written and portable-stem variants preserves prior singular recall
     * while recovering exact plural forms (palms, soles, scabies) absent before.
     */
    fun ftsQueryTokens(text: String, maxTokens: Int = 32): List<String> =
        tokenize(text, dropStopWords = true, maxTokens = maxTokens, stemTerms = false)
            .flatMap { listOf(it, stem(it)) }
            .distinct()
            .take(maxTokens)

    private fun tokenize(text: String, dropStopWords: Boolean, maxTokens: Int, stemTerms: Boolean): List<String> {
        if (text.isBlank() || maxTokens <= 0) return emptyList()
        return Regex("""[\p{L}\p{N}][\p{L}\p{M}\p{N}._/-]*""")
            .findAll(text)
            .flatMap { expanded(it.value, stemTerms).asSequence() }
            .filter { !dropStopWords || it !in stopWords }
            .take(maxTokens)
            .toList()
    }
}
