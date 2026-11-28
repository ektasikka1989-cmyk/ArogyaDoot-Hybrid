package com.example.arfas

/**
 * BuildHybridAI 2026 (competition copy): where each AI request runs. Pure Kotlin, host-tested (HybridPolicyTest).
 * Keeps the app's existing rules and only maps them onto Firebase AI Logic inference modes:
 *  - a request that must stay on the phone today (card reading, person extraction, an attachment) -> ONLY_ON_DEVICE;
 *  - a request whose cloud copy is scrubbed of patient details (prompt != cloudPrompt) -> the phone gets the full text
 *    (ONLY_ON_DEVICE) and the cloud only the scrubbed text (ONLY_IN_CLOUD), in the Settings order; never PREFER_*, which
 *    could send the unscrubbed text to the cloud when Gemini Nano is missing;
 *  - any other request -> PREFER_ON_DEVICE (Local first) or PREFER_IN_CLOUD (Cloud first): the SDK switches by itself
 *    (Nano missing, request over 4000 tokens, no internet). One more step on the other side runs only when the first
 *    reply failed or did not pass the feature's own check, and only when there is internet.
 */
object ArogyaHybridPolicy {
    enum class Mode { PREFER_ON_DEVICE, PREFER_IN_CLOUD, ONLY_ON_DEVICE, ONLY_IN_CLOUD }
    data class Step(val mode: Mode, val cloudPrompt: Boolean)

    /**
     * [nanoAvailable] = false when this phone reported Gemini Nano as not available (28 Nov 2026 phone log: a PREFER_ON_DEVICE
     * request then went to the cloud and failed, and the next ONLY_IN_CLOUD step sent the same request again, using the
     * free per-minute quota twice). With no Nano and internet, the request goes to the cloud once.
     */
    fun steps(cloudAllowed: Boolean, cloudFirst: Boolean, online: Boolean, promptsDiffer: Boolean, nanoAvailable: Boolean = true): List<Step> = when {
        !cloudAllowed -> listOf(Step(Mode.ONLY_ON_DEVICE, false))
        !nanoAvailable && online -> listOf(Step(Mode.ONLY_IN_CLOUD, promptsDiffer))
        promptsDiffer -> when {
            cloudFirst && online -> listOf(Step(Mode.ONLY_IN_CLOUD, true), Step(Mode.ONLY_ON_DEVICE, false))
            online -> listOf(Step(Mode.ONLY_ON_DEVICE, false), Step(Mode.ONLY_IN_CLOUD, true))
            else -> listOf(Step(Mode.ONLY_ON_DEVICE, false))
        }
        cloudFirst -> listOf(Step(Mode.PREFER_IN_CLOUD, false)) + if (online) listOf(Step(Mode.ONLY_ON_DEVICE, false)) else emptyList()
        else -> listOf(Step(Mode.PREFER_ON_DEVICE, false)) + if (online) listOf(Step(Mode.ONLY_IN_CLOUD, false)) else emptyList()
    }

    /** Output ceiling for Ask SOP's context clamp: the cloud keeps the app's budgets, the phone model its request limit. */
    fun sopContextTokens(cloudFirst: Boolean, online: Boolean, cloudAllowed: Boolean): Int =
        if (cloudAllowed && cloudFirst && online) ArogyaBudget.CLOUD_CONTEXT else ArogyaFirebaseHybridLimits.NANO_REQUEST_TOKENS

    /** Label shown on the answer: which model wrote it. Same shapes the app already reads ("On-phone model (offline): …",
     *  "… (online)"), without " · " (ArogyaAiUsed splits steps on it). [sop] = Ask SOP's own label shape. */
    fun label(onDevice: Boolean, cloudModel: String, sop: Boolean = false): String = when {
        onDevice && sop -> "On this phone (offline): Gemini Nano"
        onDevice -> "On-phone model (offline): Gemini Nano"
        else -> "Gemini $cloudModel via Firebase (online)"
    }
}

/** True when a feature's engine label says the phone (not the cloud) made the result. */
fun ArogyaHybridPolicy.ranOnPhone(label: String): Boolean = label.startsWith("On-phone") || label.startsWith("On this phone")

/** Documented Firebase AI Logic on-device limit, kept here so pure code and host tests can use it. */
object ArogyaFirebaseHybridLimits { const val NANO_REQUEST_TOKENS = 4000 }
