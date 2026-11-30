import com.example.arfas.*
import com.example.arfas.ArogyaHybridPolicy.Mode

// BuildHybridAI 2026: where each request runs (Firebase AI Logic modes) and how the answer is labelled.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

fun main() {
    val p = ArogyaHybridPolicy
    check("phone-only feature never reaches the cloud", p.steps(cloudAllowed = false, cloudFirst = true, online = true, promptsDiffer = true).map { it.mode } == listOf(Mode.ONLY_ON_DEVICE))
    val scrubbed = p.steps(true, cloudFirst = false, online = true, promptsDiffer = true)
    check("scrubbed request: full text only on the phone", scrubbed.first() == ArogyaHybridPolicy.Step(Mode.ONLY_ON_DEVICE, false), "$scrubbed")
    check("scrubbed request: the cloud gets only the scrubbed text", scrubbed.drop(1).all { it.mode == Mode.ONLY_IN_CLOUD && it.cloudPrompt }, "$scrubbed")
    check("scrubbed request never uses PREFER modes", (scrubbed + p.steps(true, true, true, true)).none { it.mode == Mode.PREFER_ON_DEVICE || it.mode == Mode.PREFER_IN_CLOUD })
    check("scrubbed, cloud first, online: cloud then phone", p.steps(true, true, true, true).map { it.mode } == listOf(Mode.ONLY_IN_CLOUD, Mode.ONLY_ON_DEVICE))
    check("offline: phone only", p.steps(true, true, false, true).map { it.mode } == listOf(Mode.ONLY_ON_DEVICE) &&
        p.steps(true, false, false, false).map { it.mode } == listOf(Mode.ONLY_ON_DEVICE) &&
        p.steps(true, true, false, false).map { it.mode } == listOf(Mode.ONLY_ON_DEVICE))
    check("local first: explicit phone then cloud", p.steps(true, false, true, false).map { it.mode } == listOf(Mode.ONLY_ON_DEVICE, Mode.ONLY_IN_CLOUD))
    check("cloud first: direct cloud then explicit phone fallback", p.steps(true, true, true, false).map { it.mode } == listOf(Mode.ONLY_IN_CLOUD, Mode.ONLY_ON_DEVICE))
    check("Ask SOP context: phone limit unless cloud first online", p.sopContextTokens(false, true, true) == 4000 && p.sopContextTokens(true, true, true) == ArogyaBudget.CLOUD_CONTEXT && p.sopContextTokens(true, true, false) == 4000)
    val dev = p.label(true, "gemini-3.5-flash"); val cloud = p.label(false, "gemini-3.5-flash"); val sop = p.label(true, "x", sop = true)
    check("labels: phone label read as offline Gemini Nano", ArogyaAiUsed.steps(dev).first().model == "Gemini Nano" && !ArogyaAiUsed.online(dev), "${ArogyaAiUsed.steps(dev)}")
    check("labels: cloud label read as online Gemini", ArogyaAiUsed.online(cloud) && ArogyaAiUsed.steps(cloud).first().model == "Gemini gemini-3.5-flash", "${ArogyaAiUsed.steps(cloud)}")
    check("labels: Ask SOP UI shapes kept", sop.substringAfter("): ") == "Gemini Nano" && cloud.endsWith("(online)") && !cloud.contains(" · "))
    check("labels: phone detection", p.ranOnPhone(dev) && p.ranOnPhone(sop) && !p.ranOnPhone(cloud))
    println("HybridPolicyTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
