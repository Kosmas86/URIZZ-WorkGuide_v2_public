package com.kosmos86.urizzworkguide

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

/**
 * Единая точка сохранения файлов (отчёты, выгрузки, бэкапы).
 *
 * Android 10+ (Q): запись через MediaStore в «Загрузки» — без разрешений.
 * Android 9 и ниже: файл в app-папку (getExternalFilesDir), доступ через
 * FileProvider. Параметр appDirSub задаёт подпапку внутри app-папки
 * (например, DIRECTORY_DOWNLOADS — как раньше делал Excel-экспорт).
 *
 * Возвращает пару: uri файла + человекочитаемое место сохранения для тоста.
 */
object FileSaver {

    fun saveToDownloads(
        context: Context,
        fileName: String,
        mimeType: String,
        bytes: ByteArray,
        appDirSub: String? = null
    ): Pair<Uri, String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
            }
            val uri = context.contentResolver
                .insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Не удалось создать файл")
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            uri to "папка «Загрузки»"
        } else {
            val dir: File = if (appDirSub != null) {
                val d = File(context.getExternalFilesDir(null), appDirSub)
                d.mkdirs()
                d
            } else {
                context.getExternalFilesDir(null)
                    ?: throw IllegalStateException("Нет внешнего хранилища")
            }
            val file = File(dir, fileName)
            file.writeBytes(bytes)
            val uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", file
            )
            uri to dir.absolutePath
        }
    }
}
