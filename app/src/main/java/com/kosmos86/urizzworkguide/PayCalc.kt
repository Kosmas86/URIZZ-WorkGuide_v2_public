package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

// Операнд формулы — одно слагаемое заработка.
// base: 0 — процент от оклада (премии), 1 — от (оклад+премия+переработка) — РК/северные,
// 2 — от суммы переработки (доплаты за переработку).
data class Operand(
    val name: String,
    val percent: Double, // 35.0 = 35%
    val base: Int,
    val enabled: Boolean = true
)

object PayCalc {

    data class Params(
        val salary: Double,         // оклад, ₽ (28060)
        val shiftsPerMonth: Double, // рабочих смен в месяце по графику (21)
        val ndfl: Double,           // НДФЛ долей (0.13)
        val shiftHours: Double,     // норма смены, ч (8)
        val operands: List<Operand>
    )

    // Параметры конкретного месяца: смены берём из календаря,
    // если месяц не заполнялся — запасное значение из настроек
    fun paramsFor(db: DbHelper, prefs: SharedPreferences, year: Int, month: Int): Params {
        val base = fromPrefs(prefs)
        val shifts = db.workDaysInMonth(year, month)
        return if (shifts > 0) base.copy(shiftsPerMonth = shifts.toDouble()) else base
    }


    fun fromPrefs(prefs: SharedPreferences): Params {
        fun d(key: String, def: Double): Double =
            prefs.getString(key, def.toString())?.replace(',', '.')?.toDoubleOrNull() ?: def
        return Params(
            salary = d("salary", 28060.0),
            shiftsPerMonth = d("shifts_per_month", 21.0),
            ndfl = d("ndfl", 13.0) / 100.0,
            shiftHours = d("shift_hours", 8.0),
            operands = readOperands(prefs)
        )
    }

    // Стандартная формула: премия 35% от оклада, РК 70% и северные 50% от полной базы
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

    // Сумма процентов включённых операндов одной базы (0.35, 1.2 и т. п.)
    private fun sumOf(p: Params, base: Int): Double =
        p.operands.filter { it.enabled && it.base == base }.sumOf { it.percent / 100.0 }

    // Оклад за одну смену: 28060 / 21 = 1336,19 ₽
    fun dayOklad(p: Params): Double =
        if (p.shiftsPerMonth > 0) p.salary / p.shiftsPerMonth else 0.0

    // Час оклада (без премии): 1336,19 / 8 = 167,02 ₽/ч
    fun okladHour(p: Params): Double =
        if (p.shiftHours > 0) dayOklad(p) / p.shiftHours else 0.0

    // Час в пределах смены: оклад + премия + РК/северные = 167,02×1,35×2,2 = 496,14 ₽/ч
    fun normHour(p: Params): Double = okladHour(p) * (1 + sumOf(p, 0)) * (1 + sumOf(p, 1))

    // Час переработки: оклад БЕЗ премии, но в базе РК/северных = 167,02×1,2 = 367,44 ₽/ч
    fun overHour(p: Params): Double = okladHour(p) * (1 + sumOf(p, 1) + sumOf(p, 2))

    // Начислено за день: нормальные часы по normHour, сверх смены — по overHour
    fun dayGross(p: Params, hours: Double): Double {
        val inNorm = minOf(hours, p.shiftHours)
        val over = (hours - p.shiftHours).coerceAtLeast(0.0)
        return inNorm * normHour(p) + over * overHour(p)
    }

    // Полный месяц без отклонений: 2,2 × 1,35 × оклад = 83 338 ₽
    fun monthGross(p: Params): Double =
        p.salary * (1 + sumOf(p, 0)) * (1 + sumOf(p, 1))

    // На руки после НДФЛ
    fun net(p: Params, gross: Double): Double = gross * (1 - p.ndfl)
}
