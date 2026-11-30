import com.example.arfas.*
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

// 29 Nov 2026: end-to-end Ask SOP run on a laptop. The app's own SopOnDeviceRag code (planner, search lanes,
// re-ranker shortlist, pick, answer, decision, one problem at a time) talks to tools/eval/hybrid_sop/e2e/server.py,
// which serves the app's E5 + BM25 lane, the app's re-ranker and a small local model (Gemma 3n E2B, standing in for
// Gemini Nano with the same 4000-token request limit).
// Usage: SopE2EKt <questions.tsv> <out.jsonl> [http://127.0.0.1:8765]
private val http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).build()
private lateinit var base: String
private fun post(path: String, body: JSONObject): JSONObject {
    val req = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofMinutes(20))
        .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build()
    // Test harness only: one retry when the local server drops an idle keep-alive connection.
    val res = try { http.send(req, HttpResponse.BodyHandlers.ofString()) } catch (e: java.io.IOException) { Thread.sleep(500); http.send(req, HttpResponse.BodyHandlers.ofString()) }
    val o = JSONObject(res.body()); if (o.has("error")) throw IllegalStateException(o.getString("error")); return o
}
private fun src(o: JSONObject) = SopNavSource(o.getString("chunkId"), o.getString("docId"), o.getString("title"),
    o.optInt("page", -1).takeIf { it > 0 }, o.optString("locator"), SopRagPages.usableHeading(o.optString("heading")), o.getString("passage"),
    o.optString("url"), authority = o.optString("authority"), documentStatus = o.optString("documentStatus"),
    publicationDate = o.optString("publicationDate"), effectiveDate = o.optString("effectiveDate"), score = o.optDouble("score", 0.0).toFloat())

fun main(args: Array<String>) {
    base = args.getOrElse(2) { "http://127.0.0.1:8765" }
    val out = File(args[1])
    val done = if (out.exists()) out.readLines().mapNotNull { runCatching { JSONObject(it) }.getOrNull() }.map { it.getString("id") + "|" + it.getString("mode") }.toSet() else emptySet()
    val qs = File(args[0]).readLines().drop(1).filter { it.isNotBlank() }.map { it.split('\t') }
    for (q in qs) {
        val (id, lang, kind, question) = q
        for (mode in (args.getOrNull(3)?.split(',') ?: listOf("per_problem", "one_answer"))) {
            val perProblem = mode == "per_problem"
            if ("$id|$mode" in done) continue
            val trace = mutableListOf<String>(); var work: SopProblemAnswers.Work? = null
            val genMs = mutableListOf<Long>()
            val engine = SopOnDeviceRag(
                infer = { prompt, tokens ->
                    try { val r = post("/gen", JSONObject().put("prompt", prompt).put("max", tokens)); genMs += r.getLong("ms"); r.getString("text") }
                    catch (e: Exception) { System.err.println("INFER_FAILED $id ${e.javaClass.simpleName}: ${e.message?.take(300)}"); synchronized(trace) { trace += "rag infer_error ${e.javaClass.simpleName}: ${e.message?.take(200)}" }; throw e }
                },
                retrieve = { query -> val r = post("/retrieve", JSONObject().put("q", query))
                    SopRetrievalLane((0 until r.getJSONArray("sources").length()).map { src(r.getJSONArray("sources").getJSONObject(it)) }, false, r.getDouble("best").toFloat()) },
                trace = { synchronized(trace) { trace += it } },
                contextLimit = { 4000 },
                deadlineMs = 3_600_000L,   // laptop CPU is not the phone: no time limit here; model time is reported per call
                rerank = { pairs -> val r = post("/rerank", JSONObject().put("pairs", JSONArray(pairs.map { JSONArray(listOf(it.first, it.second)) })))
                    val a = r.getJSONArray("scores"); FloatArray(a.length()) { a.getDouble(it).toFloat() } },
                citeSupport = { System.getenv("CITE_SUPPORT") != "0" },
                perProblem = { perProblem }, parallel = { false }, answerAll = { mode == "all6" || mode == "all6q" || mode == "all6v2" || mode == "all6v3" }, alwaysOwnWords = { mode == "all6q" }, answeredBy = { "Gemma 3n E2B (laptop stand-in)" },
                onWork = { w -> work = w })
            SopRagAnswer.useV2 = mode == "all6v2" || mode == "all6v3"
            SopRagAnswer.sickCheck = mode == "all6v3"   // 29 Nov 2026: SICK NOW line before ACTION
            val t0 = System.currentTimeMillis()
            val r = runCatching { runBlocking { engine.search(SopNavPlan(question), emptyList(), "") } }
            val res = r.getOrNull()
            val o = JSONObject().put("id", id).put("lang", lang).put("kind", kind).put("mode", mode).put("q", question)
                .put("wall_ms", System.currentTimeMillis() - t0).put("model_ms", JSONArray(genMs))
            if (res == null) o.put("error", r.exceptionOrNull().toString())
            else o.put("status", res.status).put("action", res.action).put("answer", res.answer).put("interpretation", JSONArray(res.interpretation))
                .put("uncovered", JSONArray(res.uncovered)).put("follow_up", res.followUp)
                .put("cards", JSONArray(res.cards.map { c -> JSONObject().put("n", c.citations.firstOrNull() ?: 0).put("title", c.source.title)
                    .put("page", c.source.page ?: -1).put("concern", c.concern).put("heading", c.source.heading).put("text", c.text.take(700)) }))
            work?.let { o.put("problems", SopProblemAnswers.toJson(it).getJSONArray("problems")) }
            o.put("trace", JSONArray(trace.filter { it.startsWith("rag plan") || it.startsWith("rag pick") || it.startsWith("rag decision") || it.startsWith("rag problem") || it.startsWith("rag evidence") || it.startsWith("rag result") || it.startsWith("rag infer_") }))
            out.appendText(o.toString() + "\n")
            println("$id $mode status=${res?.status} problems=${work?.problems?.size ?: 0} wall=${(System.currentTimeMillis() - t0) / 1000}s")
            // A question with one problem runs the same code in both modes: the second run is skipped.
            if (perProblem && (work == null) && args.getOrNull(3) == null) {
                out.appendText(JSONObject(o.toString()).put("mode", "one_answer").put("same_as_per_problem", true).toString() + "\n"); break
            }
        }
    }
}
