package com.cashflow.core.backup

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Minimal pure-Kotlin Office Open XML (.xlsx) writer.
 *
 * Produces a real ZIP-based workbook with shared strings and worksheet XML —
 * not a CSV renamed to `.xlsx`. Sufficient for Excel / LibreOffice / Sheets import.
 */
object SimpleXlsxWriter {

    data class Sheet(
        val name: String,
        val rows: List<List<String>>,
    )

    fun write(sheets: List<Sheet>): ByteArray {
        require(sheets.isNotEmpty()) { "At least one worksheet is required." }
        val shared = LinkedHashMap<String, Int>()
        fun intern(value: String): Int = shared.getOrPut(value) { shared.size }

        val sheetXml = sheets.map { sheet ->
            buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
                append("<sheetData>")
                sheet.rows.forEachIndexed { rowIdx, row ->
                    val r = rowIdx + 1
                    append("""<row r="$r">""")
                    row.forEachIndexed { colIdx, raw ->
                        val ref = cellRef(colIdx, r)
                        val idx = intern(raw)
                        append("""<c r="$ref" t="s"><v>$idx</v></c>""")
                    }
                    append("</row>")
                }
                append("</sheetData></worksheet>")
            }
        }

        val sharedStringsXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append(
                """<sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """ +
                    """count="${shared.size}" uniqueCount="${shared.size}">""",
            )
            shared.keys.forEach { value ->
                append("<si><t>")
                append(xmlEscape(value))
                append("</t></si>")
            }
            append("</sst>")
        }

        val workbookXml = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" """)
            append("""xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
            append("<sheets>")
            sheets.forEachIndexed { idx, sheet ->
                val safeName = sanitizeSheetName(sheet.name)
                append("""<sheet name="$safeName" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>""")
            }
            append("</sheets></workbook>")
        }

        val workbookRels = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            sheets.indices.forEach { idx ->
                append(
                    """<Relationship Id="rId${idx + 1}" """ +
                        """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" """ +
                        """Target="worksheets/sheet${idx + 1}.xml"/>""",
                )
            }
            append(
                """<Relationship Id="rId${sheets.size + 1}" """ +
                    """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" """ +
                    """Target="sharedStrings.xml"/>""",
            )
            append(
                """<Relationship Id="rId${sheets.size + 2}" """ +
                    """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" """ +
                    """Target="styles.xml"/>""",
            )
            append("</Relationships>")
        }

        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append(
                """<Override PartName="/xl/workbook.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""",
            )
            sheets.indices.forEach { idx ->
                append(
                    """<Override PartName="/xl/worksheets/sheet${idx + 1}.xml" """ +
                        """ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""",
                )
            }
            append(
                """<Override PartName="/xl/sharedStrings.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/>""",
            )
            append(
                """<Override PartName="/xl/styles.xml" """ +
                    """ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""",
            )
            append("</Types>")
        }

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""" +
            """<Relationship Id="rId1" """ +
            """Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" """ +
            """Target="xl/workbook.xml"/>""" +
            """</Relationships>"""

        val stylesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""" +
            """<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""" +
            """<fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts>""" +
            """<fills count="1"><fill><patternFill patternType="none"/></fill></fills>""" +
            """<borders count="1"><border/></borders>""" +
            """<cellStyleXfs count="1"><xf/></cellStyleXfs>""" +
            """<cellXfs count="1"><xf xfId="0"/></cellXfs>""" +
            """</styleSheet>"""

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            // Store entries uncompressed so Excel is more tolerant of minimal packages
            fun put(path: String, content: String) {
                val bytes = content.toByteArray(Charsets.UTF_8)
                val entry = ZipEntry(path).apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    compressedSize = bytes.size.toLong()
                    crc = CRC32().also { it.update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            put("[Content_Types].xml", contentTypes)
            put("_rels/.rels", rootRels)
            put("xl/workbook.xml", workbookXml)
            put("xl/_rels/workbook.xml.rels", workbookRels)
            put("xl/sharedStrings.xml", sharedStringsXml)
            put("xl/styles.xml", stylesXml)
            sheetXml.forEachIndexed { idx, xml ->
                put("xl/worksheets/sheet${idx + 1}.xml", xml)
            }
        }
        return out.toByteArray()
    }

    private fun cellRef(colIdx: Int, row1Based: Int): String {
        var n = colIdx
        val sb = StringBuilder()
        do {
            sb.insert(0, ('A' + (n % 26)))
            n = n / 26 - 1
        } while (n >= 0)
        return sb.append(row1Based).toString()
    }

    private fun sanitizeSheetName(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/*?\\[\\]]"), " ").trim().ifBlank { "Sheet" }
        return xmlEscape(cleaned.take(31))
    }

    private fun xmlEscape(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
