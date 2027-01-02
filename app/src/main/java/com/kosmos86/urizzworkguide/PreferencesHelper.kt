package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object PreferencesHelper {

    // --- Настройки оклада и налогов (Double для расчетов) ---
    fun getSalary(prefs: SharedPreferences): Double = readDouble(prefs, AppPrefs.KEY_SALARY, 28060.0)
    fun getShiftHours(prefs: SharedPreferences): Double = readDouble(prefs, AppPrefs.KEY_SHIFT_HOURS, 8.0)
    fun getNdfl(prefs: SharedPreferences): Double = readDouble(prefs, AppPrefs.KEY_NDFL, 13.0) / 100.0
    fun getShiftsPerMonth(prefs: SharedPreferences): Double = readDouble(prefs, AppPrefs.KEY_SHIFTS, 21.0)

    // --- Настройки оклада и налогов (String для UI) ---
    fun getSalaryString(prefs: SharedPreferences): String = prefs.getString(AppPrefs.KEY_SALARY, "28060") ?: "28060"
    fun getShiftHoursString(prefs: SharedPreferences): String = prefs.getString(AppPrefs.KEY_SHIFT_HOURS, "8") ?: "8"
    fun getNdflString(prefs: SharedPreferences): String = prefs.getString(AppPrefs.KEY_NDFL, "13") ?: "13"

    fun setSalary(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_SALARY, value).apply()
    fun setShiftHours(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_SHIFT_HOURS, value).apply()
    fun setNdfl(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_NDFL, value).apply()
    fun setShiftsPerMonth(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_SHIFTS, value).apply()

    // --- Тема и палитра ---
    fun getTheme(prefs: SharedPreferences): String = prefs.getString(AppPrefs.KEY_THEME, "system") ?: "system"
    fun setTheme(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_THEME, value).apply()

    fun getPalette(prefs: SharedPreferences): String = prefs.getString(AppPrefs.KEY_PALETTE, "indigo") ?: "indigo"
    fun setPalette(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_PALETTE, value).apply()

    // --- Режим отображения денег: false — начислено, true — на руки ---
    fun isShowNet(prefs: SharedPreferences): Boolean = prefs.getBoolean(AppPrefs.KEY_SHOW_NET, false)
    fun setShowNet(prefs: SharedPreferences, value: Boolean) =
        prefs.edit().putBoolean(AppPrefs.KEY_SHOW_NET, value).apply()

    // --- Фильтры ---
    fun getEntryGroupFilter(prefs: SharedPreferences): Int = prefs.getInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, 0)
    fun setEntryGroupFilter(prefs: SharedPreferences, value: Int) = prefs.edit().putInt(AppPrefs.KEY_ENTRY_GROUP_FILTER, value).apply()

    // ==========================================
    // НОВЫЕ МЕТОДЫ ДЛЯ ПРОФИЛЯ ПОЛЬЗОВАТЕЛЯ
    // ==========================================

    // Получить ФИО. Если пусто, вернет "Сотрудник"
    fun getUserFio(prefs: SharedPreferences): String = prefs.getString(AppPrefs.KEY_USER_FIO, "Сотрудник") ?: "Сотрудник"
    fun setUserFio(prefs: SharedPreferences, value: String) = prefs.edit().putString(AppPrefs.KEY_USER_FIO, value).apply()

    // Табельный номер. Пустая строка = ещё не введён (спросим при выгрузке)
    fun getUserTableNum(prefs: SharedPreferences): String =
        prefs.getString(AppPrefs.KEY_USER_TABLE_NUM, "") ?: ""
    fun setUserTableNum(prefs: SharedPreferences, value: String) =
        prefs.edit().putString(AppPrefs.KEY_USER_TABLE_NUM, value).apply()


    // Получить ID. Если его нет, генерируем случайный UUID (уникальный идентификатор) и сохраняем
    fun getUserId(prefs: SharedPreferences): String {
        val currentId = prefs.getString(AppPrefs.KEY_USER_ID, null)
        if (currentId != null) return currentId

        // Генерируем короткий ID (первые 8 символов от UUID)
        val newId = UUID.randomUUID().toString().take(8).uppercase()
        prefs.edit().putString(AppPrefs.KEY_USER_ID, newId).apply()
        return newId
    }

    // --- Операнды формулы ---
    fun readOperands(prefs: SharedPreferences): List<Operand> {
        val raw = prefs.getString("formula_json", null) ?: return PayCalc.defaultOperands()
        return try {
            val arr = JSONArray(raw)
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

    fun writeOperands(prefs: SharedPreferences, operands: List<Operand>) {
        val arr = JSONArray()
        operands.forEach { op ->
            val o = JSONObject()
            o.put("name", op.name)
            o.put("percent", op.percent)
            o.put("base", op.base)
            o.put("enabled", op.enabled)
            arr.put(o)
        }
        prefs.edit().putString("formula_json", arr.toString()).apply()
    }

    private fun readDouble(prefs: SharedPreferences, key: String, default: Double): Double {
        return prefs.getString(key, default.toString())?.replace(',', '.')?.toDoubleOrNull() ?: default
    }

    fun writeOperandsJson(operands: List<Operand>): String {
        val arr = org.json.JSONArray()
        operands.forEach { op ->
            val o = org.json.JSONObject()
            o.put("name", op.name); o.put("percent", op.percent)
            o.put("base", op.base); o.put("enabled", op.enabled)
            arr.put(o)
        }
        return arr.toString()
    }

}