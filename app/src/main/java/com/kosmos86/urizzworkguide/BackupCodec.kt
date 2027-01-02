package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Кодек бэкапа: сборка JSON, валидация и восстановление — единое место формата.
 * Версии формата:
 *   1–5 — исторические (без settings_history и kind);
 *   6   — + kind календаря, + instruction работ (текущие бэкапы, снимков настроек НЕТ);
 *   7   — + settings_history (снимки настроек), + identity, + status дня, qty без округления.
 */
object BackupCodec {

    const val FORMAT_VERSION = 7
    private const val APP_TAG = "URIZZ WorkGuide"

    /** Итог рестора: счётчики + предупреждения о потерях из старых форматов. */
    data class Report(
        val works: Int = 0,
        val days: Int = 0,
        val calendar: Int = 0,
        val snapshots: Int = 0,
        val warnings: List<String> = emptyList()
    )

    class NotOurBackup : Exception("Файл не является резервной копией URIZZ WorkGuide")
    class TooNew(val fileVersion: Int) :
        Exception("Файл создан более новой версией приложения — обновите URIZZ")
    class Corrupted(detail: String) : Exception("Повреждённый файл бэкапа: $detail")

    // ==================== СБОРКА ====================

    fun build(db: DbHelper, prefs: SharedPreferences): JSONObject {
        val root = JSONObject()
        root.put("app", APP_TAG)
        root.put("version", FORMAT_VERSION)
        root.put("created", LocalDateTime.now()
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))

        val settings = JSONObject()
        settings.put("salary", PreferencesHelper.getSalaryString(prefs))
        settings.put("shifts_per_month", PreferencesHelper.getShiftsPerMonth(prefs).toString())
        settings.put("ndfl", PreferencesHelper.getNdflString(prefs))
        settings.put("shift_hours", PreferencesHelper.getShiftHoursString(prefs))
        settings.put("entry_group_filter", PreferencesHelper.getEntryGroupFilter(prefs))
        settings.put("show_net", PreferencesHelper.isShowNet(prefs))
        root.put("settings", settings)

        // Идентификация для шапки Excel/CSV-отчётов
        val identity = JSONObject()
        identity.put("fio", PreferencesHelper.getUserFio(prefs))
        identity.put("tab_num", PreferencesHelper.getUserTableNum(prefs))
        root.put("identity", identity)

        val worksArray = org.json.JSONArray()
        db.getAllWorks().forEach { work ->
            val w = JSONObject()
            w.put("code", work.code)
            w.put("name", work.name)
            w.put("hours", work.hours)
            w.put("is_favorite", if (work.isFavorite) 1 else 0)
            w.put("sort_order", work.sortOrder)
            w.put("instruction", db.getInstruction(work.id) ?: "")
            worksArray.put(w)
        }
        root.put("works", worksArray)

        val daysArray = org.json.JSONArray()
        db.getAllDays().forEach { day ->
            val d = JSONObject()
            d.put("date", day.date)
            d.put("status", day.status)
            d.put("note", day.note)
            d.put("total_hours", day.totalHours)
            d.put("earnings", day.earnings)
            d.put("overtime_hours", day.overtimeHours)
            val lines = org.json.JSONArray()
            db.getDayWorks(day.id).forEach { line ->
                val l = JSONObject()
                l.put("code", line.work.code)
                l.put("qty", line.qty)               // без toInt — дробные qty сохраняются
                l.put("comment", line.comment)
                lines.put(l)
            }
            d.put("works", lines)
            daysArray.put(d)
        }
        root.put("days", daysArray)

        val calendarArray = org.json.JSONArray()
        db.getAllCalendarDaysWithKind().forEach { (date, info) ->
            val c = JSONObject()
            c.put("date", date)
            c.put("is_work", info.first)
            c.put("kind", info.second)
            calendarArray.put(c)
        }
        root.put("calendar", calendarArray)

        // Снимки настроек — сердце единого расчёта: без них Settlement на новом
        // устройстве пересчитает прошлое по неверным ставкам
        val snapshotsArray = org.json.JSONArray()
        db.getAllSettingsSnapshots().forEach { s ->
            val sn = JSONObject()
            sn.put("from_date", s.fromDate)
            sn.put("salary", s.salary)
            sn.put("shifts_per_month", s.shiftsPerMonth)
            sn.put("ndfl", s.ndfl)
            sn.put("shift_hours", s.shiftHours)
            val ops = org.json.JSONArray()
            s.operands.forEach { op ->
                val o = JSONObject()
                o.put("name", op.name); o.put("percent", op.percent)
                o.put("base", op.base); o.put("enabled", op.enabled)
                ops.put(o)
            }
            sn.put("operands", ops)
            snapshotsArray.put(sn)
        }
        root.put("settings_history", snapshotsArray)

        return root
    }

    // ==================== ВАЛИДАЦИЯ ====================

    /** Ранняя проверка до рестора: наш ли файл, читаема ли версия. */
    fun validate(root: JSONObject) {
        if (root.optString("app") != APP_TAG) throw NotOurBackup()
        val v = root.optInt("version", 0)
        if (v <= 0) throw Corrupted("не указана версия формата")
        if (v > FORMAT_VERSION) throw TooNew(v)
    }

    // ==================== РЕСТОР ====================

    /**
     * replaceAll = true — таблицы чистятся перед вставкой (точная копия бэкапа);
     * replaceAll = false — слияние (upsert), старые записи остаются.
     * Настройки в prefs применяются ТОЛЬКО после успешной транзакции.
     */
    fun restore(
        db: DbHelper,
        prefs: SharedPreferences,
        root: JSONObject,
        replaceAll: Boolean
    ): Report {
        validate(root)
        val v = root.optInt("version", 0)
        val warnings = mutableListOf<String>()
        if (v < 7) {
            warnings.add("Бэкап старого формата (v$v): без истории настроек — прошлые месяцы могут пересчитаться по текущим ставкам")
        }

        val writableDb = db.writableDatabase
        var nWorks = 0; var nDays = 0; var nCal = 0; var nSnap = 0

        writableDb.beginTransaction()
        try {
            if (replaceAll) db.clearAllData(writableDb)

            root.optJSONArray("works")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val w = arr.getJSONObject(i)
                    db.upsertWorkByCode(
                        code = w.getString("code"),
                        name = w.optString("name", "Без названия"),
                        hours = w.optDouble("hours", 0.0),
                        isFavorite = w.optInt("is_favorite", 0) == 1 || w.optBoolean("is_favorite", false),
                        sortOrder = w.optInt("sort_order", 0),
                        instruction = w.optString("instruction", "")
                    )
                    nWorks++
                }
            }

            root.optJSONArray("days")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.getJSONObject(i)
                    val quantities = mutableMapOf<Long, Double>()
                    val comments = mutableMapOf<Long, String>()
                    d.optJSONArray("works")?.let { lines ->
                        for (j in 0 until lines.length()) {
                            val l = lines.getJSONObject(j)
                            val workId = db.workIdByCode(l.getString("code")) ?: continue
                            quantities[workId] = l.optDouble("qty", 0.0)
                            val c = l.optString("comment", "")
                            if (c.isNotBlank()) comments[workId] = c
                        }
                    }
                    db.saveDay(
                        date = d.getString("date"),
                        status = d.optString("status", ""),
                        note = d.optString("note", ""),
                        quantities = quantities,
                        comments = comments,
                        totalHours = d.optDouble("total_hours", 0.0),
                        earnings = d.optDouble("earnings", 0.0),
                        overtimeHours = d.optDouble("overtime_hours", 0.0)
                    )

                    nDays++
                }
            }

            root.optJSONArray("calendar")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    val date = c.getString("date")
                    db.setWorkDay(date, c.optBoolean("is_work", false))
                    db.setDayKind(date, c.optInt("kind", 0))
                    nCal++
                }
            }

            if (v >= 7) {
                root.optJSONArray("settings_history")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val sn = arr.getJSONObject(i)
                        val ops = mutableListOf<Operand>()
                        sn.optJSONArray("operands")?.let { oa ->
                            for (j in 0 until oa.length()) {
                                val o = oa.getJSONObject(j)
                                ops.add(Operand(
                                    name = o.optString("name", "Операнд"),
                                    percent = o.optDouble("percent", 0.0),
                                    base = o.optInt("base", 0),
                                    enabled = o.optBoolean("enabled", true)
                                ))
                            }
                        }
                        db.upsertSettingsSnapshot(
                            fromDate = sn.getString("from_date"),
                            salary = sn.optDouble("salary", 0.0),
                            shiftsPerMonth = sn.optDouble("shifts_per_month", 0.0),
                            ndfl = sn.optDouble("ndfl", 0.13),
                            shiftHours = sn.optDouble("shift_hours", 8.0),
                            operands = ops
                        )
                        nSnap++
                    }
                }
            }

            writableDb.setTransactionSuccessful()
        } finally {
            writableDb.endTransaction()
        }

        // Prefs — только после успешной транзакции: откат не должен оставлять
        // настройки изменёнными
        root.optJSONObject("settings")?.let { applySettings(prefs, it) }
        root.optJSONObject("identity")?.let { applyIdentity(prefs, it) }

        return Report(nWorks, nDays, nCal, nSnap, warnings)
    }

    private fun applySettings(prefs: SharedPreferences, s: JSONObject) {
        // Имена сеттеров и типы — как в PreferencesHelper: все денежные — строкой
        if (s.has("salary")) PreferencesHelper.setSalary(prefs, s.getString("salary"))
        if (s.has("shifts_per_month")) PreferencesHelper.setShiftsPerMonth(prefs, s.getString("shifts_per_month"))
        if (s.has("ndfl")) PreferencesHelper.setNdfl(prefs, s.getString("ndfl"))
        if (s.has("shift_hours")) PreferencesHelper.setShiftHours(prefs, s.getString("shift_hours"))
        if (s.has("entry_group_filter")) PreferencesHelper.setEntryGroupFilter(prefs, s.getInt("entry_group_filter"))
        if (s.has("show_net")) PreferencesHelper.setShowNet(prefs, s.getBoolean("show_net"))
    }

    private fun applyIdentity(prefs: SharedPreferences, s: JSONObject) {
        val fio = s.optString("fio", "")
        if (fio.isNotBlank()) PreferencesHelper.setUserFio(prefs, fio)
        val tab = s.optString("tab_num", "")
        if (tab.isNotBlank()) PreferencesHelper.setUserTableNum(prefs, tab)
    }

}
