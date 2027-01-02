package com.kosmos86.urizzworkguide

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import java.util.Locale

object ExcelExporter {

    // ==========================================
    // ЭКСПОРТ EXCEL ПО ЕДИНОМУ РАСЧЁТУ (Settlement)
    // Заработок — начисление (gross), как в бухгалтерии;
    // колонка «На руки» — с вычетом НДФЛ из настроек.
    // ==========================================
    fun export(
        context: Context,
        prefs: SharedPreferences,
        fio: String,
        tabNum: String,
        userId: String,
        settlement: Settlement.Result,
        db: DbHelper
    ): Uri {
        // Числовые ячейки SpreadsheetML обязаны быть с точкой (xsd:decimal)
        val loc = Locale.US
        val ndfl = PreferencesHelper.getNdfl(prefs)

        val xml = StringBuilder()
        xml.append("""<?xml version="1.0"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
 xmlns:o="urn:schemas-microsoft-com:office:office"
 xmlns:x="urn:schemas-microsoft-com:office:excel"
 xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
 <Worksheet ss:Name="Отчет">
  <Table>
   <Row>
    <Cell><Data ss:Type="String">Отчёт URIZZ-WorkGuide</Data></Cell>
   </Row>
   <Row>
    <Cell><Data ss:Type="String">ФИО</Data></Cell>
    <Cell><Data ss:Type="String">$fio</Data></Cell>
    <Cell><Data ss:Type="String">Таб№</Data></Cell>
    <Cell><Data ss:Type="String">$tabNum</Data></Cell>
    <Cell><Data ss:Type="String">ID пользователя</Data></Cell>
    <Cell><Data ss:Type="String">$userId</Data></Cell>
   </Row>
   <Row></Row>
   <Row>
    <Cell><Data ss:Type="String">Дата</Data></Cell>
    <Cell><Data ss:Type="String">Часы</Data></Cell>
    <Cell><Data ss:Type="String">Переработка ч</Data></Cell>
    <Cell><Data ss:Type="String">Зачёт ч</Data></Cell>
    <Cell><Data ss:Type="String">Заработок</Data></Cell>
    <Cell><Data ss:Type="String">На руки</Data></Cell>
    <Cell><Data ss:Type="String">Примечание</Data></Cell>
    <Cell><Data ss:Type="String">Код</Data></Cell>
    <Cell><Data ss:Type="String">Наименование</Data></Cell>
    <Cell><Data ss:Type="String">Коэффициент</Data></Cell>
    <Cell><Data ss:Type="String">Количество</Data></Cell>
    <Cell><Data ss:Type="String">Комментарий</Data></Cell>
   </Row>
""")

        var sumHours = 0.0
        var sumOvertime = 0.0
        var sumSettle = 0.0
        var sumEarnings = 0.0
        var sumNet = 0.0

        for (row in settlement.rows) {
            val d = row.record

            val earn = row.adjustedEarnings ?: (d.earnings + (row.deltaEarnings ?: 0.0))
            val net = Fmt.round2(earn * (1 - ndfl))
            val settleHours = row.coveredHours ?: (row.strippedHours?.let { -it } ?: 0.0)

            var note = d.note
            if (row.uncoveredHours != null) {
                note = (if (note.isBlank()) "" else "$note. ") +
                        "Непокрытый недобор ${String.format(loc, "%.2f", row.uncoveredHours)} ч"
            }

            sumHours += d.totalHours
            sumOvertime += d.overtimeHours
            sumSettle += settleHours
            sumEarnings += earn
            sumNet += net

            xml.append("   <Row>\n")
            xml.append("    <Cell><Data ss:Type=\"String\">${Fmt.dateRu(d.date)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", d.totalHours)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", d.overtimeHours)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", settleHours)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", earn)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", net)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"String\">${escapeXml(note)}</Data></Cell>\n")
            xml.append("   </Row>\n")

            // Выполненные работы: 7 пустых ячеек до колонки «Код»
            db.getDayWorks(d.id).forEach { line ->
                xml.append("   <Row>\n")
                xml.append("    <Cell><Data ss:Type=\"String\">${Fmt.dateRu(d.date)}</Data></Cell>\n")
                for (i in 1..6) xml.append("    <Cell></Cell>\n")
                xml.append("    <Cell><Data ss:Type=\"String\">${escapeXml(line.work.code)}</Data></Cell>\n")
                xml.append("    <Cell><Data ss:Type=\"String\">${escapeXml(line.work.name)}</Data></Cell>\n")
                xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", line.work.hours)}</Data></Cell>\n")
                xml.append("    <Cell><Data ss:Type=\"Number\">${line.qty.toInt()}</Data></Cell>\n")
                xml.append("    <Cell><Data ss:Type=\"String\">${escapeXml(line.comment)}</Data></Cell>\n")
                xml.append("   </Row>\n")
            }
        }

        // ИТОГО
        xml.append("   <Row>\n")
        xml.append("    <Cell><Data ss:Type=\"String\">ИТОГО</Data></Cell>\n")
        xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", sumHours)}</Data></Cell>\n")
        xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", sumOvertime)}</Data></Cell>\n")
        xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", sumSettle)}</Data></Cell>\n")
        xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", sumEarnings)}</Data></Cell>\n")
        xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", sumNet)}</Data></Cell>\n")
        xml.append("   </Row>\n")

        xml.append("""  </Table>
 </Worksheet>
</Workbook>""")

        val fileName = "Отчет_${Fmt.safeForFileName(fio, 40, "Sotrudnik")}_" +
                "${Fmt.safeForFileName(tabNum, 20, "0")}_${Fmt.stamp()}.xls"
        val bytes = xml.toString().toByteArray(Charsets.UTF_8)

        val (uri, _) = FileSaver.saveToDownloads(
            context,
            fileName,
            "application/vnd.ms-excel",
            bytes,
            appDirSub = Environment.DIRECTORY_DOWNLOADS
        )
        return uri
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
