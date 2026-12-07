package com.kosmos86.urizzworkguide

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.Locale

class DbHelper(context: Context) :
    SQLiteOpenHelper(context, "workguide.db", null, 7) {

    private val workColumns = "id, code, name, hours, is_favorite, sort_order"
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE works (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                code TEXT NOT NULL,
                name TEXT NOT NULL,
                hours REAL NOT NULL,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                instruction TEXT
            )"""
        )
        db.execSQL(
            """CREATE TABLE days (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL UNIQUE,
                status TEXT NOT NULL,
                note TEXT,
                total_hours REAL NOT NULL DEFAULT 0,
                earnings REAL NOT NULL DEFAULT 0,
                overtime_hours REAL NOT NULL DEFAULT 0
            )"""
        )
        db.execSQL(
            """CREATE TABLE day_works (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                day_id INTEGER NOT NULL,
                work_id INTEGER NOT NULL,
                qty REAL NOT NULL DEFAULT 0,
                FOREIGN KEY(day_id) REFERENCES days(id),
                FOREIGN KEY(work_id) REFERENCES works(id)
            )"""
        )
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS calendar_days(
                date TEXT PRIMARY KEY,
                is_work INTEGER NOT NULL DEFAULT 0,
                kind INTEGER NOT NULL DEFAULT 0)"""
        )

        seedWorks(db)
    }

    fun getDayComments(date: String): Map<Long, String> {
        val map = mutableMapOf<Long, String>()
        readableDatabase.rawQuery(
            "SELECT dw.work_id, dw.comment FROM day_works dw JOIN days d ON d.id = dw.day_id WHERE d.date = ?",
            arrayOf(date)
        ).use { c ->
            while (c.moveToNext()) {
                val comment = c.getString(1) ?: ""
                if (comment.isNotBlank()) map[c.getLong(0)] = comment
            }
        }
        return map
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS day_works")
            db.execSQL("DROP TABLE IF EXISTS days")
            db.execSQL("DROP TABLE IF EXISTS works")
            onCreate(db)
            return
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE works ADD COLUMN instruction TEXT")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE days ADD COLUMN overtime_hours REAL NOT NULL DEFAULT 0")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE day_works ADD COLUMN comment TEXT DEFAULT ''")
            db.execSQL(
                """CREATE TABLE IF NOT EXISTS calendar_days(
                    date TEXT PRIMARY KEY,
                    is_work INTEGER NOT NULL DEFAULT 0)"""
            )
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE calendar_days ADD COLUMN kind INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 7) {
            // Предзагрузка «Работа в офисе» — один раз, без дублей
            val exists = db.rawQuery(
                "SELECT id FROM works WHERE code = ?", arrayOf("ПР.01")
            ).use { it.moveToFirst() }
            if (!exists) {
                db.execSQL(
                    "INSERT INTO works(code, name, hours, is_favorite, sort_order) " +
                            "VALUES ('ПР.01', 'Работа в офисе', 8.0, 0, 999)"
                )
            }
        }
    }

    private fun seedWorks(db: SQLiteDatabase) {
        val seed = listOf(
            Triple("ЮЛ.01", "Экспресс проверка ПУ", 0.52),
            Triple("ЮЛ.02.01", "Проверка (допуск, ограничение по заявке) 1ф ПУ", 1.20),
            Triple("ЮЛ.02.02", "Проверка (допуск, ограничение по заявке) 1ф ПУ, второй и более ПУ в строении", 0.77),
            Triple("ЮЛ.03.01", "Проверка (допуск) 3ф ПУ с представителем потребителя", 1.83),
            Triple("ЮЛ.03.02", "Проверка (допуск) 3ф ПУ с представителем потребителя, второй и более ПУ в строении", 1.40),
            Triple("ЮЛ.04.01", "Проверка (допуск) 3ф ПУ (бригада)", 1.33),
            Triple("ЮЛ.04.02", "Проверка (допуск) 3ф ПУ (бригада) второй и более ПР в строении", 0.90),
            Triple("ЮЛ.05", "Оформление акта о неучтенном потреблении", 1.82),
            Triple("ЮЛ.06", "Оформление бездоговорного потребления", 2.42),
            Triple("ЮЛ.07", "Возобновление ЭЭ", 0.91),
            Triple("ЮЛ.08", "Ограничение за дебиторскую задолженность", 1.21),
            Triple("ЮЛ.09", "Снятие контрольных показаний, 1 строение 1 работа", 0.44),
            Triple("ЮЛ.10", "Программирование ПУ (в офисе, в поле)", 0.73),
            Triple("ЮЛ.11", "Устранение сбоя АСКУЭ (Опт, ЮЛ, ТП, ОДПУ)", 1.48),
            Triple("ФЛ.01", "Экспресс проверка ПУ", 0.24),
            Triple("ФЛ.02", "Проверка (допуск) ПУ электроэнергии (ИЖФ)", 0.89),
            Triple("ФЛ.03", "Проверка (допуск, ограничение по заявке) ПУ электроэнергии (МКД)", 0.71),
            Triple("ФЛ.04", "Снятие контрольных показаний (ИЖФ)", 0.4),
            Triple("ФЛ.05.01", "Снятие контрольных показаний (МКД)", 0.18),
            Triple("ФЛ.05.02", "Снятие контрольных показаний (МКД) второй и более ПУ в помещении", 0.08),
            Triple("ФЛ.06", "Обследование «проблемных» потребителей", 1.48),
            Triple("ФЛ.07", "Проверка перед отключением ИЖД", 0.52),
            Triple("ФЛ.08", "Проверка самовольного подключения (в случае отсутствия подключения)", 0.48),
            Triple("ФЛ.09", "Оформление акта о несанкционированном вмешательстве, о подключении до учета", 1.30),
            Triple("ФЛ.10", "Оформление бездоговорного потребления", 1.53),
            Triple("ФЛ.11", "Ограничение ЭЭ за дебиторскую задолженность (бригада)", 1.21),
            Triple("ФЛ.12", "Возобновление ЭЭ", 0.74),
            Triple("ФЛ.20", "Устранение сбоя АСКУЭ ИПУ ФЛ", 0.98),
            Triple("ПУ.01", "Предмонтажное обследование точек учета", 1.14),
            Triple("ПУ.02.01", "Замена/установка 1ф ПУ, установлен в квартире или закрытом тамбуре", 1.33),
            Triple("ПУ.02.02", "Замена/установка 1ф ПУ, установлен в щите на лестничной площадке", 1.14),
            Triple("ПУ.02.03", "Замена/установка 1ф ПУ, работы в «запакованных» МКД по заявке от УК", 0.89),
            Triple("ПУ.03.01", "Замена/установка 3ф ПУ, физические лица", 2.00),
            Triple("ПУ.03.02", "Замена/установка 3ф ПУ, юридические лица, ОДПУ", 2.22),
            Triple("ПУ.04", "Замена/монтаж 3ф ПУ трансформаторного включения с заменой (установкой) ТТ", 3.64),
            Triple("ПУ.05", "Замена/монтаж ТТ (без замены/установки ПУ)", 0.74),
            Triple("ПУ.06", "Выверка схемы МКД (определение потребителей, подключенных до и после ОДПУ)", 1.11),
            Triple("ПУ.07", "Монтаж шкафа учета для установки приборов учета", 2.22),
            Triple("ПУ.08", "Установка модема с антенной в щиток с подключением одного ПУ", 1.23),
            Triple("ПУ.09", "Установка модема с антенной в щиток с подключением двух ПУ", 1.78),
            Triple("ПР.01", "Работа в офисе", 8.0)
        )
        seed.forEachIndexed { index, (code, name, hours) ->
            val cv = ContentValues().apply {
                put("code", code)
                put("name", name)
                put("hours", hours)
                put("sort_order", index)
            }
            db.insert("works", null, cv)
        }
    }

    // Разбор строки works в объект Work. Колонки идут в порядке workColumns.
    private fun parseWork(c: Cursor): Work = Work(
        id = c.getLong(0),
        code = c.getString(1),
        name = c.getString(2),
        hours = c.getDouble(3),
        isFavorite = c.getInt(4) == 1,
        sortOrder = c.getInt(5)
    )

    fun getAllWorks(): List<Work> {
        val list = mutableListOf<Work>()
        readableDatabase.rawQuery(
            "SELECT $workColumns FROM works ORDER BY is_favorite DESC, sort_order ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(parseWork(cursor))
        }
        return list
    }

    fun setFavorite(workId: Long, favorite: Boolean) {
        val cv = ContentValues().apply {
            put("is_favorite", if (favorite) 1 else 0)
        }
        writableDatabase.update("works", cv, "id = ?", arrayOf(workId.toString()))
    }

    fun getWorkById(id: Long): Work? {
        readableDatabase.rawQuery(
            "SELECT $workColumns FROM works WHERE id = ?",
            arrayOf(id.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) return parseWork(cursor)
        }
        return null
    }

    fun getInstruction(workId: Long): String? {
        readableDatabase.rawQuery(
            "SELECT instruction FROM works WHERE id = ?",
            arrayOf(workId.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return null
    }

    fun getDayQuantities(date: String): Map<Long, Double> {
        val map = mutableMapOf<Long, Double>()
        readableDatabase.rawQuery(
            "SELECT dw.work_id, dw.qty FROM day_works dw JOIN days d ON d.id = dw.day_id WHERE d.date = ?",
            arrayOf(date)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                map[cursor.getLong(0)] = cursor.getDouble(1)
            }
        }
        return map
    }

    fun getDaysBetween(from: String, to: String): List<DayRecord> {
        val list = mutableListOf<DayRecord>()
        readableDatabase.rawQuery(
            "SELECT id, date, status, note, total_hours, earnings, overtime_hours FROM days WHERE date BETWEEN ? AND ? ORDER BY date DESC",
            arrayOf(from, to)
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    DayRecord(
                        id = cursor.getLong(0),
                        date = cursor.getString(1),
                        status = cursor.getString(2),
                        note = cursor.getString(3) ?: "",
                        totalHours = cursor.getDouble(4),
                        earnings = cursor.getDouble(5),
                        overtimeHours = cursor.getDouble(6)
                    )
                )
            }
        }
        return list
    }

    fun getDay(date: String): DayRecord? {
        readableDatabase.rawQuery(
            "SELECT id, date, status, note, total_hours, earnings, overtime_hours FROM days WHERE date = ?",
            arrayOf(date)
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return DayRecord(
                    id = cursor.getLong(0),
                    date = cursor.getString(1),
                    status = cursor.getString(2),
                    note = cursor.getString(3) ?: "",
                    totalHours = cursor.getDouble(4),
                    earnings = cursor.getDouble(5),
                    overtimeHours = cursor.getDouble(6)
                )
            }
        }
        return null
    }

    fun getAllDays(): List<DayRecord> {
        val list = mutableListOf<DayRecord>()
        readableDatabase.rawQuery(
            "SELECT id, date, status, note, total_hours, earnings, overtime_hours FROM days ORDER BY date DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    DayRecord(
                        id = cursor.getLong(0),
                        date = cursor.getString(1),
                        status = cursor.getString(2),
                        note = cursor.getString(3) ?: "",
                        totalHours = cursor.getDouble(4),
                        earnings = cursor.getDouble(5),
                        overtimeHours = cursor.getDouble(6)
                    )
                )
            }
        }
        return list
    }

    // Строка для записи дня: с датой — при вставке, без — при обновлении
    private fun dayValues(
        date: String?,
        status: String,
        note: String,
        totalHours: Double,
        earnings: Double,
        overtimeHours: Double
    ): ContentValues = ContentValues().apply {
        if (date != null) put("date", date)
        put("status", status)
        put("note", note)
        put("total_hours", totalHours)
        put("earnings", earnings)
        put("overtime_hours", overtimeHours)
    }

    fun saveDay(
        date: String,
        status: String,
        note: String,
        quantities: Map<Long, Double>,
        comments: Map<Long, String> = emptyMap(),
        totalHours: Double,
        earnings: Double,
        overtimeHours: Double = 0.0
    ): Long {

        val db = writableDatabase
        db.beginTransaction()
        try {
            val existingId = readableDatabase.rawQuery(
                "SELECT id FROM days WHERE date = ?", arrayOf(date)
            ).use { if (it.moveToFirst()) it.getLong(0) else -1L }

            val dayId: Long
            if (existingId != -1L) {
                db.update(
                    "days",
                    dayValues(null, status, note, totalHours, earnings, overtimeHours),
                    "id = ?", arrayOf(existingId.toString())
                )
                db.delete("day_works", "day_id = ?", arrayOf(existingId.toString()))
                dayId = existingId
            } else {
                dayId = db.insert(
                    "days", null,
                    dayValues(date, status, note, totalHours, earnings, overtimeHours)
                )
            }

            quantities.forEach { (workId, qty) ->
                if (qty > 0) {
                    val cv = ContentValues().apply {
                        put("day_id", dayId)
                        put("work_id", workId)
                        put("qty", qty)
                        put("comment", comments[workId] ?: "")
                    }
                    db.insert("day_works", null, cv)
                }
            }
            db.setTransactionSuccessful()
            return dayId
        } finally {
            db.endTransaction()
        }
    }

    fun isWorkDay(date: String): Boolean {
        readableDatabase.rawQuery(
            "SELECT is_work FROM calendar_days WHERE date = ?", arrayOf(date)
        ).use { c -> if (c.moveToFirst()) return c.getInt(0) == 1 }
        return false
    }

    // Вставка строки календаря, если день ещё не заведён
    private fun insertCalendarDay(date: String, isWork: Boolean, kind: Int) {
        val cv = ContentValues().apply {
            put("date", date)
            put("is_work", if (isWork) 1 else 0)
            put("kind", kind)
        }
        writableDatabase.insert("calendar_days", null, cv)
    }

    fun setWorkDay(date: String, isWork: Boolean) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("is_work", if (isWork) 1 else 0)
        }
        // Обновляем только is_work, чтобы не стереть отметку больничного
        if (db.update("calendar_days", cv, "date = ?", arrayOf(date)) == 0) {
            insertCalendarDay(date, isWork, kind = 0)
        }
    }

    // kind: 0 — обычный день, 1 — больничный.
    // Помеченный день остаётся плановой сменой, но исключается из недобора ЗП.
    fun setDayKind(date: String, kind: Int) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("kind", kind) }
        if (db.update("calendar_days", cv, "date = ?", arrayOf(date)) == 0) {
            insertCalendarDay(date, isWork = true, kind = kind)
        }
    }

    fun getDayKind(date: String): Int {
        readableDatabase.rawQuery(
            "SELECT kind FROM calendar_days WHERE date = ?", arrayOf(date)
        ).use { c -> if (c.moveToFirst()) return c.getInt(0) }
        return 0
    }

    // Даты с отметками в периоде — для исключения из расчётов на главной
    fun markedDatesBetween(from: String, to: String): Set<String> {
        val out = mutableSetOf<String>()
        readableDatabase.rawQuery(
            "SELECT date FROM calendar_days WHERE date BETWEEN ? AND ? AND kind > 0",
            arrayOf(from, to)
        ).use { c -> while (c.moveToNext()) out.add(c.getString(0)) }
        return out
    }

    fun workDaysInMonth(year: Int, month: Int): Int {
        val prefix = String.format(Locale.US, "%04d-%02d", year, month)
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM calendar_days WHERE date LIKE ? AND is_work = 1",
            arrayOf("$prefix%")
        ).use { c -> if (c.moveToFirst()) return c.getInt(0) }
        return 0
    }

    // Проверяет, есть ли хоть одна запись в календаре за указанный месяц
    fun hasCalendarDaysInMonth(year: Int, month: Int): Boolean {
        val prefix = String.format(Locale.US, "%04d-%02d", year, month)
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM calendar_days WHERE date LIKE ?",
            arrayOf("$prefix%")
        ).use { c -> if (c.moveToFirst()) return c.getInt(0) > 0 }
        return false
    }

    // Заполняет весь год по графику 5/2. Всё в одной транзакции — быстро, без лагов.
    fun autoFillYear(year: Int, holidays: Set<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (month in 1..12) {
                val first = java.time.LocalDate.of(year, month, 1)
                for (d in 1..first.lengthOfMonth()) {
                    val date = first.withDayOfMonth(d)
                    val weekend = date.dayOfWeek == java.time.DayOfWeek.SATURDAY ||
                            date.dayOfWeek == java.time.DayOfWeek.SUNDAY
                    val holiday = holidays.contains(
                        String.format(java.util.Locale.US, "%02d-%02d", month, d)
                    )
                    val cv = ContentValues().apply {
                        put("date", date.toString())
                        put("is_work", if (!(weekend || holiday)) 1 else 0)
                        put("kind", 0)
                    }
                    // CONFLICT_IGNORE — не перезаписываем дни, которые уже есть в базе
                    db.insertWithOnConflict(
                        "calendar_days", null, cv, SQLiteDatabase.CONFLICT_IGNORE
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getDayWorks(dayId: Long): List<DayWorkLine> {
        val list = mutableListOf<DayWorkLine>()
        readableDatabase.rawQuery(
            """SELECT w.id, w.code, w.name, w.hours, w.is_favorite, w.sort_order, dw.qty, dw.comment
               FROM day_works dw JOIN works w ON w.id = dw.work_id
               WHERE dw.day_id = ? ORDER BY w.sort_order ASC""",
            arrayOf(dayId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    DayWorkLine(
                        work = parseWork(cursor),
                        qty = cursor.getDouble(6),
                        comment = cursor.getString(7) ?: ""
                    )
                )
            }
        }
        return list
    }

    /*Замечу на будущее: когда дойдём до синхронизации с сервером, кнопка «Удалить» станет важным
    элементом — удалять день нужно и на сервере. */

    fun deleteDay(date: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = readableDatabase.rawQuery(
                "SELECT id FROM days WHERE date = ?", arrayOf(date)
            ).use { if (it.moveToFirst()) it.getLong(0) else -1L }
            if (id != -1L) {
                db.delete("day_works", "day_id = ?", arrayOf(id.toString()))
                db.delete("days", "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getAllCalendarDays(): Map<String, Boolean> {
        val map = mutableMapOf<String, Boolean>()
        readableDatabase.rawQuery("SELECT date, is_work FROM calendar_days", null).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = c.getInt(1) == 1
        }
        return map
    }

    fun workIdByCode(code: String): Long? {
        readableDatabase.rawQuery("SELECT id FROM works WHERE code = ?", arrayOf(code)).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return null
    }

    fun upsertWorkByCode(
        code: String,
        name: String,
        hours: Double,
        isFavorite: Boolean,
        sortOrder: Int,
        instruction: String
    ): Long {
        // Общая часть ContentValues для вставки и обновления; код добавляется только при вставке
        val cv = ContentValues().apply {
            put("name", name)
            put("hours", hours)
            put("is_favorite", if (isFavorite) 1 else 0)
            put("sort_order", sortOrder)
            if (instruction.isNotBlank()) put("instruction", instruction)
        }
        val existing = workIdByCode(code)
        return if (existing != null) {
            writableDatabase.update("works", cv, "id = ?", arrayOf(existing.toString()))
            existing
        } else {
            cv.put("code", code)
            writableDatabase.insert("works", null, cv)
        }
    }
}
