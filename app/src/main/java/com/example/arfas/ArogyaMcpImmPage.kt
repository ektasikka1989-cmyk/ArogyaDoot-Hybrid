package com.example.arfas

import java.time.LocalDate

/**
 * MCP card immunization pages (card p.36–37, Guidebook 2018 p.65–67) drawn as printed: one block per age with its
 * colour band, the "Next Vaccination Date" box (Birth: "Date of Delivery"), "DATE OF VACCINATION (mm/dd/yyyy)" and one
 * coloured antigen box with its date box per row; then 16–24 months … 16 years, SIA / Other, Vitamin A 3–9 and
 * Missed dose tracking. Dates are written mm/dd/yyyy, as the card asks. Only recorded values are written; an
 * empty box stays empty. Next vaccination dates are the UIP due dates from the date of birth (noted under the page).
 */
object ArogyaMcpImmPage {
    /** Card antigen box colours (MCP card p.36–37). */
    private val COLOR = mapOf("OPV" to "#F7D117", "HEPB" to "#9DBE6E", "BCG" to "#6B6FA8", "PENTA" to "#C59FC9", "ROTA" to "#F2B8CF",
        "PCV" to "#F8CFA0", "IPV" to "#5B9BD5", "MR" to "#F7964A", "JE" to "#8ED8F8", "VITA" to "#C9A487", "DPT" to "#6CC59C", "TD" to "#F49B8B")
    private fun color(id: String) = COLOR.entries.firstOrNull { id.uppercase().startsWith(it.key) }?.value ?: "#EEEEEE"

    /** form field id → registry vaccine code (MCP card fields that the schedule also tracks). */
    val CODE = mapOf("bcg" to "BCG", "opv0" to "OPV0", "hepb0" to "HEPB0", "opv1" to "OPV1", "penta1" to "PENTA1", "rota1" to "RVV1", "pcv1" to "PCV1",
        "ipv1" to "FIPV1", "opv2" to "OPV2", "penta2" to "PENTA2", "rota2" to "RVV2", "opv3" to "OPV3", "penta3" to "PENTA3", "rota3" to "RVV3", "pcv2" to "PCV2",
        "ipv2" to "FIPV2", "mr1" to "MR1", "je1" to "JE1", "vita1" to "VITA1", "pcvb" to "PCVB", "mr2" to "MR2", "je2" to "JE2", "dptb1" to "DPTB1", "opvb" to "OPVB", "dptb2" to "DPTB2")

    private data class Block(val head: String, val top: String, val rows: List<Pair<String, String>>, val dueIndex: Int?)
    // Rows exactly as printed (label, field id); "" = an empty printed row.
    private val PAGE36 = listOf(
        Block("BIRTH", "Date of Delivery", listOf("OPV-0" to "opv0", "Hep B (give within 24h of birth)" to "hepb0", "BCG" to "bcg", "" to "", "" to "", "" to ""), null),
        Block("1½ MONTHS", "Next Vaccination Date:", listOf("OPV-1" to "opv1", "Penta-1" to "penta1", "Rota-1" to "rota1", "PCV-1" to "pcv1", "IPV-1" to "ipv1", "" to ""), 1),
        Block("2½ MONTHS", "Next Vaccination Date:", listOf("OPV-2" to "opv2", "Penta-2" to "penta2", "Rota-2" to "rota2", "" to "", "" to "", "" to ""), 2),
        Block("3½ MONTHS", "Next Vaccination Date:", listOf("OPV-3" to "opv3", "Penta-3" to "penta3", "Rota-3" to "rota3", "PCV-2" to "pcv2", "IPV-2" to "ipv2", "" to ""), 3),
        Block("9 MONTHS", "Next Vaccination Date:", listOf("MR-1" to "mr1", "JE-1" to "je1", "Vitamin A-1" to "vita1", "PCV booster" to "pcvb", "" to "", "" to ""), 4))
    private val PAGE37 = listOf(
        Block("16–24 MONTHS", "Next Vaccination Date:", listOf("DPT Booster-1" to "dptb1", "Vitamin A-2" to "vita2", "MR-2" to "mr2", "JE-2" to "je2", "OPV Booster" to "opvb"), 5),
        Block("5–6 YEARS", "Next Vaccination Date:", listOf("DPT Booster-2" to "dptb2", "" to "", "" to "", "" to "", "" to ""), 6),
        Block("10 YEARS", "Next Vaccination Date:", listOf("Td" to "td10", "" to "", "" to "", "" to "", "" to ""), null),
        Block("16 YEARS", "", listOf("Td" to "td16", "" to "", "" to "", "" to "", "" to ""), null))

    private fun esc(t: String) = ArogyaDocRender.esc(t)
    /** mm/dd/yyyy, as printed on the card. */
    fun mdy(iso: String): String = runCatching { LocalDate.parse(iso).let { "%02d/%02d/%04d".format(it.monthValue, it.dayOfMonth, it.year) } }.getOrDefault(iso)

    fun html(child: Beneficiary?, mother: Beneficiary?, entries: List<FormEntry>): String {
        val mine = if (child == null) emptyList() else entries.filter { it.beneficiaryId == child.id && it.formId == "mcp_imm" }.sortedBy { it.date }
        fun recorded(id: String): String {
            val v = mine.lastOrNull { !it.values[id].isNullOrBlank() }?.values?.get(id).orEmpty()
                .ifBlank { CODE[id]?.let { child?.mcp?.vaccines?.get(it) }.orEmpty() }
            return if (v.isBlank()) "" else mdy(v)
        }
        val dob = runCatching { LocalDate.parse(child?.dob.orEmpty()) }.getOrNull()
        fun due(i: Int?): String = if (i == null || dob == null) "" else ArogyaSchedule.VACCINE_CONTACTS.getOrNull(i)?.due?.invoke(dob)?.toString()?.let(::mdy).orEmpty()
        fun block(b: Block): String = buildString {
            val band = color(b.rows.first().second)
            append("<div style=\"border:2px solid #7B2382;width:150px;background:#fff;break-inside:avoid\">")
            append("<div style=\"background:#7B2382;color:#fff;font-weight:bold;text-align:center;font-size:10px;padding:3px\">${esc(b.head)}</div>")
            if (b.top.isNotBlank()) {
                val v = if (b.dueIndex == null && b.head == "BIRTH") child?.dob?.takeIf { it.isNotBlank() }?.let(::mdy).orEmpty() else due(b.dueIndex)
                append("<div style=\"border:2px solid #7B2382;margin:3px;min-height:30px;font-size:8px;text-align:center\">${esc(b.top)}<br><span class=\"hand\" style=\"font-size:11px\">${esc(v)}</span></div>")
            } else append("<div style=\"min-height:36px\"></div>")
            append("<div style=\"background:$band;font-size:7px;font-weight:bold;text-align:right;padding:2px\">DATE OF VACCINATION<br><i>(mm/dd/yyyy):</i></div>")
            b.rows.forEach { (label, id) ->
                val bg = if (label.isBlank()) "#F2F2F2" else color(id)
                append("<div style=\"display:flex;border-top:2px solid #fff;min-height:22px\"><div style=\"background:$bg;width:62px;font-size:8px;font-weight:bold;padding:2px\">${esc(label)}</div>")
                append("<div class=\"hand\" style=\"flex:1;background:#fff;border:1px solid #ccc;font-size:10px;padding:2px\">${esc(if (id.isBlank()) "" else recorded(id))}</div></div>")
            }
            append("</div>")
        }
        fun flex(blocks: List<Block>) = "<div style=\"display:flex;flex-wrap:wrap;gap:6px\">" + blocks.joinToString("") { block(it) } + "</div>"
        val latest = mine.lastOrNull()?.values.orEmpty()
        fun table(head: List<String>, rows: List<List<String>>, color: String, printedCols: Int = 0) = buildString {
            append("<table class=\"grid\" style=\"margin-top:6px\"><thead><tr>"); head.forEach { append("<th style=\"background:$color\">${esc(it)}</th>") }
            // Printed labels (first columns of the Vitamin A table) are plain; only written values look handwritten.
            append("</tr></thead><tbody>"); rows.forEach { r -> append("<tr>"); r.forEachIndexed { i, c -> append(if (i < printedCols) "<td>${esc(c)}</td>" else "<td class=\"hand\">${esc(c)}</td>") }; append("</tr>") }; append("</tbody></table>")
        }
        val who = buildString {
            append("<div class=\"kv\">Child: <span class=\"hand\">${esc(child?.name.orEmpty())}</span> &nbsp; Mother: <span class=\"hand\">${esc((mother?.name ?: child?.relativeName).orEmpty())}</span>")
            append(" &nbsp; Sex: <span class=\"hand\">${esc(when (child?.sex) { "F" -> "Female"; "M" -> "Male"; else -> "" })}</span>")
            append(" &nbsp; Date of birth: <span class=\"hand\">${esc(child?.dob?.takeIf { it.isNotBlank() }?.let(::mdy).orEmpty())}</span>")
            append(" &nbsp; Birth weight: <span class=\"hand\">${esc(child?.birthWeightKg?.let { "$it kg" }.orEmpty())}</span></div>")
        }
        return who +
            "<div class=\"doctitle\" style=\"font-size:11px\">Page 36</div>" + flex(PAGE36) +
            "<div class=\"note\">Four key messages: what vaccine was given and what disease it prevents · when and where to come for the next visit · what minor adverse events could occur and how to deal with them · keep the card safe and bring it along for the next visit.</div>" +
            "<div class=\"doctitle\" style=\"font-size:11px\">Page 37</div>" + flex(PAGE37) +
            table(listOf("SIA / OTHER — Vaccine name", "Date of vaccination (mm/dd/yyyy)"),
                listOf(listOf(latest["sia_vaccine"].orEmpty(), latest["sia_date"]?.let(::mdy).orEmpty()), listOf("", ""), listOf("", "")), "#7B2382; color:#fff") +
            table(listOf("VITAMIN A", "Child age", "Date of administration (mm/dd/yyyy)"),
                listOf("vita3" to "2 years", "vita4" to "2.5 years", "vita5" to "3 years", "vita6" to "3.5 years", "vita7" to "4 years", "vita8" to "4.5 years", "vita9" to "5 years")
                    .map { (id, age) -> listOf("Vit-A-${id.last()}", age, latest[id]?.let(::mdy).orEmpty()) }, "#C9A487", printedCols = 2) +
            table(listOf("MISSED DOSE TRACKING — Name & dose of missed vaccine", "Date of vaccine dose missed", "Reason why vaccine dose missed", "Next session date for missed dose", "Sign of ANM"),
                listOf(listOf(latest["miss_name"].orEmpty(), latest["miss_date"]?.let(::mdy).orEmpty(), latest["miss_reason"].orEmpty(), latest["miss_next"]?.let(::mdy).orEmpty(), latest["miss_anm"].orEmpty()), listOf("", "", "", "", "")), "#29ABE2; color:#fff") +
            (if (dob != null) "<div class=\"kv\"><small>Next vaccination dates: due dates from the date of birth (UIP schedule). Dates written mm/dd/yyyy, as printed on the card.</small></div>" else "")
    }
}
