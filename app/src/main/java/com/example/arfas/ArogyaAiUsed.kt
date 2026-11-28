package com.example.arfas

/**
 * "Which model gave this answer?" for the small tag beside every AI result. Turns the engine text each feature
 * already records ("On-phone model (offline): gemma-3n-E2B…", "Qwen3.8 27B (Groq, online): read the photo ·
 * On-phone rules…") into the steps that ran, in order, each named honestly. Pure Kotlin (host-tested).
 */
object ArogyaAiUsed {
    data class Step(val model: String, val maker: String, val online: Boolean, val ai: Boolean, val raw: String) {
        /** Tried but its answer was not used ("Qwen3.8 27B … — not used: no reply in 20 s"). */
        val notUsed: Boolean get() = raw.contains("not used", ignoreCase = true)
        val why: String get() = raw.substringAfter("not used:", "").trim()
    }

    private fun step(part: String): Step? {
        val p = part.trim().trim('+', '·', ' ')
        if (p.isBlank()) return null
        val l = p.lowercase()
        return when {
            // BuildHybridAI 2026 (competition copy): Firebase AI Logic hybrid inference.
            "gemini nano" in l -> Step("Gemini Nano", "Google, on this phone (Firebase AI Logic)", false, true, p)
            "gemini" in l && "firebase" in l -> Step(p.substringBefore(" via Firebase").substringBefore(" (").trim().ifBlank { "Gemini" }, "Google, cloud (Firebase AI Logic)", true, true, p)
            "muse spark" in l || "muse-spark" in l || "pramaan • online" in l -> Step("Muse Spark 1.3", "Meta", true, true, p)
            "glimmer" in l -> Step("Muse Glimmer 30B", "Meta, via Together AI", true, true, p)
            "qwen" in l || "groq" in l || "arogyadoot • online" in l -> Step("Qwen3.8 27B", "Alibaba open weights, via Groq", true, true, p)
            "gemma" in l -> Step("Gemma 3n E2B", "Google open weights", false, true, p)
            "sam" in l.split(Regex("[^a-z0-9.]+")) || "sam 3" in l || "sam-3" in l -> Step("SAM 3.1", "Meta", true, true, p)
            "muse voice" in l || "voice transcribe" in l -> Step("Muse Voice Transcribe", "Meta", true, true, p)
            "whisper" in l -> Step("Whisper (whisper.cpp)", "OpenAI open weights", false, true, p)
            "llama" in l || "on-phone model" in l || "pramaan • offline" in l || "phone model" in l || "local model" in l ->
                Step("Llama 3.2 3B Instruct", "Meta open weights", false, true, p)
            "arogyadoot • offline" in l -> Step("Gemma 3n E2B", "Google open weights", false, true, p)
            "ml kit" in l || "mlkit" in l -> Step("ML Kit text recognition", "Google", false, true, p)
            "rule" in l || "regex" in l || "pattern" in l || "नियम" in p -> Step("Fixed rules (not AI)", "ArogyaDoot", false, false, p)
            "e5" in l || "rerank" in l || "guide search" in l -> Step("multilingual-e5-small + mMiniLMv2 re-ranker", "open weights", false, true, p)
            "offline" in l || "ऑफ़लाइन" in p -> Step(p, "", false, true, p)
            else -> Step(p, "", true, true, p)
        }
    }

    /** The steps behind one engine label, in the order they ran (duplicates removed). */
    fun steps(engine: String): List<Step> =
        engine.split(" · ", " + ", " → ").mapNotNull { step(it) }.distinctBy { it.model }

    /** True when the answer itself came from a cloud model (a cloud step tried but not used does not count). */
    fun online(engine: String): Boolean = steps(engine).any { it.online && it.ai && !it.notUsed && it.maker.isNotBlank() }

    /** Short text for the tag: the model that made the answer (a cloud model if one did), e.g. "✨ Qwen3.8 27B". */
    fun short(engine: String): String {
        val s = steps(engine)
        val used = s.filter { !it.notUsed }
        val main = used.firstOrNull { it.online && it.ai } ?: used.firstOrNull { it.ai && it.model.startsWith("Gemma") } ?: used.firstOrNull { it.ai } ?: used.firstOrNull()
            ?: return ""
        return (if (main.ai) "✨ " else "⚙ ") + main.model + if (main.online) " ☁" else " 📴"
    }
}

/** Why a Cloud-first answer came from the phone, in words the ASHA (and a judge) understands. Pure; host-tested. */
object ArogyaCloudOutcome {
    /** "Qwen3.8 27B (Groq) • online — not used: <reason>", or null when the cloud answer was used / not tried. */
    fun why(outcome: String, engineLabel: String, providerStatus: String = ""): String? {
        // An old Meta key no longer reaches here in the app (its label is "Unsupported key – add a Groq key");
        // the legacy label is kept so saved answers and the AI-used panel still read it as one step.
        val model = if (engineLabel.contains("Muse")) "Muse Spark 1.3 (Meta) • online" else if (engineLabel == "none" || engineLabel.isBlank()) "Cloud model • online" else "$engineLabel • online"
        val reason = when {
            outcome == "ok" -> return null
            outcome == "unavailable" && ArogyaFlags.googleHybrid -> if (providerStatus == "NO_KEY") "cloud Gemini (Firebase) is not ready" else "no internet"
            outcome == "unavailable" -> when (providerStatus) {
                "NO_KEY" -> "no Groq key saved"
                "AUTH_FAILED" -> "the Groq key was rejected — check it in Settings"
                "RATE_LIMITED" -> "Groq's rate limit reached — try again in a minute"
                "" -> "no internet or no cloud key"
                else -> "no internet"
            }
            outcome == "timeout:first_token" -> "no reply within 20 s"
            outcome == "timeout:idle" -> "stopped replying for 15 s"
            outcome.startsWith("timeout") -> "took longer than 2 minutes"
            outcome.startsWith("rejected:") -> "its answer did not pass the guide check (" + when (val r = outcome.removePrefix("rejected:")) {
                "unsupported_numeric_claim" -> "a number not in the guide"
                "term_swap" -> "a term changed from the guide"
                "low_coverage", "insufficient_coverage" -> "too little from the guide"
                else -> r.replace('_', ' ')
            } + ")"
            else -> "the cloud call failed"
        }
        return "$model — not used: $reason"
    }
}
