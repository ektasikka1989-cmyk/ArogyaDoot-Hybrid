import com.example.arfas.*

// 28 Nov 2026 (gap D16): Ask SOP questions lose registered names, phone numbers and e-mails before the cloud.
private var pass = 0
private var fail = 0
private fun check(name: String, ok: Boolean, detail: String = "") {
    if (ok) { pass++; println("PASS $name") } else { fail++; println("FAIL $name $detail") }
}

fun main() {
    val names = listOf("Sunita Devi", "Asha", "Ram Kumar", "", "Al")
    val a = ArogyaOnlinePolicy.scrubKnownPeople("sunita devi ka bachcha 9 mahine ka hai, vaccine chhoot gaya", names)
    check("two-word name removed in any case", a.startsWith("[name removed] ka bachcha"), a)
    val b = ArogyaOnlinePolicy.scrubKnownPeople("What should the ASHA do when Asha has fever?", names)
    check("one-word name: exact case only", b == "What should the ASHA do when [name removed] has fever?", b)
    val c = ArogyaOnlinePolicy.scrubKnownPeople("Call 98765 43210 or mail x.y@abc.in about Ram Kumar", names)
    check("phone, e-mail and name removed", !c.contains("98765") && !c.contains("abc.in") && !c.contains("Ram Kumar"), c)
    val d = ArogyaOnlinePolicy.scrubKnownPeople("Give 2 doses of OPV at 6 weeks", names)
    check("medical question unchanged", d == "Give 2 doses of OPV at 6 weeks", d)
    val e = ArogyaOnlinePolicy.scrubKnownPeople("Asharani is pregnant", names)
    check("part of a longer word not removed", e == "Asharani is pregnant", e)
    println("KnownPeopleScrubTest: $pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
