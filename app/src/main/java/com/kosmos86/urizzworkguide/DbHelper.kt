package com.kosmos86.urizzworkguide

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate
import java.util.Locale

class DbHelper(context: Context) : SQLiteOpenHelper(context, "workguide.db", null, 11) {

    private val appContext = context.applicationContext
    companion object {
        @Volatile
        private var instance: DbHelper? = null

        fun get(context: Context): DbHelper =
            instance ?: synchronized(this) {
                instance ?: DbHelper(context.applicationContext).also { instance = it }
            }
    }

    private val workColumns =
        "id, code, name, hours, is_favorite, sort_order, COALESCE(instruction, '') AS instruction"

    // ============================================================
    // СПИСОК МИГРАЦИЙ (Каждый элемент - шаг на 1 версию вверх)
    // ============================================================
    private val migrations: List<(SQLiteDatabase) -> Unit> = listOf(
        { db ->
            db.execSQL("DROP TABLE IF EXISTS day_works")
            db.execSQL("DROP TABLE IF EXISTS days")
            db.execSQL("DROP TABLE IF EXISTS works")
            createWorksTable(db)
            createDaysTable(db)
            createDayWorksTable(db)
            seedWorks(db)
        },
        { db -> db.execSQL("ALTER TABLE works ADD COLUMN instruction TEXT") },
        { db -> db.execSQL("ALTER TABLE days ADD COLUMN overtime_hours REAL NOT NULL DEFAULT 0") },
        { db ->
            db.execSQL("ALTER TABLE day_works ADD COLUMN comment TEXT DEFAULT ''")
            createCalendarDaysTable(db)
        },
        { db -> db.execSQL("ALTER TABLE calendar_days ADD COLUMN kind INTEGER NOT NULL DEFAULT 0") },
        { db ->
            val exists = db.rawQuery("SELECT id FROM works WHERE code = ?", arrayOf("ПР.01")).use { it.moveToFirst() }
            if (!exists) {
                db.execSQL("INSERT INTO works(code, name, hours, is_favorite, sort_order) VALUES ('ПР.01', 'Работа в офисе', 8.0, 0, 999)")
            }
        },
        { db ->
            WorkSeed.works.forEachIndexed { index, seedWork ->
                val cv = ContentValues().apply {
                    put("name", seedWork.name)
                    put("hours", seedWork.hours)
                }
                val rowsUpdated = db.update("works", cv, "code = ?", arrayOf(seedWork.code))
                if (rowsUpdated == 0) {
                    cv.put("code", seedWork.code)
                    cv.put("is_favorite", 0)
                    cv.put("sort_order", index)
                    db.insert("works", null, cv)
                }
            }
        },
        { db ->
            try {
                db.execSQL("ALTER TABLE day_works ADD COLUMN comment TEXT DEFAULT ''")
            } catch (e: Exception) { }
        },
        { db ->
            db.execSQL(
                "UPDATE days SET total_hours = ROUND(total_hours, 2), " +
                        "overtime_hours = ROUND(overtime_hours, 2), earnings = ROUND(earnings, 2)"
            )
        }
        ,
        { db ->
            // v10 → v11: история настроек. Настройки меняются только текущей датой
            // и применяются к текущим и будущим дням; прошлое не пересчитывается.
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS settings_history (" +
                        "from_date TEXT PRIMARY KEY NOT NULL, " +
                        "salary REAL NOT NULL, shifts_per_month REAL NOT NULL, " +
                        "ndfl REAL NOT NULL, shift_hours REAL NOT NULL, " +
                        "formula_json TEXT NOT NULL DEFAULT '')"
            )
            seedInitialSettingsHistory(db)
        }

    )

    override fun onCreate(db: SQLiteDatabase) {
        createWorksTable(db)
        createDaysTable(db)
        createDayWorksTable(db)
        createCalendarDaysTable(db)
        createSettingsHistoryTable(db)
        seedWorks(db)
        seedInitialSettingsHistory(db)
    }


    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        for (i in oldVersion until newVersion) {
            if (i - 1 in migrations.indices) {
                migrations[i - 1].invoke(db)
            }
        }
        // Пересчёт начислений откладываем: внутри onUpgrade базу открывать нельзя
        if (oldVersion < 10) {
            appContext.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().putBoolean("needs_recalc", true).apply()
        }
    }


    // ============================================================
    // СОЗДАНИЕ ТАБЛИЦ
    // ============================================================
    private fun createWorksTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE works (id INTEGER PRIMARY KEY AUTOINCREMENT, code TEXT NOT NULL, name TEXT NOT NULL, hours REAL NOT NULL, is_favorite INTEGER NOT NULL DEFAULT 0, sort_order INTEGER NOT NULL DEFAULT 0, instruction TEXT)""")
    }

    private fun createDaysTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE days (id INTEGER PRIMARY KEY AUTOINCREMENT, date TEXT NOT NULL UNIQUE, status TEXT NOT NULL, note TEXT, total_hours REAL NOT NULL DEFAULT 0, earnings REAL NOT NULL DEFAULT 0, overtime_hours REAL NOT NULL DEFAULT 0)""")
    }

    private fun createDayWorksTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE day_works (id INTEGER PRIMARY KEY AUTOINCREMENT, day_id INTEGER NOT NULL, work_id INTEGER NOT NULL, qty REAL NOT NULL DEFAULT 0, comment TEXT DEFAULT '', FOREIGN KEY(day_id) REFERENCES days(id), FOREIGN KEY(work_id) REFERENCES works(id))""")
    }

    private fun createCalendarDaysTable(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE IF NOT EXISTS calendar_days(date TEXT PRIMARY KEY, is_work INTEGER NOT NULL DEFAULT 0, kind INTEGER NOT NULL DEFAULT 0)""")
    }

    private fun createSettingsHistoryTable(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS settings_history (" +
                    "from_date TEXT PRIMARY KEY NOT NULL, " +
                    "salary REAL NOT NULL, shifts_per_month REAL NOT NULL, " +
                    "ndfl REAL NOT NULL, shift_hours REAL NOT NULL, " +
                    "formula_json TEXT NOT NULL DEFAULT '')"
        )
    }

    /** Стартовая запись из текущих prefs — чтобы старые дни не потеряли расчёт. */
    private fun seedInitialSettingsHistory(db: SQLiteDatabase) {
        val hasAny = db.rawQuery("SELECT COUNT(*) FROM settings_history", null)
            .use { it.moveToFirst() && it.getInt(0) > 0 }
        if (hasAny) return
        val sp = appContext.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val cv = ContentValues().apply {
            put("from_date", "1970-01-01")
            put("salary", PreferencesHelper.getSalary(sp))
            put("shifts_per_month", PreferencesHelper.getShiftsPerMonth(sp))
            put("ndfl", PreferencesHelper.getNdfl(sp))
            put("shift_hours", PreferencesHelper.getShiftHours(sp))
            put("formula_json", sp.getString("formula_json", null) ?: "")
        }
        db.insertWithOnConflict("settings_history", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }


    private fun seedWorks(db: SQLiteDatabase) {
        WorkSeed.works.forEachIndexed { index, work ->
            val cv = ContentValues().apply {
                put("code", work.code)
                put("name", work.name)
                put("hours", work.hours)
                put("sort_order", index)
            }
            db.insert("works", null, cv)
        }
    }

    // ============================================================
    // СТАНДАРТНЫЕ CRUD МЕТОДЫ
    // ============================================================
    private fun parseWork(c: Cursor): Work = Work(
        id = c.getLong(0), code = c.getString(1), name = c.getString(2), hours = c.getDouble(3),
        isFavorite = c.getInt(4) == 1, sortOrder = c.getInt(5), instruction = c.getString(6)
    )


    fun getAllWorks(): List<Work> {
        val list = mutableListOf<Work>()
        readableDatabase.rawQuery("SELECT $workColumns FROM works ORDER BY is_favorite DESC, sort_order ASC", null).use { cursor ->
            while (cursor.moveToNext()) list.add(parseWork(cursor))
        }
        return list
    }

    fun getWorkById(id: Long): Work? {
        readableDatabase.rawQuery("SELECT $workColumns FROM works WHERE id = ?", arrayOf(id.toString())).use { cursor ->
            if (cursor.moveToFirst()) return parseWork(cursor)
        }
        return null
    }

    fun setFavorite(workId: Long, favorite: Boolean) {
        val cv = ContentValues().apply { put("is_favorite", if (favorite) 1 else 0) }
        writableDatabase.update("works", cv, "id = ?", arrayOf(workId.toString()))
    }

    fun getInstruction(workId: Long): String? {
        readableDatabase.rawQuery("SELECT instruction FROM works WHERE id = ?", arrayOf(workId.toString())).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0)
        }
        return null
    }

    fun workIdByCode(code: String): Long? {
        readableDatabase.rawQuery("SELECT id FROM works WHERE code = ?", arrayOf(code)).use { c -> if (c.moveToFirst()) return c.getLong(0) }
        return null
    }

    fun upsertWorkByCode(code: String, name: String, hours: Double, isFavorite: Boolean, sortOrder: Int, instruction: String): Long {
        val cv = ContentValues().apply {
            put("name", name); put("hours", hours); put("is_favorite", if (isFavorite) 1 else 0); put("sort_order", sortOrder)
            put("instruction", instruction)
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

    fun getDayComments(date: String): Map<Long, String> {
        val map = mutableMapOf<Long, String>()
        readableDatabase.rawQuery("SELECT dw.work_id, dw.comment FROM day_works dw JOIN days d ON d.id = dw.day_id WHERE d.date = ?", arrayOf(date)).use { c ->
            while (c.moveToNext()) {
                val comment = c.getString(1) ?: ""
                if (comment.isNotBlank()) map[c.getLong(0)] = comment
            }
        }
        return map
    }

    fun getDayQuantities(date: String): Map<Long, Double> {
        val map = mutableMapOf<Long, Double>()
        readableDatabase.rawQuery("SELECT dw.work_id, dw.qty FROM day_works dw JOIN days d ON d.id = dw.day_id WHERE d.date = ?", arrayOf(date)).use { cursor ->
            while (cursor.moveToNext()) map[cursor.getLong(0)] = cursor.getDouble(1)
        }
        return map
    }

    fun getDay(date: String): DayRecord? {
        readableDatabase.rawQuery("SELECT id, date, status, note, total_hours, earnings, overtime_hours FROM days WHERE date = ?", arrayOf(date)).use { cursor ->
            if (cursor.moveToFirst()) return DayRecord(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3) ?: "", cursor.getDouble(4), cursor.getDouble(5), cursor.getDouble(6))
        }
        return null
    }

    fun getAllDays(): List<DayRecord> {
        val list = mutableListOf<DayRecord>()
        readableDatabase.rawQuery("SELECT id, date, status, note, total_hours, earnings, overtime_hours FROM days ORDER BY date DESC", null).use { cursor ->
            while (cursor.moveToNext()) list.add(DayRecord(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3) ?: "", cursor.getDouble(4), cursor.getDouble(5), cursor.getDouble(6)))
        }
        return list
    }

    fun getDaysBetween(from: String, to: String): List<DayRecord> {
        val list = mutableListOf<DayRecord>()
        readableDatabase.rawQuery("SELECT id, date, status, note, total_hours, earnings, overtime_hours FROM days WHERE date BETWEEN ? AND ? ORDER BY date DESC", arrayOf(from, to)).use { cursor ->
            while (cursor.moveToNext()) list.add(DayRecord(cursor.getLong(0), cursor.getString(1), cursor.getString(2), cursor.getString(3) ?: "", cursor.getDouble(4), cursor.getDouble(5), cursor.getDouble(6)))
        }
        return list
    }

    fun getDayWorks(dayId: Long): List<DayWorkLine> {
        val list = mutableListOf<DayWorkLine>()
        readableDatabase.rawQuery(
            """SELECT w.id, w.code, w.name, w.hours, w.is_favorite, w.sort_order, COALESCE(w.instruction, '') AS instruction, dw.qty, dw.comment FROM day_works dw JOIN works w ON w.id = dw.work_id WHERE dw.day_id = ? ORDER BY w.sort_order ASC""",
            arrayOf(dayId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(DayWorkLine(parseWork(cursor), cursor.getDouble(7), cursor.getString(8) ?: ""))
        }
        return list
    }


    fun saveDay(date: String, status: String, note: String, quantities: Map<Long, Double>, comments: Map<Long, String> = emptyMap(), totalHours: Double, earnings: Double, overtimeHours: Double = 0.0): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val existingId = readableDatabase.rawQuery("SELECT id FROM days WHERE date = ?", arrayOf(date)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
            val dayId: Long
            if (existingId != -1L) {
                val cv = ContentValues().apply { put("status", status); put("note", note); put("total_hours", totalHours); put("earnings", earnings); put("overtime_hours", overtimeHours) }
                db.update("days", cv, "id = ?", arrayOf(existingId.toString()))
                db.delete("day_works", "day_id = ?", arrayOf(existingId.toString()))
                dayId = existingId
            } else {
                val cv = ContentValues().apply { put("date", date); put("status", status); put("note", note); put("total_hours", totalHours); put("earnings", earnings); put("overtime_hours", overtimeHours) }
                dayId = db.insert("days", null, cv)
            }
            quantities.forEach { (workId, qty) ->
                if (qty > 0) {
                    val cv = ContentValues().apply { put("day_id", dayId); put("work_id", workId); put("qty", qty); put("comment", comments[workId] ?: "") }
                    db.insert("day_works", null, cv)
                }
            }
            db.setTransactionSuccessful()
            return dayId
        } finally { db.endTransaction() }
    }

    fun deleteDay(date: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val id = readableDatabase.rawQuery("SELECT id FROM days WHERE date = ?", arrayOf(date)).use { if (it.moveToFirst()) it.getLong(0) else -1L }
            if (id != -1L) {
                db.delete("day_works", "day_id = ?", arrayOf(id.toString()))
                db.delete("days", "id = ?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    fun isWorkDay(date: String): Boolean {
        readableDatabase.rawQuery("SELECT is_work FROM calendar_days WHERE date = ?", arrayOf(date)).use { c -> if (c.moveToFirst()) return c.getInt(0) == 1 }
        return false
    }

    private fun insertCalendarDay(date: String, isWork: Boolean, kind: Int) {
        val cv = ContentValues().apply { put("date", date); put("is_work", if (isWork) 1 else 0); put("kind", kind) }
        writableDatabase.insert("calendar_days", null, cv)
    }

    fun setWorkDay(date: String, isWork: Boolean) {
        val cv = ContentValues().apply { put("is_work", if (isWork) 1 else 0) }
        if (writableDatabase.update("calendar_days", cv, "date = ?", arrayOf(date)) == 0) insertCalendarDay(date, isWork, 0)
    }

    fun setDayKind(date: String, kind: Int) {
        val cv = ContentValues().apply { put("kind", kind) }
        if (writableDatabase.update("calendar_days", cv, "date = ?", arrayOf(date)) == 0) insertCalendarDay(date, false, kind)
    }


    fun getDayKind(date: String): Int {
        readableDatabase.rawQuery("SELECT kind FROM calendar_days WHERE date = ?", arrayOf(date)).use { c -> if (c.moveToFirst()) return c.getInt(0) }
        return 0
    }

    fun workDaysInMonth(year: Int, month: Int): Int {
        val prefix = String.format(Locale.US, "%04d-%02d", year, month)
        readableDatabase.rawQuery("SELECT COUNT(*) FROM calendar_days WHERE date LIKE ? AND is_work = 1", arrayOf("$prefix%")).use { c -> if (c.moveToFirst()) return c.getInt(0) }
        return 0
    }

    /** Все отметки календаря за месяц одним запросом: дата → (is_work, kind) */
    fun getMonthCalendar(year: Int, month: Int): Map<String, Pair<Boolean, Int>> {
        val prefix = String.format(Locale.US, "%04d-%02d", year, month)
        val map = mutableMapOf<String, Pair<Boolean, Int>>()
        readableDatabase.rawQuery(
            "SELECT date, is_work, kind FROM calendar_days WHERE date LIKE ?",
            arrayOf("$prefix%")
        ).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = Pair(c.getInt(1) == 1, c.getInt(2))
        }
        return map
    }


    fun hasCalendarDaysInMonth(year: Int, month: Int): Boolean {
        val prefix = String.format(Locale.US, "%04d-%02d", year, month)
        readableDatabase.rawQuery("SELECT COUNT(*) FROM calendar_days WHERE date LIKE ?", arrayOf("$prefix%")).use { c -> if (c.moveToFirst()) return c.getInt(0) > 0 }
        return false
    }

    fun getAllCalendarDaysWithKind(): Map<String, Pair<Boolean, Int>> {
        val map = mutableMapOf<String, Pair<Boolean, Int>>()
        readableDatabase.rawQuery("SELECT date, is_work, kind FROM calendar_days", null).use { c ->
            while (c.moveToNext()) map[c.getString(0)] = Pair(c.getInt(1) == 1, c.getInt(2))
        }
        return map
    }


    fun autoFillYear(year: Int, holidays: Set<String>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (month in 1..12) {
                val first = java.time.LocalDate.of(year, month, 1)
                for (d in 1..first.lengthOfMonth()) {
                    val date = first.withDayOfMonth(d)
                    val weekend = date.dayOfWeek == java.time.DayOfWeek.SATURDAY || date.dayOfWeek == java.time.DayOfWeek.SUNDAY
                    val holiday = holidays.contains(String.format(java.util.Locale.US, "%02d-%02d", month, d))
                    val cv = ContentValues().apply { put("date", date.toString()); put("is_work", if (!(weekend || holiday)) 1 else 0); put("kind", 0) }
                    db.insertWithOnConflict("calendar_days", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    /** Снимок настроек, действовавших на дату дня. */
    fun settingsForDate(date: LocalDate): SettingsSnapshot {
        readableDatabase.rawQuery(
            "SELECT from_date, salary, shifts_per_month, ndfl, shift_hours, formula_json " +
                    "FROM settings_history WHERE from_date <= ? ORDER BY from_date DESC LIMIT 1",
            arrayOf(date.toString())
        ).use { c ->
            if (c.moveToFirst()) return SettingsSnapshot(
                fromDate = c.getString(0),
                salary = c.getDouble(1),
                shiftsPerMonth = c.getDouble(2),
                ndfl = c.getDouble(3),
                shiftHours = c.getDouble(4),
                operands = readOperandsSafe(c.getString(5))
            )
        }
        // На случай пустой таблицы — дефолты
        return SettingsSnapshot("1970-01-01", 28060.0, 21.0, 0.13, 8.0, PayCalc.defaultOperands())
    }

    private fun readOperandsSafe(json: String): List<Operand> {
        if (json.isBlank()) return PayCalc.defaultOperands()
        return try {
            val arr = org.json.JSONArray(json)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Operand(
                    name = o.optString("name", "Операнд"),
                    percent = o.optDouble("percent", 0.0),
                    base = o.optInt("base", 0),
                    enabled = o.optBoolean("enabled", true)
                )
            }
        } catch (e: Exception) {
            PayCalc.defaultOperands()
        }
    }

    /** Сохранить снимок текущих настроек с датой начала действия (только сегодня). */
    fun saveSettingsSnapshot(fromDate: String, prefs: android.content.SharedPreferences) {
        val cv = ContentValues().apply {
            put("from_date", fromDate)
            put("salary", PreferencesHelper.getSalary(prefs))
            put("shifts_per_month", PreferencesHelper.getShiftsPerMonth(prefs))
            put("ndfl", PreferencesHelper.getNdfl(prefs))
            put("shift_hours", PreferencesHelper.getShiftHours(prefs))
            put("formula_json", prefs.getString("formula_json", null) ?: "")
        }
        writableDatabase.insertWithOnConflict("settings_history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }


    fun recalculateAllDays(prefs: android.content.SharedPreferences) {
        // Каждый день пересчитывается по настройкам СВОЕЙ даты.
        // Смена настроек больше не меняет начисления задним числом.
        val db = writableDatabase
        db.beginTransaction()
        try {
            val days = getAllDays()
            for (day in days) {
                val d = runCatching { LocalDate.parse(day.date) }.getOrNull() ?: continue
                val p = PayCalc.paramsForDate(this, appContext.getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE), d)
                val newEarnings = Fmt.round2(PayCalc.dayGross(p, day.totalHours))
                val newOvertime = Fmt.round2((day.totalHours - p.shiftHours).coerceAtLeast(0.0))
                val cv = ContentValues().apply {
                    put("earnings", newEarnings)
                    put("overtime_hours", newOvertime)
                }
                db.update("days", cv, "id = ?", arrayOf(day.id.toString()))
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }



    /** Одноразовый пересчёт после миграции 9→10. Вызывать после первого открытия базы. */
    fun runPendingRecalc(prefs: SharedPreferences) {
        if (!prefs.getBoolean("needs_recalc", false)) return
        recalculateAllDays(prefs)
        prefs.edit().putBoolean("needs_recalc", false).apply()
    }

    /** Все снимки настроек по возрастанию from_date (для бэкапа). */
    fun getAllSettingsSnapshots(): List<SettingsSnapshot> {
        val list = mutableListOf<SettingsSnapshot>()
        readableDatabase.rawQuery(
            "SELECT from_date, salary, shifts_per_month, ndfl, shift_hours, formula_json FROM settings_history ORDER BY from_date ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list.add(SettingsSnapshot(
                    fromDate = c.getString(0),
                    salary = c.getDouble(1),
                    shiftsPerMonth = c.getDouble(2),
                    ndfl = c.getDouble(3),
                    shiftHours = c.getDouble(4),
                    operands = readOperandsSafe(c.getString(5) ?: "")
                ))
            }
        }
        return list
    }

    /** Upsert снимка при ресторе бэкапа. */
    fun upsertSettingsSnapshot(fromDate: String, salary: Double, shiftsPerMonth: Double,
                               ndfl: Double, shiftHours: Double, operands: List<Operand>) {
        val cv = ContentValues().apply {
            put("from_date", fromDate); put("salary", salary)
            put("shifts_per_month", shiftsPerMonth); put("ndfl", ndfl)
            put("shift_hours", shiftHours)
            put("formula_json", PreferencesHelper.writeOperandsJson(operands))
        }
        writableDatabase.insertWithOnConflict("settings_history", null, cv,
            SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** Полная чистка перед рестора в режиме «Заменить». */
    fun clearAllData(db: SQLiteDatabase) {
        db.delete("day_works", null, null)
        db.delete("days", null, null)
        db.delete("calendar_days", null, null)
        db.delete("settings_history", null, null)
        db.delete("works", null, null)
        seedWorks(db)
        seedInitialSettingsHistory(db)
    }

}