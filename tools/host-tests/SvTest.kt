import com.example.arfas.*
import kotlinx.coroutines.runBlocking
// 13 Nov 2026 (SV2): the one-stage search's ranking rules. The full algorithm was also checked against the Python
// prototype on 25 real questions (same candidates and re-ranker scores -> the same passages in the same order, 25/25).
private var pass = 0; private var fail = 0
private fun check(n: String, ok: Boolean, d: String = "") { if (ok) { pass++; println("PASS $n") } else { fail++; println("FAIL $n $d") } }
fun main() = runBlocking {
    check("topIndexes best first, ties by index", GenericKbSearchV2.topIndexes(floatArrayOf(1f, 3f, 3f, 2f), 3).toList() == listOf(1, 2, 3))
    // One phrasing: fusion keeps the re-ranker's order.
    check("one phrasing = re-ranker order", GenericKbSearchV2.fuse(listOf(floatArrayOf(0.1f, 2f, 1f))).toList() == listOf(1, 2, 0))
    // Two phrasings that disagree: a passage good for both beats one good for only one.
    val a = floatArrayOf(5f, 4f, 3f, 2f, 1f); val b = floatArrayOf(1f, 4f, 3f, 2f, 5f)
    check("good for both phrasings rises", GenericKbSearchV2.fuse(listOf(a, b)).first() == 1, GenericKbSearchV2.fuse(listOf(a, b)).toList().toString())
    check("phrasings: user's words first, no duplicates", GenericKbSearchV2.phrasings("Bachhe ko dast", listOf("child has diarrhoea", "bachhe ko DAST", " ")) == listOf("Bachhe ko dast", "child has diarrhoea"))
    check("phrasings: blank user words dropped", GenericKbSearchV2.phrasings("  ", listOf("x")) == listOf("x"))
    // rank(): union of lanes, all candidates re-ranked per phrasing.
    val texts = mapOf("a" to "malaria fever chills", "b" to "dengue fever", "c" to "fever general")
    val r = GenericKbSearchV2.rank(listOf("fever shivering"), { listOf(listOf("b", "c")) }, { listOf("a") }, { ids -> ids }, { it }, { texts.getValue(it) },
        { _, ps -> FloatArray(ps.size) { if ("chills" in ps[it]) 9f else 1f } })
    check("candidate from keywords only can win", r.first().item == "a" && r.first().rerank == 9f, r.toString())
    check("every candidate kept once", r.map { it.item }.sorted() == listOf("a", "b", "c"))
    // Without the re-ranker: meaning and keyword ranks fused, never empty.
    val nr = GenericKbSearchV2.rank(listOf("q"), { listOf(listOf("b", "c")) }, { listOf("b", "a") }, { it }, { it }, { it }, null)
    check("no re-ranker: passage first in both lanes wins", nr.first().item == "b" && nr.first().rerank == null, nr.toString())
    check("nothing found -> empty", GenericKbSearchV2.rank(listOf("q"), { listOf(emptyList()) }, { emptyList() }, { it }, { it }, { it }, null).isEmpty())
    check("missing passages dropped", GenericKbSearchV2.rank(listOf("q"), { listOf(listOf("x", "y")) }, { emptyList() }, { ids -> ids.filter { it == "y" } }, { it }, { it }, null).map { it.item } == listOf("y"))
    println(if (fail == 0) "ALL PASS ($pass)" else "FAILED $fail of ${pass + fail}"); if (fail > 0) kotlin.system.exitProcess(1)
}
