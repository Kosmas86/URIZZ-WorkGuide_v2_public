package com.kosmos86.urizzworkguide

import android.content.SharedPreferences
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import java.util.Locale

class SettingsFragment : Fragment() {

    companion object {
        const val PREFS_NAME = "workguide_settings"
        const val KEY_SALARY = "salary"
        const val KEY_SHIFTS = "shifts_per_month" // смен в месяце — вместо старых "часов в месяц"
        const val KEY_NDFL = "ndfl"
        const val KEY_SHIFT_HOURS = "shift_hours"
        const val KEY_THEME = "theme" // читает ThemeApplier, спиннер темы — в CalcFragment
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var editSalary: EditText
    private lateinit var editShiftHours: EditText
    private lateinit var editNdfl: EditText
    private lateinit var textRateInfo: TextView

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_settings, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = requireActivity().getSharedPreferences(PREFS_NAME, android.content.Context.MODE_PRIVATE)

        editSalary = view.findViewById(R.id.edit_salary)
        editShiftHours = view.findViewById(R.id.edit_shift_hours)
        editNdfl = view.findViewById(R.id.edit_ndfl)
        textRateInfo = view.findViewById(R.id.text_rate_info)

        editSalary.setText(prefs.getString(KEY_SALARY, "28060"))
        editShiftHours.setText(prefs.getString(KEY_SHIFT_HOURS, "8"))
        editNdfl.setText(prefs.getString(KEY_NDFL, "13"))

        view.findViewById<Button>(R.id.button_save).setOnClickListener { saveSettings() }
        view.findViewById<Button>(R.id.button_add_operand).setOnClickListener { operandDialog(null, -1) }
        view.findViewById<Button>(R.id.button_reset_formula).setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Стандартная формула")
                .setMessage("Вернуть Премия 35% + РК 70% + Северные 50%? Свои операнды будут удалены.")
                .setPositiveButton("Вернуть") { _, _ ->
                    PayCalc.writeOperands(prefs, PayCalc.defaultOperands())
                    refreshOperandList()
                    updateRateCard()
                    notifyParentChanged()
                }
                .setNegativeButton("Отмена", null)
                .show()
        }

        refreshOperandList()
        updateRateCard()
    }

    private fun readDouble(edit: EditText, def: Double): Double =
        edit.text.toString().replace(',', '.').trim().toDoubleOrNull() ?: def

    private fun params(): PayCalc.Params = PayCalc.Params(
        salary = readDouble(editSalary, 28060.0),
        shiftsPerMonth = prefs.getString(KEY_SHIFTS, "21")?.replace(',', '.')?.toDoubleOrNull() ?: 21.0,
        ndfl = readDouble(editNdfl, 13.0) / 100.0,
        shiftHours = readDouble(editShiftHours, 8.0),
        operands = PayCalc.readOperands(prefs)
    )

    // Сводка над календарём пересчитывается, когда настройки встроены в CalcFragment
    private fun notifyParentChanged() {
        (parentFragment as? CalcFragment)?.refreshSummary()
    }

    // Список операндов формулы: строка с названием и кнопкой удаления
    private fun refreshOperandList() {
        val container = view?.findViewById<LinearLayout>(R.id.list_operands) ?: return
        container.removeAllViews()
        val loc = Locale.forLanguageTag("ru")
        val ops = PayCalc.readOperands(prefs)

        ops.forEachIndexed { index, op ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 12, 0, 12)
            }

            val label = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = String.format(
                    loc, "%s — %.0f%% от %s%s",
                    op.name, op.percent, PayCalc.baseName(op.base),
                    if (op.enabled) "" else " (выкл)"
                )
                textSize = 15f
                setTextColor(ContextCompat.getColor(requireContext(), R.color.text_primary))
                setOnClickListener { operandDialog(op, index) }
            }
            row.addView(label)

            val del = Button(requireContext()).apply {
                text = "✕"
                minWidth = 0
                setPadding(24, 0, 24, 0)
                setOnClickListener {
                    AlertDialog.Builder(requireContext())
                        .setTitle("Удалить операнд")
                        .setMessage("Убрать «${op.name}» из формулы?")
                        .setPositiveButton("Удалить") { _, _ ->
                            val current = PayCalc.readOperands(prefs).toMutableList()
                            current.removeAt(index)
                            PayCalc.writeOperands(prefs, current)
                            refreshOperandList()
                            updateRateCard()
                            notifyParentChanged()
                        }
                        .setNegativeButton("Отмена", null)
                        .show()
                }
            }
            row.addView(del)

            container.addView(row)
        }
    }

    // Диалог создания/редактирования операнда: название, процент, база, включён
    private fun operandDialog(existing: Operand?, index: Int) {
        val ctx = requireContext()
        val pad = (16 * resources.displayMetrics.density).toInt()

        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
        }

        fun addLabel(text: String) {
            box.addView(TextView(ctx).apply { this.text = text })
        }

        addLabel("Название")
        val editName = EditText(ctx).apply { setText(existing?.name ?: "") }
        box.addView(editName)

        addLabel("Процент, %")
        val editPercent = EditText(ctx).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                    android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (existing != null) existing.percent.toString() else "")
        }
        box.addView(editPercent)

        addLabel("База расчёта")
        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(
                ctx, R.layout.item_spinner,
                listOf(0, 1, 2).map { PayCalc.baseName(it) }
            ).apply {
                setDropDownViewResource(R.layout.item_spinner_dropdown)
            }
            setSelection(existing?.base ?: 0)
            box.addView(
                this,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
            )
        }

        val checkEnabled = CheckBox(ctx).apply {
            text = "Включён в расчёт"
            isChecked = existing?.enabled ?: true
            box.addView(
                this,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = pad / 2 }
            )
        }

        AlertDialog.Builder(ctx)
            .setTitle(if (existing == null) "Новый операнд" else "Изменить операнд")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = editName.text.toString().trim()
                val percent = editPercent.text.toString().replace(',', '.').trim().toDoubleOrNull()
                if (name.isEmpty() || percent == null) {
                    Toast.makeText(ctx, "Заполните название и процент", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val current = PayCalc.readOperands(prefs).toMutableList()
                val updated = Operand(name, percent, spinner.selectedItemPosition, checkEnabled.isChecked)
                if (index >= 0) current[index] = updated else current.add(updated)
                PayCalc.writeOperands(prefs, current)
                refreshOperandList()
                updateRateCard()
                notifyParentChanged()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // Карточка расчёта: все ставки и месяц целиком
    private fun updateRateCard() {
        val loc = Locale.forLanguageTag("ru")
        val p = params()
        val monthGross = PayCalc.monthGross(p)
        val info = StringBuilder()
        info.append("РАСЧЁТ\n")
        p.operands.filter { it.enabled }.forEach { op ->
            info.append(String.format(loc, "%s: %.0f%% от %s\n", op.name, op.percent, PayCalc.baseName(op.base)))
        }
        info.append(String.format(loc, "Оклад за смену: %,.2f ₽\n", PayCalc.dayOklad(p)))
        info.append(String.format(loc, "Час оклада: %,.2f ₽/ч\n", PayCalc.okladHour(p)))
        info.append(String.format(loc, "Час нормы (с премией и надбавками): %,.2f ₽/ч\n", PayCalc.normHour(p)))
        info.append(String.format(loc, "Час переработки (без премии): %,.2f ₽/ч\n", PayCalc.overHour(p)))
        info.append(String.format(loc, "Месяц без отклонений: %,.0f ₽ начислено", monthGross))
        textRateInfo.text = info.toString()
    }

    private fun saveSettings() {
        prefs.edit()
            .putString(KEY_SALARY, editSalary.text.toString().trim())
            .putString(KEY_SHIFT_HOURS, editShiftHours.text.toString().trim())
            .putString(KEY_NDFL, editNdfl.text.toString().trim())
            .apply()
        updateRateCard()
        notifyParentChanged()
        Toast.makeText(requireContext(), "Настройки сохранены", Toast.LENGTH_SHORT).show()
    }
}
