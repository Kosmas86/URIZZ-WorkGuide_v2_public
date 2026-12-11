package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

data class Operand(
    val name: String,
    val percent: Double,
    val base: Int,
    val enabled: Boolean = true
)

// Режимы расчета зарплаты за день
enum class CalcMode {
    ACTUAL, // По фактическим часам (Текущий)
    FULL_SHIFT // Полная смена (Новый)
}

object PayCalc {

    data class Params(
        val salary: Double,
        val shiftsPerMonth: Double,
        val ndfl: Double,
        val shiftHours: Double,
        val operands: List<Operand>,
        val calcMode: CalcMode = CalcMode.ACTUAL // По умолчанию текущий режим
    )

    fun paramsFor(db: DbHelper, prefs: SharedPreferences, year: Int, month: Int): Params {
        val base = fromPrefs(prefs)
        val shifts = db.workDaysInMonth(year, month)
        return if (shifts > 0) base.copy(shiftsPerMonth = shifts.toDouble()) else base
    }

    fun fromPrefs(prefs: SharedPreferences): Params {
        fun d(key: String, def: Double): Double =
            prefs.getString(key, def.toString())?.replace(',', '.')?.toDoubleOrNull() ?: def

        // Читаем режим (0 - ACTUAL, 1 - FULL_SHIFT)
        val modeInt = prefs.getInt(AppPrefs.KEY_CALC_MODE, 0)
        val mode = if (modeInt == 1) CalcMode.FULL_SHIFT else CalcMode.ACTUAL

        return Params(
            salary = d("salary", 28060.0),
            shiftsPerMonth = d("shifts_per_month", 21.0),
            ndfl = d("ndfl", 13.0) / 100.0,
            shiftHours = d("shift_hours", 8.0),
            operands = readOperands(prefs),
            calcMode = mode
        )
    }

    fun defaultOperands(): List<Operand> = listOf(
        Operand("Премия", 35.0, 0),
        Operand("Районный коэффициент", 70.0, 1),
        Operand("Северная надбавка", 50.0, 1)
    )

    fun readOperands(prefs: SharedPreferences): List<Operand> {
        val raw = prefs.getString("formula_json", null) ?: return defaultOperands()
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
            defaultOperands()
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

    fun baseName(base: Int): String = when (base) {
        0 -> "Оклад"
        1 -> "Оклад + премия + переработка"
        else -> "Переработка"
    }

    private fun sumOf(p: Params, base: Int): Double =
        p.operands.filter { it.enabled && it.base == base }.sumOf { it.percent / 100.0 }

    fun dayOklad(p: Params): Double =
        if (p.shiftsPerMonth > 0) p.salary / p.shiftsPerMonth else 0.0

    fun okladHour(p: Params): Double =
        if (p.shiftHours > 0) dayOklad(p) / p.shiftHours else 0.0

    fun normHour(p: Params): Double = okladHour(p) * (1 + sumOf(p, 0)) * (1 + sumOf(p, 1))

    fun overHour(p: Params): Double = okladHour(p) * (1 + sumOf(p, 1) + sumOf(p, 2))

    // ============================================================
    // НОВАЯ ЛОГИКА РАСЧЕТА ДНЯ
    // ============================================================
    // hours - сколько отработано
    // isWorkDay - отмечен ли день в календаре как рабочий
    fun dayGross(p: Params, hours: Double, isWorkDay: Boolean = true): Double {
        if (hours <= 0.0) return 0.0 // Если 0 часов, то и платить не за что

        val over = (hours - p.shiftHours).coerceAtLeast(0.0) // Переработка

        // Если выбран режим "Полная смена" И день рабочий, то платим за всю смену
        val inNorm = if (p.calcMode == CalcMode.FULL_SHIFT && isWorkDay) {
            p.shiftHours
        } else {
            minOf(hours, p.shiftHours)
        }

        return inNorm * normHour(p) + over * overHour(p)
    }

    // Расчет недобора по часам (для отображения)
    fun deficitHours(p: Params, hours: Double, isWorkDay: Boolean): Double {
        if (hours <= 0.0) return 0.0
        // Недобор считаем только если день рабочий. В выходной нет нормы - нет недобора.
        return if (isWorkDay) {
            (p.shiftHours - hours).coerceAtLeast(0.0)
        } else {
            0.0
        }
    }

    // Расчет недобора по деньгам (для отображения)
    fun deficitEarnings(p: Params, hours: Double, isWorkDay: Boolean): Double {
        return deficitHours(p, hours, isWorkDay) * normHour(p)
    }

    // ============================================================

    fun monthGross(p: Params): Double =
        p.salary * (1 + sumOf(p, 0)) * (1 + sumOf(p, 1))

    fun net(p: Params, gross: Double): Double = gross * (1 - p.ndfl)
}