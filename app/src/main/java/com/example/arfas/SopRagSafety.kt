package com.example.arfas

/** Ask SOP-only safety gate. Exact provenance is necessary, never proof of patient applicability. */
internal object SopRagSafety {
    enum class Reason { SOURCE_EXTRACT, BAD_CITATION, NOT_SOURCE_EXTRACT, CONTRADICTION_SCREEN,
        MEDICATION_REVIEW_REQUIRED, CONTEXT_REVIEW_REQUIRED }
    data class Review(val reason: Reason, val text: String = "", val referralExcerpt: Boolean = false) {
        val accepted: Boolean get() = reason == Reason.SOURCE_EXTRACT
    }

    private val cite = Regex("\\[[sS]?\\d+(?:\\s*[,;]\\s*[sS]?\\d+)*]")
    private fun plain(t: String) = t.replace(Regex("\\s+"), " ").trim()
    private fun comparable(t: String) = plain(t).trimEnd('.', '।').trimEnd()
    private fun body(t: String) = cite.replace(t, "").trim()
    // Existing medication, supplement and dose classifiers are negative gates, not approvals.
    internal fun treatment(t: String): Boolean = ArogyaEvidenceSafety.medication(t) ||
        ArogyaEvidenceSafety.supplement(t) != null || ArogyaDoseCheck.isDoseQuestion(t)

    // A complete contiguous extract of complete sentences. Do not interpret OCR line breaks
    // as sentence boundaries (they can split a condition, unit or table row).
    internal fun exactExtract(statement: String, passage: String): String? {
        val s = comparable(statement)
        if (s.isBlank()) return null
        val p = plain(passage)
        if (comparable(p) == s) return p
        val sentences = p.split(Regex("(?<=[.!?।])\\s+")).filter { it.isNotBlank() }
        for (i in sentences.indices) {
            val block = StringBuilder()
            for (j in i until sentences.size) {
                if (j > i) block.append(' ')
                block.append(sentences[j])
                if (comparable(block.toString()) == s) return block.toString()
                if (block.length > s.length + 4) break
            }
        }
        return null
    }

    internal fun urgentReferralExcerpt(t: String): Boolean {
        // Only prioritise the original source wording; never infer urgency/applicability from
        // this label. The existing independently evaluated danger-sign alert remains separate.
        val concepts = ArogyaClinicalText.conceptsIn(t)
        val direct = Regex("(?i)\\brefer(?:red)?(?: [\\p{L}]+){0,4} (?:urgently|immediately)\\b|\\b(?:urgent|immediate) referral\\b|तुरंत रे[फफ़]र|तत्काल रे[फफ़]र")
        val negative = Regex("(?i)\\b(?:no need|not necessary|not urgent|do not refer|never refer|no urgent|without referral|delay referral)\\b|रे[फफ़]र न करें|ज़रूरत नहीं")
        return "referral" in concepts && "urgent" in concepts && direct.containsMatchIn(t) &&
            !negative.containsMatchIn(t) && !treatment(t)
    }

    fun review(line: String, sources: List<SopNavSource>, facts: String): Review {
        val ids = SopOnDeviceRag.citations(line) ?: return Review(Reason.BAD_CITATION)
        if (ids.isEmpty() || ids.any { it !in 1..sources.size }) return Review(Reason.BAD_CITATION)
        val claim = body(line)
        val chosen = ids.map { sources[it-1] }
        // Each citation must itself support the extract. No pooling numbers or clinical words
        // across unrelated sources to manufacture a claim.
        val matches = chosen.map { exactExtract(claim, it.passage) ?: return Review(Reason.NOT_SOURCE_EXTRACT) }
        // Keep the pre-existing contradiction screen as a veto only, not as positive proof.
        for (id in ids) {
            val source = sources[id-1]
            val evidence = mapOf("S$id" to source.passage)
            val v = ArogyaClinicalGrounding.verifySopQuote("${matches[ids.indexOf(id)].trimEnd('.', '।', '!', '?')} [S$id]", evidence, emptyList(), facts)
            if (!v.accepted || v.statements.isEmpty()) return Review(Reason.CONTRADICTION_SCREEN)
        }
        // 20 Nov 2026 (approved rule): a medicine dose or vaccine schedule that is an exact extract of the
        // cited guideline is guideline content, not clinical advice. It is no longer withheld; instead it is
        // shown with its complete single source passage below, so age/weight bands, contraindications and
        // other conditions stay attached. No dose conversion, strength selection or combination is done here.
        val referral = urgentReferralExcerpt(claim)
        val fullContext = chosen.map { plain(it.passage) }.distinct()
        val contextual = chosen.any { comparable(it.passage) != comparable(claim) }
        // A partial clinical extract can omit the age/table/contraindication heading. Do not
        // release it as an isolated recommendation. Expand to the complete indexed source only
        // when that is an unambiguous, non-medication source. Never silently mix source blocks.
        val shown = if (contextual) {
            if (fullContext.size == 1) fullContext.single()
            else {
                // A stand-alone, conditional urgent referral sentence can still be quoted from a
                // mixed treatment passage; the complete source card remains visible for review.
                val conditional = Regex("(?i)\\b(?:if|when|where|in case of|for)\\b|यदि|अगर|जब")
                if (!referral || !conditional.containsMatchIn(claim) || matches.first().endsWith('?'))
                    return Review(Reason.CONTEXT_REVIEW_REQUIRED)
                matches.first()
            }
        } else matches.first()
        // Headings can carry conditions not repeated in the passage. If not already included,
        // retain the literal heading as part of the quote, never synthesize a new condition.
        val headings = chosen.map { plain(it.heading) }.filter { it.isNotBlank() }.distinct()
        if (headings.size > 1) return Review(Reason.CONTEXT_REVIEW_REQUIRED)
        val heading = headings.singleOrNull().orEmpty()
        val contextualText = if (heading.isNotBlank() && !shown.startsWith(heading)) "$heading — $shown" else shown
        // Reject embedded citation-like text, questions as recommendations, and re-screen the
        // expanded original block. Expansion must not bypass the original contradiction veto.
        if (contextualText.any { it == '[' || it == ']' } || claim.endsWith('?')) return Review(Reason.CONTEXT_REVIEW_REQUIRED)
        for (id in ids) {
            val source = sources[id-1]
            val evidence = mapOf("S$id" to (source.heading + "\n" + source.passage))
            val v = ArogyaClinicalGrounding.verifySopQuote("${contextualText.trimEnd('.', '।')} [S$id]", evidence, emptyList(), facts)
            if (!v.accepted || v.statements.isEmpty()) return Review(Reason.CONTRADICTION_SCREEN)
        }
        val rendered = contextualText.trimEnd() + " " + ids.joinToString(prefix="[",postfix="]",separator=", ")
        return Review(Reason.SOURCE_EXTRACT, rendered, referral && urgentReferralExcerpt(contextualText))
    }

    fun allow(line: String, sources: List<SopNavSource>, facts: String): Boolean = review(line, sources, facts).accepted

    /** Reject disguised advice in the clarification channel. Full relevance validation is Phase 3. */
    internal fun safeQuestion(question: String): Boolean {
        val q = plain(question)
        if (!q.endsWith('?') || q.length !in 3..300 || q.count { it == '?' } != 1 ||
            Regex("[.!।;]\\s+[^0-9]").containsMatchIn(q.dropLast(1))) return false
        // A therapeutic action framed as a question is not a request for a patient fact.
        // Recognised medication questions may only seek already-reported treatment details.
        if (treatment(q)) {
            val factual = Regex("(?i)\\b(?:already|previously|was given|were given|has taken|have taken|currently taking|did .* take|has .* taken)\\b|पहले|दी गई|ले रहे|ले रही")
            if (!factual.containsMatchIn(q)) return false
        }
        return true
    }

    /** Mechanical conflict alert for aligned literal statements with negation/quantity changes.
     * Not a semantic conflict detector; differing conditional protocols may also trigger review.
     */
    internal fun possibleConflict(sources: List<SopNavSource>, citedIds: Set<Int>): Boolean {
        val neg = Regex("(?i)\\b(?:do not|don't|must not|should not|never|not|no)\\b|नहीं|मत")
        val number = Regex("\\d+(?:[.,]\\d+)?")
        fun shape(t: String): String = plain(number.replace(neg.replace(ArogyaClinicalText.normalise(t), " "), "#"))
        data class Clause(val source: Int, val text: String, val skeleton: String, val negated: Boolean, val values: List<String>)
        val clauses = sources.flatMapIndexed { i, source ->
            plain(source.passage).split(Regex("(?<=[.!?।])\\s+")).map { raw ->
                val t = ArogyaClinicalText.normalise(raw).trimEnd('.', '।', '!')
                Clause(i+1, t, shape(t), neg.containsMatchIn(t), number.findAll(t).map { it.value }.toList())
            }
        }.filter { it.skeleton.split(' ').size >= 2 }
        return clauses.groupBy { it.skeleton }.values.any { group ->
            group.any { a -> a.source in citedIds && group.any { b -> a.source != b.source &&
                (a.negated != b.negated || a.values != b.values) } }
        }
    }

    /** A missing fact is a reason to ask, never a proof that treatment is eligible. */
    internal fun missingMedicationQuestions(sources: List<SopNavSource>, facts: String, original: String,
                                            eligible: Set<Int> = sources.indices.map { it + 1 }.toSet()): List<String> {
        val normalized = ArogyaClinicalText.normalise(SopRagLanguage.digits(facts))
        // Only detect that an explicit age was supplied; never use approximate ages to
        // authorize any treatment. The existing infant parser does not recognise years.
        val explicitYearAge = Regex("(?i)\\b(?:age|aged|umar|umr)\\s*(?:is|:|-)?\\s*\\d+\\s*(?:years?|yrs?|saal)\\b|\\b\\d+\\s*[- ]?\\s*(?:years?|yrs?)\\s*[- ]?old\\b|(?:उम्र|आयु)\\s*:?\\s*\\d+\\s*(?:वर्ष|साल)")
        val ageKnown = !SopRagLanguage.negativeOrUncertain(normalized) &&
            (ArogyaDangerSigns.textAgeDays(normalized) != null || explicitYearAge.containsMatchIn(normalized))
        val group = ArogyaDoseCheck.askedGroup(normalized)
        val child = group in setOf(ArogyaDoseCheck.Group.NEWBORN, ArogyaDoseCheck.Group.INFANT,
            ArogyaDoseCheck.Group.CHILD_UNDER5, ArogyaDoseCheck.Group.CHILD_5_9, ArogyaDoseCheck.Group.ADOLESCENT) ||
            "newborn" in ArogyaClinicalText.conceptsIn(normalized)
        val questions = mutableListOf<String>()
        val ageField = Regex("(?i)\\b(?:age|aged|years? old|months? old|days? old|young infant|newborn|children|infants?)\\b|उम्र|आयु|नवजात|शिशु")
        val weightField = Regex("(?i)\\b(?:weight|kg|kilograms?|kgs)\\b|वजन|वज़न|किलो")
        val ageIndex = sources.indices.firstOrNull { it+1 in eligible && treatment(sources[it].passage) && ageField.containsMatchIn(sources[it].heading+" "+sources[it].passage) } ?: -1
        val weightIndex = sources.indices.firstOrNull { it+1 in eligible && treatment(sources[it].passage) && weightField.containsMatchIn(sources[it].heading+" "+sources[it].passage) } ?: -1
        if (!ageKnown && ageIndex >= 0) questions += SopRagLanguage.ageQuestion(original, child) + " [${ageIndex+1}]"
        if (weightIndex >= 0 && (SopRagLanguage.negativeOrUncertain(normalized) ||
            ArogyaClinicalGrounding.quantities(normalized).none { it.unit == "kg" && it.value > 0 }))
            questions += SopRagLanguage.weightQuestion(original) + " [${weightIndex+1}]"
        return questions
    }
}
