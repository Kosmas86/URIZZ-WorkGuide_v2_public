package com.kosmos86.urizzworkguide

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

object ExcelExporter {

    /**
     * Генерирует XML-файл таблицы и сохраняет его в папку "Загрузки" (или кэш для старых версий Android).
     */
    fun export(
        context: Context,
        fio: String,
        userId: String,
        days: List<DayRecord>,
        db: DbHelper
    ): Uri {
        // 1. Формируем XML-содержимое (формат SpreadsheetML)
        val xmlBuilder = StringBuilder()
        xmlBuilder.append("""<?xml version="1.0"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
 xmlns:o="urn:schemas-microsoft-com:office:office"
 xmlns:x="urn:schemas-microsoft-com:office:excel"
 xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
 <Worksheet ss:Name="Отчет">
  <Table>
   <Row>
    <Cell><Data ss:Type="String">ID пользователя</Data></Cell>
    <Cell><Data ss:Type="String">ФИО</Data></Cell>
    <Cell><Data ss:Type="String">Дата</Data></Cell>
    <Cell><Data ss:Type="String">Код работы</Data></Cell>
    <Cell><Data ss:Type="String">Название работы</Data></Cell>
    <Cell><Data ss:Type="String">Количество</Data></Cell>
   </Row>
""")

        // 2. Проходим по всем дням и собираем данные из БД
        for (day in days) {
            val works = db.getDayWorks(day.id)
            for (work in works) {
                xmlBuilder.append("   <Row>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$userId</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$fio</Data></Cell>\n")
                val dateRu = Fmt.dateRu(day.date)
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$dateRu</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">${work.work.code}</Data></Cell>\n")
                // Экранируем спецсимволы для XML
                val safeName = work.work.name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$safeName</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"Number\">${work.qty}</Data></Cell>\n")
                xmlBuilder.append("   </Row>\n")
            }
        }

        xmlBuilder.append("""  </Table>
 </Worksheet>
</Workbook>""")

        // 3. Сохраняем файл
        val fileName = "Отчет_${System.currentTimeMillis()}.xls"
        val bytes = xmlBuilder.toString().toByteArray(Charsets.UTF_8)

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/vnd.ms-excel")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл")

            context.contentResolver.openOutputStream(uri)!!.use { out ->
                out.write(bytes)
            }
            uri
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)!!
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }
    }
}