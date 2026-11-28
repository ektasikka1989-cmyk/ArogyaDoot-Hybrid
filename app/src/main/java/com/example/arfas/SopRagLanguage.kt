package com.example.arfas

import java.text.Normalizer

/** Ask SOP language boundary helpers. These are mechanical checks, not translation or clinical entailment. */
internal object SopRagLanguage {
    enum class Style { ENGLISH_OR_UNCERTAIN_LATIN, HINDI_SCRIPT, ROMAN_HINDI }
    // Only decimal digits; never normalise or rewrite the original guideline quotation.
    fun digits(t: String): String = buildString {
        var i = 0
        while (i < t.length) {
            val codePoint = Character.codePointAt(t, i)
            val count = Character.charCount(codePoint)
            if (Character.getType(codePoint) == Character.DECIMAL_DIGIT_NUMBER.toInt())
                append(('0'.code + Character.digit(codePoint, 10)).toChar())
            else append(t.substring(i, i + count))
            i += count
        }
    }
    private val roman = Regex("(?i)(?<![\\p{L}\\p{M}])(?:kya|kaise|kitna|kitni|kitne|kyun|kyon|kahan|nahi[n]?|nahin|nhi|nahii|hai|hain|raha|rahi|rahe|rha|rhi|gaya|gayi|gya|gyi|chahiye|batao|bataye|karna|krna|karein|kru|karu)(?![\\p{L}\\p{M}])")
    private fun hasHindi(t: String) = t.any { it in '\u0900'..'\u097f' && it.isLetter() }
    fun style(t: String): Style = when {
        hasHindi(t) -> Style.HINDI_SCRIPT
        roman.containsMatchIn(t) -> Style.ROMAN_HINDI
        else -> Style.ENGLISH_OR_UNCERTAIN_LATIN
    }
    fun hint(t: String): String = when (style(t)) {
        Style.HINDI_SCRIPT -> "Ask in Hindi (Devanagari); keep cited extracts in their original language."
        Style.ROMAN_HINDI -> "Ask in Roman Hindi/Hinglish (Latin script); keep cited extracts in their original language."
        else -> "Match the worker's language; keep cited extracts in their original language."
    }
    // Do not mislabel an English fallback as a translated answer. Latin script alone cannot prove English/Hinglish.
    fun questionScriptCompatible(original: String, question: String): Boolean = when (style(original)) {
        Style.HINDI_SCRIPT -> hasHindi(question)
        Style.ROMAN_HINDI -> !hasHindi(question)
        else -> true
    }
    fun usesLatinFallback(original: String, questions: String): Boolean =
        style(original) == Style.ROMAN_HINDI && questions.lines().any { it.isNotBlank() && !roman.containsMatchIn(it) }
    private val neg = Regex("(?i)(?<![\\p{L}\\p{M}])(?:no|not|never|without|cannot|can't|don't|doesn't|didn't|isn't|wasn't|nahi[n]?|nahin|nhi|nahii|mat|नहीं|नही|मत|बिना)(?![\\p{L}\\p{M}])")
    private val uncertain = Regex("(?i)(?<![\\p{L}\\p{M}])(?:unknown|unsure|not sure|not known|maybe|approximately|about|around|(?:pata|pta|malum|maalum) (?:nahi[n]?|nahin|nhi|nahii)|shayad|लगभग|शायद|पता नहीं|मालूम नहीं)(?![\\p{L}\\p{M}])")
    fun negativeOrUncertain(t: String): Boolean = neg.containsMatchIn(t) || uncertain.containsMatchIn(t)
    private val number = Regex("(?<![\\p{N}])[-−+]?\\d+(?:[.,]\\d+)?")
    private val units = listOf(
        "day" to "days?|din|दिन", "week" to "weeks?|hafte|hafta|सप्ताह|हफ्ते|हफ़्ते",
        "month" to "months?|mahine|mahina|महीने|महीना|माह", "year" to "years?|yrs?|saal|साल|वर्ष",
        "kg" to "kgs?|kilograms?|किलो|किलोग्राम", "g" to "grams?|ग्राम|g",
        "mg" to "mg|milligrams?|मिलीग्राम", "ml" to "ml|millilitres?|milliliters?|मिलीलीटर",
        "hour" to "hours?|hrs?|ghante|घंटे|घण्टे", "minute" to "minutes?|mins?|मिनट",
        "c" to "°\\s*c|celsius|सेल्सियस", "f" to "°\\s*f|fahrenheit|फ़ारेनहाइट"
    )
    private val unitPattern = units.map { (key, pattern) -> key to Regex("^\\s*(?:$pattern)(?![\\p{L}\\p{M}])", RegexOption.IGNORE_CASE) }
    private fun numeric(t: String) = ArogyaClinicalText.normalise(digits(Normalizer.normalize(t, Normalizer.Form.NFC)))
    private data class Measurement(val value: String, val unit: String?)
    private fun quantities(t: String): List<Measurement> {
        val text = numeric(t)
        return number.findAll(text).map { m ->
            val value = m.value.replace('−','-').replace(',','.').toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: m.value
            val rest = text.substring(m.range.last+1)
            Measurement(value, unitPattern.firstOrNull { it.second.containsMatchIn(rest) }?.first)
        }.toList()
    }
    /** Reject invented digit quantities and changed recognised units. A split query may omit a
     * quantity; keep the original and accumulated worker facts as independent lanes. Negation
     * loss is conservatively refused for all expansions of a negated case. This can reduce recall.
     * Semantic equivalence, spelled-out numbers outside existing normalisation, subject identity
     * and accurate polarity scope are not established by this screen. */
    fun expansionSupported(query: String, facts: String): Boolean {
        val supplied = quantities(facts)
        if (quantities(query).any { q -> supplied.none { s -> s.value == q.value && (q.unit == null || q.unit == s.unit) } }) return false
        if (neg.containsMatchIn(facts) && !neg.containsMatchIn(query)) return false
        if (!neg.containsMatchIn(facts) && neg.containsMatchIn(query)) return false
        return true
    }
    fun ageQuestion(original: String, child: Boolean): String = when(style(original)) {
        Style.HINDI_SCRIPT -> if (child) "बच्चे की उम्र कितनी है (दिन, महीने या वर्ष में)?" else "मरीज़ की उम्र कितनी है (दिन, महीने या वर्ष में)?"
        Style.ROMAN_HINDI -> if (child) "Bacche ki umar kitni hai (din, mahine ya saal mein)?" else "Mariz ki umar kitni hai (din, mahine ya saal mein)?"
        else -> if (child) "What is the child's age (days, months or years)?" else "What is the patient's age (days, months or years)?"
    }
    fun weightQuestion(original: String): String = when(style(original)) {
        Style.HINDI_SCRIPT -> "मापा हुआ वजन कितना है?"
        Style.ROMAN_HINDI -> "Mapa hua wajan kitna hai?"
        else -> "What is the measured weight?"
    }
}
