package com.chanuka.tally.data.export

import com.chanuka.tally.domain.Purchase
import com.chanuka.tally.domain.monthlyTotals
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A small Excel (.xlsx) writer: plain sheets of text and numbers, enough for an export. */
object XlsxWriter {
    sealed interface Cell
    data class Txt(val v: String) : Cell
    data class Num(val v: Double) : Cell

    data class Sheet(val name: String, val rows: List<List<Cell>>)

    fun write(sheets: List<Sheet>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(path: String, body: String) { z.putNextEntry(ZipEntry(path)); z.write(body.toByteArray(Charsets.UTF_8)); z.closeEntry() }
            put("[Content_Types].xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
                append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/>""")
                append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
                sheets.indices.forEach { append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""") }
                append("</Types>")
            })
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                sheets.forEachIndexed { i, s -> append("""<sheet name="${esc(s.name.take(31))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
                append("</sheets></workbook>")
            })
            put("xl/_rels/workbook.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                sheets.indices.forEach { append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""") }
                append("</Relationships>")
            })
            sheets.forEachIndexed { i, s ->
                put("xl/worksheets/sheet${i + 1}.xml", buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                    s.rows.forEachIndexed { r, row ->
                        append("""<row r="${r + 1}">""")
                        row.forEachIndexed { c, cell ->
                            val ref = col(c) + (r + 1)
                            when (cell) {
                                is Num -> append("""<c r="$ref"><v>${cell.v}</v></c>""")
                                is Txt -> append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${esc(cell.v)}</t></is></c>""")
                            }
                        }
                        append("</row>")
                    }
                    append("</sheetData></worksheet>")
                })
            }
        }
        return out.toByteArray()
    }

    fun col(i: Int): String { var n = i + 1; val sb = StringBuilder(); while (n > 0) { val m = (n - 1) % 26; sb.insert(0, ('A' + m)); n = (n - 1) / 26 }; return sb.toString() }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
        .filter { it == '\t' || it == '\n' || it >= ' ' }

    /** Purchases, plus a sheet of monthly totals for each year. */
    fun tallyExport(purchases: List<Purchase>): ByteArray {
        val head = listOf("Date", "Time", "Shop", "Category", "Amount (QAR)", "Charged", "Currency", "Found in", "Card", "Note").map { Txt(it) }
        val rows = purchases.sortedBy { it.date }.map { p ->
            listOf(
                Txt(p.date.toString()), Txt(p.time.toString()), Txt(p.merchant),
                Txt(if (p.isWithdrawal) "Cash withdrawal" else p.category.label), Num(Math.round(p.amount * 100) / 100.0),
                Num(p.originalAmount), Txt(p.currency), Txt(p.sources.joinToString(" + ") { it.label }),
                Txt(p.cardLast4?.let { "•••• $it" } ?: ""), Txt(p.note ?: ""),
            )
        }
        val years = purchases.map { it.date.year }.distinct().sorted()
        val months = listOf(Txt("Year")) + listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec", "Total").map { Txt(it) }
        val totals = years.map { y ->
            val m = monthlyTotals(purchases, y)
            listOf(Txt(y.toString())) + m.map { Num(Math.round(it * 100) / 100.0) } + Num(Math.round(m.sum() * 100) / 100.0)
        }
        return write(listOf(Sheet("Purchases", listOf(head) + rows), Sheet("Monthly totals", listOf(months) + totals)))
    }
}
