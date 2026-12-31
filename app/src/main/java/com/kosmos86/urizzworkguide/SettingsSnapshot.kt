package com.kosmos86.urizzworkguide

// Снимок настроек, действовавших на конкретную дату (таблица settings_history).
// Настройки меняются только текущей датой и применяются к текущим и будущим дням,
// поэтому каждый день считается по последнему снимку с from_date <= его дата.
data class SettingsSnapshot(
    val fromDate: String,                  // дата начала действия настроек (ISO: 2026-12-31)
    val salary: Double,                    // оклад за смену
    val shiftsPerMonth: Double,            // смен в месяце (из календаря месяца дня)
    val ndfl: Double,                      // ставка НДФЛ
    val shiftHours: Double,                // нормальная продолжительность смены, ч
    val operands: List<Operand>            // операнды формулы на эту дату
)
