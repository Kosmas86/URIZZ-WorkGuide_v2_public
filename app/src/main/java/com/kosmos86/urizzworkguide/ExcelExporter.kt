package com.kosmos86.urizzworkguide

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

object ExcelExporter {

    // ==========================================
    // ЭКСПОРТ EXCEL: ПОЛНЫЕ ДАННЫЕ БЕЗ ОТПРАВКИ
    // Файл формируется и сохраняется в «Загрузки» локально,
    // шторка «Поделиться» не открывается
    // ==========================================
    fun export(
        context: Context,
        fio: String,
        tabNum: String,
        userId: String,
        days: List<DayRecord>,
        db: DbHelper
    ): Uri {
        // Числовые ячейки SpreadsheetML обязаны быть с точкой (xsd:decimal).
        // С русской локалью форматирование даёт "1234,56" — часть версий Excel
        // читает такие ячейки как текст, и ИТОГО перестаёт считаться.
        val loc = Locale.US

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
    <Cell><Data ss:Type="String">Заработок</Data></Cell>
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
        var sumEarnings = 0.0

        for (day in days) {
            // Итоги дня
            sumHours += day.totalHours
            sumOvertime += day.overtimeHours
            sumEarnings += day.earnings

            xml.append("   <Row>\n")
            xml.append("    <Cell><Data ss:Type=\"String\">${Fmt.dateRu(day.date)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", day.totalHours)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", day.overtimeHours)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", day.earnings)}</Data></Cell>\n")
            xml.append("    <Cell><Data ss:Type=\"String\">${escapeXml(day.note)}</Data></Cell>\n")
            xml.append("   </Row>\n")

            // Выполненные работы
            db.getDayWorks(day.id).forEach { line ->
                xml.append("   <Row>\n")
                xml.append("    <Cell><Data ss:Type=\"String\">${Fmt.dateRu(day.date)}</Data></Cell>\n")
                xml.append("    <Cell></Cell>\n")
                xml.append("    <Cell></Cell>\n")
                xml.append("    <Cell></Cell>\n")
                xml.append("    <Cell></Cell>\n")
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
        xml.append("    <Cell><Data ss:Type=\"Number\">${String.format(loc, "%.2f", sumEarnings)}</Data></Cell>\n")
        xml.append("   </Row>\n")

        xml.append("""  </Table>
 </Worksheet>
</Workbook>""")

        val fileName = "Отчет_${safeFioForFile(fio)}_${sanitizeTab(tabNum)}_${Fmt.stamp()}.xls"
        val bytes = xml.toString().toByteArray(Charsets.UTF_8)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.ms-excel")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл")
            context.contentResolver.openOutputStream(uri)!!.use { out -> out.write(bytes) }
            uri
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }

    // ==========================================
    // СЛУЖЕБНЫЕ ФУНКЦИИ
    // ==========================================

    // Экранирование спецсимволов XML в текстовых полях
    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")

    // Табельный номер в имени файла: только разрешённые символы
    private fun sanitizeTab(tab: String): String =
        tab.replace(Regex("[\\\\/:*?\"<>|\\s]"), "_").take(20)

    // ФИО в имени файла: без пробелов и запрещённых символов
    private fun safeFioForFile(fio: String): String =
        fio.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "")
            .replace(Regex("\\s+"), "_")
            .take(40)
            .ifBlank { "Sotrudnik" }
}
