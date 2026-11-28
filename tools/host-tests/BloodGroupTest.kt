import com.example.arfas.*

// 28 Nov 2026: speech-to-text heard "blood group" as "LUD Group"; the form field now holds only the blood group.
fun main() {
    var fail = 0
    listOf("LUD Group B positive" to "B+", "AB -ve" to "AB-", "O neg" to "O-", "A+" to "A+", "blood group o positive" to "O+",
        "Group not done" to null, "B पॉजिटिव" to "B+").forEach { (input, want) ->
        val got = bloodGroup(input)
        if (got == want) println("PASS $input -> $got") else { fail++; println("FAIL $input -> $got (want $want)") }
    }
    println("BloodGroupTest: ${7 - fail} passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
