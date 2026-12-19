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

    fun export(
        context: Context,
        fio: String,
        tabNum: String,
        userId: String,
        days: List<DayRecord>,
        db: DbHelper
    ): Uri {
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
    <Cell><Data ss:Type="String">Таб№</Data></Cell>
    <Cell><Data ss:Type="String">Дата</Data></Cell>
    <Cell><Data ss:Type="String">Код работы</Data></Cell>
    <Cell><Data ss:Type="String">Название работы</Data></Cell>
    <Cell><Data ss:Type="String">Количество</Data></Cell>
   </Row>
""")

        for (day in days) {
            val works = db.getDayWorks(day.id)
            for (work in works) {
                val dateRu = Fmt.dateRu(day.date)
                xmlBuilder.append("   <Row>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$userId</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$fio</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$tabNum</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$dateRu</Data></Cell>\n")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">${work.work.code}</Data></Cell>\n")
                val safeName = work.work.name.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                xmlBuilder.append("    <Cell><Data ss:Type=\"String\">$safeName</Data></Cell>\n")
                // Количество — целое
                xmlBuilder.append("    <Cell><Data ss:Type=\"Number\">${work.qty.toInt()}</Data></Cell>\n")
                xmlBuilder.append("   </Row>\n")
            }
        }

        xmlBuilder.append("""  </Table>
 </Worksheet>
</Workbook>""")

        val fileName = "Отчет_${System.currentTimeMillis()}.xls"
        val bytes = xmlBuilder.toString().toByteArray(Charsets.UTF_8)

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
}
