import com.example.arfas.*

// 28 Nov 2026: the demo photo showed age 239 (the age cell had picked up "23 9000000301" and the first 3 digits were taken).
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

fun main() {
    check("age with the next value glued on", ArogyaPersonCsv.toBeneficiary(mapOf("name" to "Sarita Yadav", "age" to "23 9000000301")).age == "23")
    check("newborn age 0 kept", ArogyaPersonCsv.toBeneficiary(mapOf("name" to "Baby", "age" to "0")).age == "0")
    check("impossible age left empty", ArogyaPersonCsv.toBeneficiary(mapOf("name" to "Asha", "age" to "239")).age == "")
    check("age with unit", ArogyaPersonCsv.toBeneficiary(mapOf("name" to "Asha", "age" to "25 yrs")).age == "25")
    val src = "Sarita Yadav Ramesh Yadav 23 9000000301 H-051 Rampur Pregnant 26/08/2026"
    val g = ArogyaPersonExtract.ground(mapOf("age" to "239", "phone" to "9000000301", "household" to "H-051"), src)
    check("AI age not standing alone in the photo text is dropped", "age" !in g && g["phone"] == "9000000301" && g["household"] == "H-051", g.toString())
    check("AI age found in the photo text is kept", ArogyaPersonExtract.ground(mapOf("age" to "23"), src)["age"] == "23")
    println("PersonAgeTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
