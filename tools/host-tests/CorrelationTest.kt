import com.example.arfas.*
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

/*
 * 24 Nov 2026 (project owner): the three demo workflows end to end through the app's own save path (the same calls as
 * ArogyaVisitSave.save and the card-photo Apply), then: does every card, register and the ASHA diary say the same
 * thing about the same person, and does nothing touch anyone else?
 */
private var n = 0; private var fails = 0
private fun check(name: String, ok: Boolean, info: Any? = null) { if (ok) { n++; println("PASS $name") } else { fails++; println("FAIL $name ${info ?: ""}") } }
private val DIR = File("../../app/src/main/assets/doc_templates")
private val H = ArogyaDocRender.DocHeader("Uttar Pradesh", "Sitapur", "Mishrikh", "Rampur SC", "Sunita Devi")

/** Exactly what ArogyaVisitSave.save does (without the Android store and queue). */
private fun save(r: RegistryData, b: Beneficiary, spec: FormSpec, col: Int, v: Map<String, String>, today: LocalDate): Pair<RegistryData, ArogyaVisit> {
    val rec = ArogyaOfficialForms.visitRecord(b, spec, col, v, today)
    val a0 = ArogyaOfficialForms.applyNoteMedicines(ArogyaOfficialForms.apply(r, b, spec, col, v, v.mapValues { "voice" }, emptySet(), today), b, spec, col, v, today)
    val next = ArogyaOfficialForms.nextDue(spec, b, col, today)?.toString().orEmpty()
    val summary = ArogyaChangeSummary.diff(r, a0, b.id, false, next)
    return ArogyaChangeSummary.attachDiary(a0, b.id, today.toString(), summary) to rec
}

/** Nothing points at a person who does not exist; cards sit only on people of the right kind. */
private fun integrity(tag: String, r: RegistryData) {
    val ids = r.beneficiaries.map { it.id }.toSet()
    check("$tag: every form entry belongs to a registered person", r.forms.all { it.beneficiaryId in ids }, r.forms.filter { it.beneficiaryId !in ids }.map { it.formId })
    check("$tag: every diary line belongs to a registered person", r.diary.all { it.beneficiaryId.isBlank() || it.beneficiaryId in ids })
    check("$tag: every medicine given belongs to a registered person", r.stock.filter { it.qty < 0 && it.beneficiaryId.isNotBlank() }.all { it.beneficiaryId in ids })
    val kind = r.beneficiaries.associate { it.id to it }
    val wrong = r.forms.filter { f -> val b = kind[f.beneficiaryId] ?: return@filter false
        when (f.formId) {
            "mcp_baby", "mcp_imm", "mcp_hbyc", "mcp_ifa", "hbyc", "sick" -> b.category != BenCategory.CHILD
            "mcp_pnc" -> b.category == BenCategory.CHILD || (b.category != BenCategory.MOTHER && b.deliveryDate.isBlank())
            "mcp_anc" -> b.category == BenCategory.CHILD
            else -> false } }
    check("$tag: each card is on the right kind of person (no baby card on a mother, no PNC on a child)", wrong.isEmpty(), wrong.map { "${it.formId}→${kind[it.beneficiaryId]?.name}" })
    val dup = r.forms.groupBy { Triple(it.beneficiaryId, it.formId, it.column) }.filter { it.value.size > 1 }
    check("$tag: one entry per card column (no duplicates)", dup.isEmpty(), dup.keys)
}

/** Everything of people other than [allowed] is exactly as before. */
private fun untouched(tag: String, before: RegistryData, after: RegistryData, allowed: Set<String>) {
    fun of(r: RegistryData, id: String) = Triple(r.beneficiaries.firstOrNull { it.id == id }?.copy(updatedAt = 0),
        r.forms.filter { it.beneficiaryId == id }.map { Triple(it.formId, it.column, it.values) }.toSet(), r.diary.filter { it.beneficiaryId == id }.map { it.note }.toSet())
    val changed = before.beneficiaries.map { it.id }.filter { it !in allowed && of(before, it) != of(after, it) }
    check("$tag: nobody else's card, form or diary changed", changed.isEmpty(), changed.map { id -> before.beneficiaries.first { it.id == id }.name })
}

fun main() {
    val today = LocalDate.now()
    val F = ArogyaOfficialForms
    var r = ArogyaSampleVillage.build(today).registry
    val visits = ArrayList<ArogyaVisit>()
    fun names() = r.beneficiaries.associate { it.id to it.name }
    fun card(id: String, pages: Set<String>? = null) = ArogyaDocRender.mcpDoc(r.beneficiaries.first { it.id == id }, r.beneficiaries, today, H, today.toString(),
        File(DIR, "mcp.html").readText(), File(DIR, "doc.css").readText(), forms = r.forms, pages = pages).html
    integrity("start", r)

    // ══════════ W2 · Baby of Neha, day 7 (the flow the owner asked about first) ══════════
    val baby = r.beneficiaries.first { it.name == "Baby of Neha" }
    val mum = r.beneficiaries.first { it.name == "Neha (mother)" }
    val dob = LocalDate.parse(baby.dob)
    // 1. Card photo → Apply (birth doses written by the ANM, the date of birth).
    val dose = dob.plusDays(1).toString()
    val fields = listOf(ArogyaCardField("vaccine", "Vaccine", "OPV-0 — $dose", "OPV-0 $dose"), ArogyaCardField("vaccine", "Vaccine", "Hep B — $dose", "Hep B $dose"),
        ArogyaCardField("vaccine", "Vaccine", "BCG — $dose", "BCG $dose"))
    val r0 = r
    r = ArogyaCardApply.record(r, baby.id, fields, today)
    val b1 = r.beneficiaries.first { it.id == baby.id }
    check("W2 photo: the three birth doses are on the baby's card", listOf("OPV0", "HEPB0", "BCG").all { b1.mcp.vaccines[it] == dose }, b1.mcp.vaccines)
    check("W2 photo: one diary line for the baby naming them", r.diary.count { it.beneficiaryId == baby.id && it.note.startsWith("MCP card updated from the card photo") && it.note.contains("BCG") } == 1)
    check("W2 photo: due list no longer asks for birth doses", ArogyaSchedule.forBeneficiary(b1, emptyList(), today).none { !it.done && it.label.contains("BCG") })
    val immT = F.table(F.MCP_IMM, b1, r.forms)
    check("W2 photo: consolidated immunization form shows them", immT.rows.take(3).all { it[1] == "%02d/%02d/%d".format(LocalDate.parse(dose).dayOfMonth, LocalDate.parse(dose).monthValue, LocalDate.parse(dose).year) }, immT.rows.take(3))
    val mdy = ArogyaMcpImmPage.mdy(dose)
    check("W2 photo: official immunization page shows them (mm/dd/yyyy)", card(baby.id, setOf("imm")).split(mdy).size - 1 >= 3)
    untouched("W2 photo", r0, r, setOf(baby.id))
    // 2. HBNC day-7 visit from the voice note (rules only, the phone's worst case).
    val (spec, col) = F.formFor(b1, r.forms, today)
    check("W2 visit: the right form and column (HBNC, Day 7)", spec.id == "annex9" && col == 2, "${spec.id}#$col")
    val v = F.parse("", F.ANNEX9, col, ArogyaDemoScript.NOTE_EN).mapValues { it.value.value } + (F.NOTE_KEY to ArogyaDemoScript.NOTE_EN)
    val r1 = r
    val (r2, rec) = save(r, b1, F.ANNEX9, col, v, today); r = r2; visits += rec
    val baby2 = r.beneficiaries.first { it.id == baby.id }
    // Cards
    check("W2 visit: HBNC form Day 7 has the note's values", r.forms.single { it.beneficiaryId == baby.id && it.formId == "annex9" && it.column == 2 }.values.let { it["weight"] == "2.65" && it["temp"] == "38.4" })
    val mb = r.forms.single { it.beneficiaryId == baby.id && it.formId == "mcp_baby" && it.column == 2 }.values
    check("W2 visit: baby's MCP card p.7 '7th Day' column", mb["weight"] == "2.65" && mb["temp"] == "38.4" && mb["sucking"] == "Poor" && mb["cord"] == "Clean, no pus", mb)
    val mp = r.forms.single { it.beneficiaryId == mum.id && it.formId == "mcp_pnc" && it.column == 2 }.values
    check("W2 visit: mother's MCP card p.7 '7th Day' column", mp["temp"] == "37" && mp["bleeding"] == "Normal", mp)
    check("W2 visit: growth chart weight", baby2.mcp.weights.any { it.date == today.toString() && it.kg == 2.65 })
    check("W2 visit: consolidated 'Care of baby' shows the 7th-day values", F.table(F.MCP_BABY, baby2, r.forms).rows.any { it[0] == "Weight (kg)" && it[3] == "2.65" })
    val p7 = card(baby.id, setOf("p7"))
    check("W2 visit: official p.7 shows baby and mother values, labelled as the ASHA's HBNC visit", p7.contains(">2.65<") && p7.contains(">38.4<") && p7.contains(">37<") && p7.contains("recorded at the ASHA's HBNC home visit"))
    check("W2 visit: birth doses still on the card after the visit", listOf("OPV0", "HEPB0", "BCG").all { baby2.mcp.vaccines[it] == dose })
    // Registers and the ASHA diary
    val dBaby = r.diary.filter { it.beneficiaryId == baby.id && it.date == today.toString() && it.kind == DiaryKind.HOME_VISIT }
    check("W2 diary: one home-visit line for the baby, naming the form, the mother's linked card and the stock used",
        dBaby.size == 1 && dBaby[0].note.contains("Home Visit Form") && dBaby[0].note.contains("Day 7") && dBaby[0].note.contains("Linked: Neha (mother)") && dBaby[0].note.contains("IFA"), dBaby.map { it.note })
    check("W2 diary: the mother's medicines are on her name", r.diary.any { it.beneficiaryId == mum.id && it.kind == DiaryKind.MEDICINE && it.note.contains("IFA") })
    check("W2 stock: the mother's IFA and calcium leave the kit on her name", r.stock.any { it.beneficiaryId == mum.id && it.qty == -30 } && r.stock.any { it.beneficiaryId == mum.id && it.qty == -60 })
    val dt = ArogyaRegisterTables.diaryTable(visits, r.diary, names(), false)
    check("W2 diary register: the visit appears once for the baby today (not twice)", dt.rows.count { it.beneficiaryId == baby.id && it.cells[0] == today.toString() && it.cells[1].startsWith("Home visit") } == 1,
        dt.rows.filter { it.beneficiaryId == baby.id }.map { it.cells })
    check("W2 diary register: every row names a real person of that row", dt.rows.all { it.beneficiaryId.isBlank() || names()[it.beneficiaryId] == it.cells[2] })
    check("W2 visit record: referral NEEDED, next = Day 14", rec.referral == ArogyaReferral.NEEDED && rec.nextReason.contains("14"), "${rec.referral} ${rec.nextReason}")
    check("W2 patient screen lists the baby's cards", F.cardsFor(baby2, r.forms, today).map { it.id } == listOf("annex9", "mcp_baby", "mcp_imm"), F.cardsFor(baby2, r.forms, today).map { it.id })
    check("W2 patient screen lists the mother's cards", F.cardsFor(r.beneficiaries.first { it.id == mum.id }, r.forms, today).any { it.id == "mcp_pnc" })
    untouched("W2 visit", r1, r, setOf(baby.id, mum.id))
    // Re-saving the same visit changes nothing twice.
    val (r3, _) = save(r, baby2, F.ANNEX9, col, v, today)
    check("W2 re-save: no second diary line, no second stock line, no second card entry",
        r3.diary.count { it.beneficiaryId == baby.id && it.kind == DiaryKind.HOME_VISIT && it.date == today.toString() } == 1 &&
        r3.stock.count { it.beneficiaryId == mum.id && it.qty < 0 } == r.stock.count { it.beneficiaryId == mum.id && it.qty < 0 } &&
        r3.forms.count { it.beneficiaryId == mum.id && it.formId == "mcp_pnc" } == r.forms.count { it.beneficiaryId == mum.id && it.formId == "mcp_pnc" })
    r = r3
    integrity("after W2", r)

    // ══════════ W1 · Sarita, new pregnancy, ANC 1 ══════════
    val lmp = today.minusWeeks(10)
    val sarita = Beneficiary(id = "demo-person-w1", name = ArogyaDemoScript.W1_NAME, relativeName = ArogyaDemoScript.W1_RELATIVE, age = "23", phone = "9000000301",
        household = "H-051", village = "Rampur", category = BenCategory.PREGNANT, sex = "F", lmp = lmp.toString(), demo = true)
    val rA = r
    r = r.copy(beneficiaries = r.beneficiaries + sarita)
    val v1 = F.parse("", F.MCP_ANC, 0, ArogyaDemoScript.NOTE_W1_EN).mapValues { it.value.value } + (F.NOTE_KEY to ArogyaDemoScript.NOTE_W1_EN)
    val (rW1, rec1) = save(r, sarita, F.MCP_ANC, 0, v1, today); r = rW1; visits += rec1
    val s1 = r.beneficiaries.first { it.id == sarita.id }
    check("W1: ANC 1 on her card with weight, BP, Hb", s1.mcp.anc[1] == today.toString() && s1.mcp.ancDetails[1]?.bp == "110/70" && s1.mcp.ancDetails[1]?.weightKg == "49")
    check("W1: ANC register lists her with her EDD and the next ANC", ArogyaRegisterTables.ancTable(r.beneficiaries, today, false).rows.any { it.beneficiaryId == sarita.id && it.cells[3].contains("ANC") })
    check("W1: village register counts her in household H-051", ArogyaRegisterTables.villageTable(r.beneficiaries, today, false).rows.any { it.cells[0].contains("H-051") && it.cells[3] == "1" })
    val ancT = F.table(F.MCP_ANC, s1, r.forms)
    check("W1: consolidated antenatal form ANC 1", ancT.rows.any { it[0] == "Weight (kg)" && it[1] == "49" } && ancT.rows.any { it[0] == "Blood Pressure" && it[1] == "110/70" })
    val p45 = card(sarita.id, setOf("p3", "p4", "p5"))
    check("W1: official p.3/p.4/p.5 show her name, Td-1 in the month grid and ANC 1 values", p45.contains("Sarita Yadav") && p45.contains("Td-1") && p45.contains(">110/70<") && p45.contains(">49<"))
    check("W1: diary line on her name with the form and the test kit", r.diary.any { it.beneficiaryId == sarita.id && it.kind == DiaryKind.HOME_VISIT && it.note.contains("MCP card") && it.note.contains("Pregnancy test kit") }, r.diary.filter { it.beneficiaryId == sarita.id }.map { it.note })
    check("W1: test kit leaves the stock on her name", r.stock.any { it.beneficiaryId == sarita.id && it.item == "Pregnancy test kit" && it.qty == -1 })
    untouched("W1", rA, r, setOf(sarita.id))
    integrity("after W1", r)

    // ══════════ W3 · Child Rohan, diarrhoea, sick-child form ══════════
    val rohan = r.beneficiaries.first { it.name == "Child Rohan" }
    val c3 = F.columnFor(rohan, "sick", r.forms, today)
    val v3 = F.parse("", F.SICK, c3, ArogyaDemoScript.NOTE_W3_EN).mapValues { it.value.value } + (F.NOTE_KEY to ArogyaDemoScript.NOTE_W3_EN)
    val rB = r
    val zinc0 = r.stock.filter { it.item == "Zinc tablets" }.sumOf { it.qty }
    val (rW3, rec3) = save(r, rohan, F.SICK, c3, v3, today); r = rW3; visits += rec3
    check("W3: sick-child form has ORS 4, zinc 14, temperature 37.2", r.forms.single { it.beneficiaryId == rohan.id && it.formId == "sick" && it.column == c3 }.values.let { it["ors"] == "4" && it["zinc"] == "14" && it["temp"] == "37.2" })
    check("W3: ORS and zinc leave the kit on Rohan's name", r.stock.any { it.beneficiaryId == rohan.id && it.item == "ORS" && it.qty == -4 } && r.stock.any { it.beneficiaryId == rohan.id && it.item == "Zinc tablets" && it.qty == -14 })
    check("W3: stock register and refill see zinc run out", r.stock.filter { it.item == "Zinc tablets" }.sumOf { it.qty } == zinc0 - 14 &&
        ArogyaRegistryLogic.lowItems(r.stock, r.stockItems, today).any { it.name == "Zinc tablets" && it.status == "OUT" })
    check("W3: diary line on Rohan's name with the form and the stock", r.diary.any { it.beneficiaryId == rohan.id && it.kind == DiaryKind.HOME_VISIT && it.note.contains("Sick child") && it.note.contains("Zinc") }, r.diary.filter { it.beneficiaryId == rohan.id }.map { it.note })
    check("W3: follow-up in 2 days, no referral", rec3.nextDate == today.plusDays(2).toString() && rec3.referral == ArogyaReferral.NONE)
    check("W3: the sick-child form is listed on Rohan's cards", F.cardsFor(r.beneficiaries.first { it.id == rohan.id }, r.forms, today).any { it.id == "sick" })
    untouched("W3", rB, r, setOf(rohan.id))
    integrity("after W3", r)

    // The diary register over the whole day: each row's person and note belong together.
    val dtAll = ArogyaRegisterTables.diaryTable(visits, r.diary, names(), false)
    val todayRows = dtAll.rows.filter { it.cells[0] == today.toString() }
    check("Day: diary register rows today are only for Sarita, Baby of Neha, Neha (mother) and Rohan",
        todayRows.map { it.cells[2] }.toSet() == setOf("Sarita Yadav", "Baby of Neha", "Neha (mother)", "Child Rohan"), todayRows.map { it.cells[2] }.toSet())
    check("Day: one home-visit row per person visited", listOf(sarita.id, baby.id, rohan.id).all { id -> todayRows.count { it.beneficiaryId == id && it.cells[1].startsWith("Home visit") } == 1 })
    // A vaccine recorded on the immunization form, then unticked by hand: gone from the card, the form and the register.
    val inf = r.beneficiaries.first { it.category == BenCategory.CHILD && it.name.startsWith("Infant") && it.mcp.vaccines.containsKey("OPV1") }
    val rI = ArogyaOfficialForms.apply(r, inf, F.MCP_IMM, 1, mapOf("opv1" to today.toString()), emptyMap(), emptySet(), today)
    val rU = ArogyaCardApply.untick(rI, inf.id, "OPV1", today)
    val infU = rU.beneficiaries.first { it.id == inf.id }
    check("Untick: off the card, off the immunization form, one diary line", "OPV1" !in infU.mcp.vaccines &&
        F.table(F.MCP_IMM, infU, rU.forms).rows.first { it[0] == "OPV-1" }[2].isBlank() && rU.diary.count { it.beneficiaryId == inf.id && it.note.contains("OPV-1 unticked") } == 1)
    check("Untick: the immunization register asks for OPV-1 again", ArogyaSchedule.forBeneficiary(infU, emptyList(), today).any { !it.done && it.label.contains("OPV-1") })
    println("CorrelationTest: $n passed, $fails failed")
    if (fails > 0) kotlin.system.exitProcess(1)
}
