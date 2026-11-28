import com.example.arfas.*
import java.time.LocalDate

// 24 Nov 2026: official MCP card audit — HBYC visit → card p.8, card date order, JE, p.4 grid.
var mf2 = 0; var mp2 = 0
fun q(c: Boolean, m: String) { if (c) { mp2++; println("PASS $m") } else { mf2++; println("FAIL $m") } }

fun main() {
    val today = LocalDate.parse("2026-11-24")
    val child = Beneficiary(id = "c1", name = "Infant A", category = BenCategory.CHILD, dob = "2026-05-20", household = "H1")
    val r0 = RegistryData(beneficiaries = listOf(child))
    // 6-month HBYC visit (column 1): same rows go to MCP p.8; the HBYC card's complementary-food row → card's 6-month row.
    val r = ArogyaOfficialForms.apply(r0, child, ArogyaOfficialForms.HBYC, 1, mapOf("sick" to "No", "bf" to "Yes", "cf" to "Yes", "measles" to "No", "vita" to "Yes", "ors" to "2"), emptyMap(), emptySet(), today)
    val e = r.forms.firstOrNull { it.formId == "mcp_hbyc" && it.column == 1 }
    q(e != null && e.values["sick"] == "No" && e.values["bf"] == "Yes" && e.values["cf1"] == "Yes" && e.values["ors"] == "2", "HBYC visit written on MCP p.8, 6-month column: ${e?.values}")
    q(e != null && "measles" !in e.values && "vita" !in e.values, "× cells stay empty (measles and Vitamin A not printed at 6 months)")
    // An ANM entry already in that column is kept.
    val anm = FormEntry(beneficiaryId = "c1", formId = "mcp_hbyc", column = 2, values = mapOf("bf" to "No"))
    val r2 = ArogyaOfficialForms.apply(r0.copy(forms = listOf(anm)), child, ArogyaOfficialForms.HBYC, 2, mapOf("bf" to "Yes"), emptyMap(), emptySet(), today)
    q(r2.forms.single { it.formId == "mcp_hbyc" && it.column == 2 }.values["bf"] == "No", "ANM's own p.8 entry is not overwritten")
    // Card date order (printed mm/dd/yyyy): 05/11/2026 read day-first = 5 Nov is in the future for this check → 11 May? both fit after 2026-05-01 birth.
    q(ArogyaCardApply.fitLife("2026-11-25", "2026-05-01", today) == "2026-11-25", "day > today and day-of-month > 12 kept as read")
    q(ArogyaCardApply.fitLife("2026-12-05", "2026-04-01", today) == "2026-05-12", "future day-first date → month-first reading that fits the child's life")
    q(ArogyaCardApply.fitLife("2026-03-05", "2026-04-01", today) == "2026-05-03", "before-birth day-first date → month-first reading")
    q(ArogyaCardApply.fitLife("2026-06-05", "2026-04-01", today) == "2026-06-05", "a date that fits is kept")
    q(ArogyaCardApply.vaccineCode("JE-1") == "JE1" && ArogyaCardApply.vaccineCode("JE 2") == "JE2", "JE read from the card")
    // MCP doc: p.4 month grid + p.5 sections + p.3 labels.
    val dir = java.io.File("../../app/src/main/assets/doc_templates")
    val pw = Beneficiary(id = "p1", name = "Sarita", category = BenCategory.PREGNANT, lmp = "2026-09-15", village = "Rampur")
    val fe = FormEntry(beneficiaryId = "p1", formId = "mcp_anc", column = 0, date = "2026-11-24",
        values = mapOf("weight" to "49", "bp" to "110/70", "td" to "Td-1", "fundal_height" to "12", "urine_albumin" to "Nil", "upt" to "Yes"))
    val html = ArogyaDocRender.mcpDoc(pw, listOf(pw), today, ArogyaDocRender.DocHeader("UP", "Sitapur", "Mishrikh", "Rampur SC", "Sunita"), "24/11/2026",
        java.io.File(dir, "mcp.html").readText(), java.io.File(dir, "doc.css").readText(), forms = listOf(fe)).html
    q("{{" !in html, "no placeholders left")
    q("Regular checkup is essential during pregnancy" in html && ">3rd<" in html && "49 kg" in html && "Td-1" in html, "p.4 month grid filled (3rd month)")
    q("ABDOMINAL EXAMINATION" in html && "ESSENTIAL INVESTIGATIONS" in html && ">12<" in html && ">Nil<" in html, "p.5 sections with per-visit values")
    q("Eligible for PMMVY" in html && "Fixed VHSND day" in html && "Mishrikh" in html, "p.3 shows every printed label")
    q("Urine Pregnancy Test" in html && "Yes · Date" in html, "urine pregnancy test")
    q("Hospital identified, transport arranged" !in html, "no app-made rows on p.6")
    // Real card photo (24 Nov 2026): birth doses written slightly above their printed rows; every other box blank.
    fun L(t: String, x: Int, y: Int, w: Int = 90, h: Int = 22) = ArogyaTableOcr.Line(t, x, y, x + w, y + h)
    val photo = listOf(L("BIRTH", 175, 280), L("1 1/2 MONTHS", 430, 275, 150), L("2 1/2 MONTHS", 725, 280, 150), L("9 MONTHS", 1330, 280),
        L("22/11/2026", 155, 348, 150, 26), L("Next Vaccination Date:", 417, 323, 180),
        L("DATE OF VACCINATION", 460, 427, 175), L("(mm/dd/yyyy):", 460, 447, 120),
        L("22/11/2026", 175, 468, 120), L("OPV-0", 75, 500, 60), L("OPV-1", 370, 500, 60), L("OPV-2", 663, 500, 60), L("OPV-3", 957, 500, 60), L("MR-1", 1253, 497, 50),
        L("22/11/2026", 175, 550, 120), L("Hep B", 75, 557, 55), L("Penta-1", 370, 575, 70), L("Penta-2", 663, 575, 70), L("JE-1", 1253, 575, 45),
        L("give within", 75, 580, 80, 16), L("24h of birth", 75, 598, 80, 16),
        L("22/11/2026", 175, 622, 120), L("BCG", 75, 650, 45), L("Rota-1", 370, 650, 60), L("Rota-2", 663, 650, 60), L("Vitamin", 1253, 640, 60), L("A-1", 1253, 660, 30),
        L("PCV-1", 370, 725, 60), L("PCV-2", 957, 725, 60), L("IPV-1", 370, 802, 55), L("IPV-2", 957, 802, 55))
    val pos = ArogyaAiExtras.cardPositionLines(photo)
    q(pos.sorted() == listOf("BCG  22/11/2026", "Hep B  22/11/2026", "OPV-0  22/11/2026"), "by position: only the three birth doses get a date: $pos")
    val text = (listOf(ArogyaTableOcr.rowText(photo)) + pos).joinToString("\n")
    val modelReply = """{"child_name":"","vaccines":[""" + listOf("OPV-0", "Hep B", "BCG", "Rota-1", "A-1", "PCV-1", "IPV-1", "OPV-1", "Penta-1", "OPV-2", "Penta-2", "OPV-3", "Penta-3", "Rota-2", "IPV-2", "MR-1")
        .joinToString(",") { "{\"name\":\"$it\",\"date\":\"\"}" } + "]}"
    val read = ArogyaAiExtras.parseCard(modelReply, text).filter { it.key == "vaccine" }.map { it.value }.sorted()
    q(read == listOf("BCG — 2026-11-22", "Hep B — 2026-11-22", "OPV-0 — 2026-11-22"), "blank boxes are not listed; birth doses dated: $read")
    q(ArogyaAiExtras.parseCard(modelReply, ArogyaTableOcr.rowText(photo)).none { it.value.contains("not readable") }, "never 'date not readable' for a blank box")
    // Same photo as the phone saw it (24 Nov 2026, 12:04): "OPV-0" read as "OPV-O", BCG (light text on purple) not read,
    // handwriting further from its row. All three birth doses must still be dated; nothing else.
    val photo2 = photo.filter { it.text != "BCG" }.map { if (it.text == "OPV-0") it.copy(text = "OPV-O") else it }
        .map { if (it.text == "22/11/2026" && it.top == 468) it.copy(top = 462, bottom = 484) else it }
    val pos2 = ArogyaAiExtras.cardPositionLines(photo2)
    q(pos2.sorted() == listOf("BCG  22/11/2026", "Hep B  22/11/2026", "OPV-0  22/11/2026"), "OCR slips (OPV-O, unread BCG) still give the three birth doses: $pos2")
    val f2 = ArogyaAiExtras.parseCard(modelReply, (listOf(ArogyaTableOcr.rowText(photo2)) + pos2).joinToString("\n"))
    q(ArogyaAiExtras.sessionGaps(f2).isEmpty(), "no gap reported when all birth doses are read")
    q(ArogyaAiExtras.sessionGaps(f2.filter { !it.value.startsWith("BCG") }) == listOf("BCG"), "a missed birth dose is named for Gemma to re-read")
    // Immunization after a card photo (24 Nov 2026, 12:32): consolidated form shows the dates; the official page is drawn as printed.
    val nb = Beneficiary(id = "b9", name = "Baby of Neha", category = BenCategory.CHILD, sex = "F", dob = "2026-11-22", birthWeightKg = 2.8,
        mcp = McpCard(vaccines = mapOf("BCG" to "2026-11-22", "OPV0" to "2026-11-22", "HEPB0" to "2026-11-22")))
    val ct = ArogyaOfficialForms.table(ArogyaOfficialForms.MCP_IMM, nb, emptyList())
    q(ct.rows.first()[0] == "OPV-0" && ct.rows.first()[1] == "22/11/2026" && ct.rows.none { it[0].startsWith("Date of ASHA") }, "consolidated immunization form shows the card's vaccines: ${ct.rows.first()}")
    val ih = ArogyaDocRender.mcpDoc(nb, listOf(nb), today, ArogyaDocRender.DocHeader("UP", "Sitapur", "Mishrikh", "Rampur SC", "Sunita"), "24/11/2026",
        java.io.File(dir, "mcp.html").readText(), java.io.File(dir, "doc.css").readText(), pages = setOf("imm")).html
    q("Date of Delivery" in ih && "DATE OF VACCINATION" in ih && "11/22/2026" in ih && "1½ MONTHS" in ih && "MISSED DOSE TRACKING" in ih && "Antenatal" !in ih, "official immunization page as printed, only that page")
    // Patient screen lists every card of the person; the immunization form updates the card (due list, register).
    q(ArogyaOfficialForms.cardsFor(pw, listOf(fe), today).map { it.id } == listOf("mcp_anc"), "pregnant woman: her antenatal card")
    val baby7 = Beneficiary(id = "b7", category = BenCategory.CHILD, dob = today.minusDays(6).toString())
    q(ArogyaOfficialForms.cardsFor(baby7, listOf(FormEntry(beneficiaryId = "b7", formId = "annex9")), today).map { it.id } == listOf("annex9", "mcp_baby", "mcp_imm"), "newborn: HBNC form, care of baby, immunization")
    val rImm = ArogyaOfficialForms.apply(RegistryData(beneficiaries = listOf(nb)), nb, ArogyaOfficialForms.MCP_IMM, 1, mapOf("opv1" to "03/01/2027", "penta1" to "Yes"), emptyMap(), emptySet(), LocalDate.parse("2027-01-03"))
    val vac = rImm.beneficiaries.single().mcp.vaccines
    q(vac["OPV1"] == "2027-01-03" && vac["PENTA1"] == "2027-01-03" && vac["BCG"] == "2026-11-22", "immunization form → card vaccines (register and due list): $vac")
    println("McpAuditTest: $mp2 passed, $mf2 failed")
    if (mf2 > 0) kotlin.system.exitProcess(1)
}
