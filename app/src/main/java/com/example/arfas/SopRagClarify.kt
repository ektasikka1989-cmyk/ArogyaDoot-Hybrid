package com.example.arfas

/**
 * Answer-first selective clarification (20 Nov 2026; frozen after real Gemma 3n experiments). The APP decides whether a follow-up is needed; Gemma only writes
 * the question afterwards, and the question is checked before it is shown.
 * Ask only when: the worker asks for an amount or a choice; the selected guideline lines give two or more different
 * values as PATIENT CONDITIONS (after "for", "below", "aged", "at", ...) on one measurable dimension (time/age or weight);
 * the worker has given no value on any dimension (digits, ordinals or number words); and she is not herself asking
 * about timing or duration. Only interrogatives, comparatives and measurement units are used: no medical vocabulary.
 */
internal object SopRagClarify {
    /** At most this many follow-up questions per conversation; then the limitation is stated. */
    const val MAX_QUESTIONS = 2
    private val UNIT = mapOf(
        "time" to "(?:months?|mo|years?|yrs?|weeks?|days?|hours?|hrs?|mahin[ae]|saal|din|ghant[ae]|महीन[ेा]|साल|वर्ष|दिन|घंट[ेा]|सप्ताह)",
        "weight" to "(?:kg|kgs|kilo(?:gram)?s?|grams?|gm|किलो|ग्राम)")
    private const val NUM = "(\\d+(?:\\.\\d+)?)(?:\\s*(?:-|–|to|से)\\s*(\\d+(?:\\.\\d+)?))?\\s*"
    private const val END = "(?![\\w\\u0900-\\u097f])"
    private const val NUMWORD = "(?:one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|ek|do|teen|char|paanch|panch|chhe|saat|aath|nau|das|एक|दो|तीन|चार|पांच|पाँच|छह|सात|आठ|नौ|दस)"
    private const val ORD = "\\d+(?:st|nd|rd|th|वें|वाँ|वां)?"
    // 21 Nov 2026 audit: a condition word must start a word ("at" inside "treated" made choices like "ated every 6 hours"),
    // and "for" is not a condition ("for 3 days" is how long to give, not who it is for).
    private const val COND = "(?<![\\p{L}\\p{N}])(?:at|aged?|age|below|above|under|over|less than|more than|up ?to|upto|between|from|children|child|infants?|weighing|weight|से कम|से अधिक|से ज्यादा|उम्र|आयु|तक|के बीच|वर्ष के|माह के)"
    private val AMOUNT_OR_CHOICE = Regex("(?i)\\bhow\\s+(?:much|many)\\b(?!\\s+times)|\\bwhich\\b|\\bwhat\\s+(?:dose|amount)\\b|\\bkit(?:na|ni|ne)\\b(?!\\s*(?:baar|bar|times))|\\bkaun\\s?(?:sa|si|se)\\b|कितन[ाीे](?!\\s*बार)|कौन\\s?स[ाीे]")
    private val ASKS_TIME = Regex("(?i)\\b(?:when|kab)\\b|\\bwhat\\s+age\\b|\\b(?:kis|kitne|kitni|which|how\\s+many)\\s+(?:age|umar|umr|months?|mahin[ae]|saal|years?|days?|din|weeks?|visits?|times?)\\b|\\bhow\\s+long\\b|\\bat\\s+birth\\b|\\bjanm\\s+(?:par|ke\\s+samay)\\b|जन्म\\s+(?:पर|के\\s+समय)|कब|(?:किस|कितने|कितनी)\\s+(?:उम्र|महीने|साल|दिन|हफ्ते|बार)")
    private val ASKS_FOR = mapOf(
        "time" to Regex("(?i)\\b(?:age|old|umar|umr|months?|mahin[ae]|saal|years?|days?|din|weeks?)\\b|उम्र|आयु|महीन|साल|दिन"),
        "weight" to Regex("(?i)\\b(?:weight|weigh|vajan|vazan|wajan|kg|kilo)\\b|वजन|वज़न|किलो"))

    /** 21 Nov 2026 audit: "10-year-old" (hyphen) and Devanagari digits ("२ साल") now count as a stated age/weight. */
    fun knownDimensions(text: String): Set<String> { val t = SopRagLanguage.digits(text); return UNIT.filter { (_, u) ->
        Regex("(?:$ORD|$NUMWORD)[\\s-]*$u$END", RegexOption.IGNORE_CASE).containsMatchIn(t) }.keys }

    fun conditionValues(text: String): Map<String, Set<String>> = UNIT.mapNotNull { (dim, u) ->
        val v = Regex("$COND\\W{0,3}(?:\\w+\\W+){0,2}?$NUM$u$END", RegexOption.IGNORE_CASE).findAll(text)
            .map { it.value.lowercase().replace(Regex("\\s+"), "").takeLast(20) }.toSet()
        if (v.isEmpty()) null else dim to v }.toMap()

    /** The patient conditions as printed in the passages (e.g. "below 2 months", "1 to 5 years"), offered as answer
     *  choices on the follow-up card. Taken from the retrieved text, not from a fixed list. */
    fun conditionChoices(lines: List<String>, dimensions: List<String>): List<String> = dimensions.flatMap { dim ->
        val u = UNIT[dim] ?: return@flatMap emptyList()
        lines.flatMap { l -> Regex("$COND\\W{0,3}(?:\\w+\\W+){0,2}?$NUM$u$END", RegexOption.IGNORE_CASE).findAll(l)
            .map { it.value.replace(Regex("[(),;]"), " ").replace(Regex("\\s+"), " ").trim() }.toList() }
    }
        // 21 Nov 2026 audit: a chip is a patient condition, not how often or how long to give ("every 4-6 hours").
        .filterNot { Regex("(?i)\\b(?:every|hourly)\\b|\\bhours?\\b|\\bhrs?\\b|घंट").containsMatchIn(it) }
        .distinctBy { it.lowercase().replace(" ", "").replace('–', '-') }.filter { it.length <= 40 }.take(4)

    data class Need(val ask: Boolean, val dimensions: List<String>)
    fun need(original: String, said: List<String>, facts: List<String>, lines: List<String>): Need {
        if (ASKS_TIME.containsMatchIn(original) || !AMOUNT_OR_CHOICE.containsMatchIn(original)) return Need(false, emptyList())
        if (knownDimensions((listOf(original) + said + facts).joinToString(" ")).isNotEmpty()) return Need(false, emptyList())
        val values = HashMap<String, MutableSet<String>>()
        lines.forEach { l -> conditionValues(l).forEach { (d, v) -> values.getOrPut(d) { mutableSetOf() }.addAll(v) } }
        val dims = values.filter { it.value.size >= 2 }.keys.sorted()
        return Need(dims.isNotEmpty(), dims)
    }

    /**
     * The follow-up the worker sees: a fixed question for the missing measure, in her script (frozen 20 Nov after real
     * Gemma runs, where Gemma-written questions were badly worded in 2 of 6 cases). The card also accepts free text
     * ("or tell me who the patient is"), which is what improved retrieval in the experiments.
     */
    fun fixedQuestion(original: String, dimensions: List<String>): String {
        val t = "time" in dimensions; val w = "weight" in dimensions
        return when {
            Regex("[\\u0900-\\u097f]").containsMatchIn(original) -> when { t && w -> "मरीज़ की उम्र या वज़न कितना है?"; w -> "मरीज़ का वज़न कितना है?"; else -> "मरीज़ की उम्र कितनी है?" }
            SopRagLanguage.questionScriptCompatible(original, "x") && SopRagLanguage.hint(original).contains("Roman Hindi") -> when { t && w -> "Mareez ki umar ya vajan kitna hai?"; w -> "Mareez ka vajan kitna hai?"; else -> "Mareez ki umar kitni hai?" }
            else -> when { t && w -> "How old is the patient, or how much does the patient weigh?"; w -> "How much does the patient weigh?"; else -> "How old is the patient?" }
        }
    }

    fun questionPrompt(original: String, language: String, dimensions: List<String>, lines: List<String>): String = buildString {
        val what = dimensions.joinToString(" or ") { if (it == "time") "age" else "weight" }
        append("The guideline lines below give different instructions depending on the patient's ").append(what)
        append(", which the ASHA worker has not said. Write ONE short question to the worker in ").append(language)
        append(" asking for it. Write only the question.\n\nWorker's message: ").append(original.trim()).append("\n\nGuideline lines:")
        lines.take(4).forEachIndexed { i, l -> append("\n${i + 1}. ").append(l.replace(Regex("\\s+"), " ").take(300)) }
        append("\n\nQuestion:")
    }

    fun validQuestion(q: String, original: String, dimensions: List<String>): String? {
        val t = q.trim().lines().firstOrNull { it.isNotBlank() }.orEmpty().trim().removePrefix("Question:").trim().trim('"', '*')
        if (t.isBlank() || t.length > 160) return null
        if (!SopRagLanguage.questionScriptCompatible(original, t)) return null
        if (dimensions.none { ASKS_FOR[it]?.containsMatchIn(t) == true }) return null
        return t
    }
}
