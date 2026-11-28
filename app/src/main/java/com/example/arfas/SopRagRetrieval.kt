package com.example.arfas

import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** Only Ask SOP uses these ranking/packing helpers. No medical term lists or clinical classification. */
internal object SopRagRetrieval {
    /** Keep independent search lanes usable after a recoverable failure. Cancellation must propagate. */
    suspend fun <T> laneOrNull(onFailure: (Exception) -> Unit, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure(e)
        null
    }
    private val token = Regex("[\\p{L}\\p{M}\\p{N}]+")
    private val prefix = Regex("(?i)^\\s*(?:[-*•]\\s+|\\d{1,2}[.)]\\s+|(?:search query|query|search phrase)\\s*:\\s*)")
    // Generic search boilerplate ONLY, for deduplication, never for modifying facts or retrieval text.
    private val filler = setOf("official", "guideline", "guidelines", "guidance", "information", "recommendation", "recommendations",
        "protocol", "protocols", "search", "query", "queries")
    private val narrative = Regex("(?i)^(?:here (?:are|is)|i (?:am|can|cannot|could|would|will)|you (?:should|can|must|need)|please (?:consult|contact|note)|as an ai|answer\\s*:|question\\s*:|clarif(?:y|ication)\\s*:|important disclaimer|disclaimer\\s*:|the (?:answer|following|best way)|these are)\\b")
    private val headings = Regex("(?i)^(?:search (?:queries|phrases)|queries|questions|answer|summary|recommendations|guidelines|none|n/a|yes|no|unknown|insufficient)\\s*:?$")
    fun words(t: String): List<String> = token.findAll(Normalizer.normalize(t, Normalizer.Form.NFKC).lowercase(Locale.ROOT)).map { it.value }.toList()
    private fun normalized(t: String): String = Normalizer.normalize(t, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).trim().replace(Regex("\\s+"), " ")
    // Quantities and punctuation can change meaning (e.g. 5-7 vs 5/7); exact text in those cases.
    private val meaningfulPunctuation = Regex("[0-9/+=<>%−–-]")
    fun signature(t: String): String = if (meaningfulPunctuation.containsMatchIn(t) || t.any { it.isDigit() })
        normalized(t) else words(t).filterNot { it in filler }.ifEmpty { words(t) }.joinToString(" ")
    private fun sameSearch(a: String, b: String): Boolean = signature(a) == signature(b)
    fun phrases(raw: String?, limit: Int): List<String> {
        val clean = SopOnDeviceRag.clean(raw)
        // A mixed prose/list response is not a trustworthy search plan. Reject whole paragraphs.
        if (clean.length > 1200 || clean.lines().size > 8) return emptyList()
        val phrases = mutableListOf<String>()
        for (line in clean.lines()) {
            val phrase = prefix.replace(prefix.replace(line.trim(), "").trim(), "").trim().removeSurrounding("**").removeSurrounding("`").trim()
            if (phrase.isEmpty() || headings.matches(phrase)) continue
            val terms = words(phrase)
            if (phrase.length !in 3..180 || terms.size !in 1..18 || !phrase.any { it.isLetter() } ||
                phrase.any { it.isISOControl() || it in "[]|<>?!;:" } ||
                phrase.endsWith('.') || phrase.contains(Regex("[.!?]\\s")) || narrative.containsMatchIn(phrase)) return emptyList()
            if (phrases.none { sameSearch(it, phrase) }) phrases += phrase
        }
        // A malformed extra phrase should not silently hide a distinct concern.
        return phrases.takeIf { it.size <= limit }.orEmpty()
    }
    fun newQueries(proposed: List<String>, existing: List<String>): List<String> {
        val out = mutableListOf<String>()
        for (q in proposed) if ((existing + out).none { sameSearch(it, q) }) out += q
        return out
    }
    fun key(s: SopNavSource) = s.docId to s.chunkId
    /** Candidates read from each arm (E5 and BM25) before fusion; the fused lane keeps SopOnDeviceRag.LANE_DEPTH. */
    const val HYBRID_ARM_DEPTH = 20
    /** Standard reciprocal-rank fusion (k = 60) of two ranked lists of row ids, best first; ties keep the E5 order, then
     *  the BM25 order. Within ONE search lane only (the same query); lanes are still interleaved by [roundRobin]. */
    fun fuse(dense: List<Int>, lexical: List<Int>, limit: Int, k: Int = 60): List<Int> {
        val d = HashMap<Int, Int>(); dense.forEachIndexed { i, r -> d.putIfAbsent(r, i + 1) }
        val l = HashMap<Int, Int>(); lexical.forEachIndexed { i, r -> l.putIfAbsent(r, i + 1) }
        fun score(r: Int) = (d[r]?.let { 1.0 / (k + it) } ?: 0.0) + (l[r]?.let { 1.0 / (k + it) } ?: 0.0)
        return (d.keys + l.keys).sortedWith(compareByDescending<Int> { score(it) }
            .thenBy { d[it] ?: Int.MAX_VALUE }.thenBy { l[it] ?: Int.MAX_VALUE }).take(limit)
    }
    /** Preserve the upstream rank order in each independently searched topic. No RRF or scores
     * compared across different questions. Interleave only when several topics were retrieved. */
    fun roundRobin(lanes: List<List<SopNavSource>>): List<SopNavSource> {
        val out=ArrayList<SopNavSource>()
        val seen=hashSetOf<Pair<String,String>>()
        for (rank in 0 until (lanes.maxOfOrNull { it.size } ?: 0)) for (lane in lanes) {
            val source=lane.getOrNull(rank) ?: continue
            if(seen.add(key(source))) out+=source
        }
        return out
    }
    data class Packet(val evidence:List<SopNavSource>,val extra:List<SopNavSource>,val omittedLanes:Int,val tokens:Int = 0)
    fun packTopFive(lanes:List<List<SopNavSource>>,cap:Int,fits:(List<SopNavSource>)->Boolean):Packet {
        val ordered=roundRobin(lanes)
        val evidence=ArrayList<SopNavSource>()
        for(source in ordered) {
            if(evidence.size>=cap) break
            if(fits(evidence+source)) evidence+=source
        }
        val keys=evidence.map(::key).toSet()
        val omitted=lanes.count { lane -> lane.none { key(it) in keys } }
        return Packet(evidence,ordered.filterNot { key(it) in keys }.take(3),omitted)
    }
}
