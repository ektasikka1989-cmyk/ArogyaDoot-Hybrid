package com.example.arfas

/** Ask SOP only. Mechanical question provenance and session handling, not clinical entailment. */
internal object SopRagConversation {
    const val MAX_WORKER_CHARS = 2400
    const val MAX_CONTEXT_CHARS = 4000
    const val MAX_REPLY_CHARS = 700
    private val cite = Regex("\\[[sS]?\\p{Nd}+(?:\\s*[,;]\\s*[sS]?\\p{Nd}+)*]")
    private val numbered = Regex("^\\s*(\\p{Nd}{1,2})\\s*[:.)]\\s*(.+)$")
    private val interrogative = Regex("(?i)^(?:what|which|when|where|who|whose|how|is|are|was|were|do|does|did|has|have|had|can|could|may|would|will)\\b|^(?:क्या|कब|कहाँ|कहां|कौन|कितना|कितनी|कितने|कैसे|क्यों|kis|kya|kab|kitna|kitni|kitne|kaise|kahan)\\s|(?:क्या|कितना|कितनी|कितने|कब|कहाँ|कहां|कैसे|कौन|kitna|kitni|kya)(?:\\s|$)")
    private val generic = setOf("what","which","when","where","who","whose","how","is","are","was","were","do","does","did","has","have","had","can","could","may","would","will","the","a","an","of","to","in","for","on","at","and","or","it","this","that","your","you","please","measured","tell","patient","child","baby","infant","mother","person","old","days","months","years","क्या","कब","कितना","कितनी","कितने","है","की","का","के","में","या","और","बच्चे","मरीज़","दिन","महीने","वर्ष","kya","ka","ki","ke","hai","kitna","kitni","kitne","bacche","bachche","din","mahine","saal")
    private val ageCue = Regex("(?i)\\b(?:age|aged|how old|umar|umr)\\b|उम्र|आयु")
    private val weightCue = Regex("(?i)\\b(?:weight|weigh|weighs|wajan|vajan)\\b|वजन|वज़न|किलो")
    private val ageSource = Regex("(?i)\\b(?:age|aged|young infant|newborn|infants?|children|(?:days?|months?|years?) old)\\b|उम्र|आयु|नवजात|शिशु")
    private val weightSource = Regex("(?i)\\b(?:weight|weigh|weighs|kg|kilograms?|kgs)\\b|वजन|वज़न|किलो")
    private val ageUnit = "days?|weeks?|months?|years?|yrs?|din|hafte|hafta|mahine|mahina|saal|दिन|सप्ताह|हफ्ते|हफ़्ते|महीने|महीना|माह|साल|वर्ष"
    private val ageValue = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*($ageUnit)(?![\\p{L}\\p{M}])")
    private val explicitAge = Regex("(?i)(?:\\b(?:age|aged|umar|umr)\\s*(?:is|:|=)?\\s*|(?:उम्र|आयु)\\s*:?\\s*)(\\d+(?:\\.\\d+)?)\\s*($ageUnit)(?![\\p{L}\\p{M}])|(?:\\b)(\\d+(?:\\.\\d+)?)\\s*($ageUnit)\\s*[- ]?old\\b")
    private val weightValue = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s*(?:kg|kgs|kilograms?|किलो|किलोग्राम)(?![\\p{L}\\p{M}])")
    private val unknown = Regex("(?i)^(?:unknown|not known|not sure|don.t know|i don.t know|not measured|unavailable|unsure|पता नहीं|पता नही|मालूम नहीं|नहीं पता|नही पता|(?:pata|pta|malum|maalum) (?:nahi[n]?|nahin|nhi|nahii))\\s*[.!।]?$" )
    internal fun body(line: String) = cite.replace(line, "").trim().trimEnd('.', '।', '?').trim()
    private fun norm(t: String) = ArogyaClinicalText.normalise(SopRagLanguage.digits(t))
    private fun words(t: String) = Regex("[\\p{L}\\p{M}]+").findAll(norm(t)).map { it.value }.filter { it !in generic && it.length >= 2 }.toSet()
    private fun terms(t: String): Set<String> = words(t) + ArogyaClinicalText.conceptsIn(t).filterNot { it in setOf("newborn","mother","referral","urgent") }
    private fun field(t: String): String? = when {
        ageCue.containsMatchIn(t) -> "age"
        weightCue.containsMatchIn(t) -> "weight"
        else -> null
    }
    private fun subject(t: String): String = when {
        "mother" in ArogyaClinicalText.conceptsIn(t) -> "mother"
        "newborn" in ArogyaClinicalText.conceptsIn(t) || Regex("(?i)\\bchild(?:ren)?\\b").containsMatchIn(t) -> "child"
        else -> "unspecified"
    }
    private fun equivalent(a: String, b: String): Boolean {
        val f = field(a)
        if (f != null && f == field(b)) return subject(a) == subject(b) || "unspecified" in listOf(subject(a),subject(b))
        if (subject(a) != subject(b) && "unspecified" !in listOf(subject(a),subject(b))) return false
        val x = terms(body(a)); val y = terms(body(b))
        return (x.isNotEmpty() && x == y) || norm(body(a)) == norm(body(b))
    }
    fun normalizeQuestion(text: String, explicitlyQuestion: Boolean): String? {
        val q = text.trim().replace('？', '?').trimEnd('.', '।').trim()
        if (Regex("(?i)^(?:can|could|would|will|should) you\\b|^(?:please|kindly)\\b").containsMatchIn(q)) return null
        if (q.endsWith('?')) return q.takeIf { interrogative.containsMatchIn(it) && SopRagSafety.safeQuestion(it) }
        if (!explicitlyQuestion || !interrogative.containsMatchIn(q)) return null
        return (q + "?").takeIf(SopRagSafety::safeQuestion)
    }
    /** A source must contain the requested field/topic. This is a lexical/concept screen only. */
    fun supported(question: String, sources: List<SopNavSource>): Boolean = sources.any { source ->
        val text = source.heading + "\n" + source.passage
        val q = body(question)
        when (field(q)) {
            "age" -> ageSource.containsMatchIn(text)
            "weight" -> weightSource.containsMatchIn(text)
            else -> {
                // Require all distinctive question words for same-script literal support.
                // For cross-language questions the existing concept lexicon is a limited
                // fallback; do not use generic population terms as positive evidence.
                val needed = terms(q)
                val available = terms(text)
                val concepts = ArogyaClinicalText.conceptsIn(q).filterNot { it in setOf("newborn","mother","referral","urgent") }.toSet()
                (needed.isNotEmpty() && available.containsAll(needed)) ||
                    (ArogyaClinicalText.isDevanagari(q) != ArogyaClinicalText.isDevanagari(text) && concepts.isNotEmpty() && available.containsAll(concepts))
            }
        }
    }
    fun buildTurn(questions: String, raw: String): SopClarificationTurn? {
        val reply = raw.trim()
        if (reply.isBlank() || reply.length > MAX_REPLY_CHARS) return null
        val list = questions.lines().filter { it.isNotBlank() }
        if (list.isEmpty()) return SopClarificationTurn("",reply)
        if (list.size == 1) {
            val explicit = numbered.matchEntire(reply)
            if (explicit == null && Regex("^\\s*\\p{Nd}{1,2}\\s*[:.)]\\s*$").matches(reply)) return null
            if (explicit != null && SopRagLanguage.digits(explicit.groupValues[1]) != "1") return null
            val value = explicit?.groupValues?.get(2)?.trim() ?: reply
            return SopClarificationTurn(questions,reply,listOf(SopQuestionReply(list.single(), value)))
        }
        val indexed = linkedMapOf<Int,String>()
        for (line in reply.lines().filter { it.isNotBlank() }) {
            val match = numbered.matchEntire(line) ?: return null
            val i = SopRagLanguage.digits(match.groupValues[1]).toIntOrNull() ?: return null
            val value = match.groupValues[2].trim()
            if (i !in 1..list.size || value.isBlank() || indexed.put(i,value)!=null) return null
        }
        if (indexed.size != list.size) return null
        return SopClarificationTurn(questions,reply,list.mapIndexed { i,q -> SopQuestionReply(q,indexed.getValue(i+1)) })
    }
    fun replies(turn: SopClarificationTurn): List<SopQuestionReply> = if (turn.responses.isNotEmpty()) turn.responses
        else buildTurn(turn.questions,turn.reply)?.responses.orEmpty()
    fun wasAsked(question: String, turns: List<SopClarificationTurn>): Boolean = turns.any { turn ->
        // Previously asked but unmapped legacy replies are not treated as verified facts.
        replies(turn).any { equivalent(it.question,question) }
    }
    fun dedupe(questions: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (q in questions) if (out.none { equivalent(q,it) }) out += q
        return out
    }
    private fun ageKey(value: String, unit: String): String {
        val n = value.toDouble()
        return when {
            unit.startsWith("year") || unit.startsWith("yr") || unit in listOf("saal","साल","वर्ष") -> "month:${n*12}"
            unit.startsWith("month") || unit in listOf("mahine","mahina","महीने","महीना","माह") -> "month:$n"
            unit.startsWith("week") || unit in listOf("hafte","hafta","सप्ताह","हफ्ते","हफ़्ते") -> "day:${n*7}"
            else -> "day:$n"
        }
    }
    private fun explicitAges(text: String) = explicitAge.findAll(norm(text)).map { m ->
        if(m.groupValues[1].isNotBlank()) ageKey(m.groupValues[1],m.groupValues[2]) else ageKey(m.groupValues[3],m.groupValues[4])
    }.toList()
    private fun weights(text: String) = weightValue.findAll(norm(text)).map { it.groupValues[1].toDouble() }.toList()
    /** Only explicit values. A reply without units is not promoted to age or weight. */
    fun known(question: String, original: String, turns: List<SopClarificationTurn>, attachment: String): Boolean {
        val f = field(question) ?: return false
        val facts = listOf(original, attachment) + turns.filter { it.questions.isBlank() }.map { it.reply }
        // Do not borrow another person's age or weight. A multi-person statement has no
        // unambiguous subject assignment; only the explicitly paired response is usable here.
        val mapped = turns.flatMap(::replies).filter { field(it.question)==f && equivalent(it.question,question) }
        val matchedFacts = facts.filter { fact ->
            val concepts = ArogyaClinicalText.conceptsIn(fact)
            !("mother" in concepts && "newborn" in concepts) &&
                (subject(question)==subject(fact) || subject(fact)=="unspecified" || subject(question)=="unspecified")
        }
        return when (f) {
            "age" -> matchedFacts.any { !SopRagLanguage.negativeOrUncertain(it) && explicitAges(it).isNotEmpty() } || mapped.any { !SopRagLanguage.negativeOrUncertain(it.reply) && ageValue.findAll(norm(it.reply)).count() == 1 && ageValue.containsMatchIn(norm(it.reply)) }
            "weight" -> matchedFacts.any { !SopRagLanguage.negativeOrUncertain(it) && weights(it).isNotEmpty() } || mapped.any { !SopRagLanguage.negativeOrUncertain(it.reply) && weights(it.reply).size == 1 }
            else -> false
        }
    }
    /** Stop rather than decide which of two incompatible reported measurements/patient facts is true. */
    fun possibleFactConflict(original: String, turns: List<SopClarificationTurn>, attachment: String): Boolean {
        val facts = listOf(original,attachment) + turns.map { it.reply }
        val ages = facts.flatMap(::explicitAges) + turns.flatMap(::replies).filter { field(it.question)=="age" }.flatMap { pair ->
            ageValue.findAll(norm(pair.reply)).map { ageKey(it.groupValues[1],it.groupValues[2]) }.toList()
        }
        val weights = facts.flatMap(::weights)
        if (ages.distinct().size>1 || weights.distinct().size>1) return true
        val all = turns.flatMap(::replies).filterNot { unknown.matches(norm(it.reply)) }
        return all.indices.any { i -> all.drop(i+1).any { b ->
            val a = all[i]
            val x=norm(a.reply).trimEnd('.', '।'); val y=norm(b.reply).trimEnd('.', '।')
            equivalent(a.question,b.question) && ((x in setOf("yes","हाँ","हां","haan","han","ha") && y in setOf("no","नहीं","नही","nahi","nahin","nhi","nahii","nah")) || (y in setOf("yes","हाँ","हां","haan","han","ha") && x in setOf("no","नहीं","नही","nahi","nahin","nhi","nahii","nah")))
        } }
    }
    /** Unknown or unit-less answers do not become established patient facts simply because
     * the question was asked. This check does not infer an answer to an unrelated field. */
    fun unresolvedReplies(original: String, turns: List<SopClarificationTurn>, attachment: String): Boolean =
        turns.flatMap(::replies).any { pair ->
            val q = pair.question
            if (field(q) != null) !known(q,original,turns,attachment)
            else unknown.matches(norm(pair.reply))
        }
    fun supportForIndependentReview(original: String, sources: List<SopNavSource>): Set<Int> {
        val keyTerms = terms(original)
        if (keyTerms.isEmpty()) return emptySet()
        return sources.indices.filter { i ->
            val s=sources[i]; SopRagSafety.treatment(s.passage) && terms(s.heading+" "+s.passage).intersect(keyTerms).size>=2
        }.map { it+1 }.toSet()
    }
    fun exceeds(original: String, turns: List<SopClarificationTurn>, attachment: String): Boolean =
        SopOnDeviceRag.workerFacts(original,turns,attachment).length > MAX_WORKER_CHARS ||
            SopOnDeviceRag.conversation(original,turns,attachment).length > MAX_CONTEXT_CHARS
}
