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
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate



class SettingsFragment : Fragment() {

    companion object {
        const val PREFS_NAME = "workguide_settings"
        const val KEY_SALARY = "salary"
        const val KEY_SHIFTS = "shifts_per_month" // смен в месяце — вместо старых "часов в месяц"
        const val KEY_NDFL = "ndfl"
        const val KEY_SHIFT_HOURS = "shift_hours"
        const val KEY_THEME = "theme"

    }

    private lateinit var prefs: SharedPreferences
    private lateinit var editSalary: EditText

    private lateinit var editShiftHours: EditText
    private lateinit var editNdfl: EditText
    private lateinit var textRateInfo: TextView
    private val pickBackup =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) importBackup(uri)
        }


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
        // Выбор темы: как в системе / светлая / тёмная.
        // Пересоздаём активити, чтобы палитра применилась сразу
        val spinnerTheme = view.findViewById<Spinner>(R.id.spinner_theme)
        spinnerTheme.adapter = ArrayAdapter(
            requireContext(), R.layout.item_spinner,
            listOf("Как в системе", "Светлая", "Тёмная")
        ).apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
        spinnerTheme.setSelection(
            when (prefs.getString(KEY_THEME, "system")) {
                "light" -> 1
                "dark" -> 2
                else -> 0
            }
        )
        spinnerTheme.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, v: View?, pos: Int, id: Long
                ) {
                    val value = when (pos) { 1 -> "light"; 2 -> "dark"; else -> "system" }
                    if (value != prefs.getString(KEY_THEME, "system")) {
                        prefs.edit().putString(KEY_THEME, value).apply()
                        AppCompatDelegate.setDefaultNightMode(
                            when (value) {
                                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                            }
                        )
                        requireActivity().recreate()
                    }
                }
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }

        editSalary.setText(prefs.getString(KEY_SALARY, "28060"))
        editShiftHours.setText(prefs.getString(KEY_SHIFT_HOURS, "8"))
        editNdfl.setText(prefs.getString(KEY_NDFL, "13"))

        view.findViewById<Button>(R.id.button_save).setOnClickListener { saveSettings() }
        view.findViewById<Button>(R.id.button_backup).setOnClickListener { exportBackup() }
        view.findViewById<Button>(R.id.button_restore).setOnClickListener { pickBackup.launch("*/*") }
        view.findViewById<Button>(R.id.button_add_operand).setOnClickListener { operandDialog(null, -1) }
        view.findViewById<Button>(R.id.button_reset_formula).setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Стандартная формула")
                .setMessage("Вернуть Премия 35% + РК 70% + Северные 50%? Свои операнды будут удалены.")
                .setPositiveButton("Вернуть") { _, _ ->
                    PayCalc.writeOperands(prefs, PayCalc.defaultOperands())
                    refreshOperandList()
                    updateRateCard()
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

        addLabel("От чего считается")
        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(
                ctx,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "Оклад (премии, доплаты от оклада)",
                    "Оклад + премия + переработка (РК, северные)",
                    "Переработка (доплаты за переработку)"
                )
            )
            setSelection(existing?.base ?: 0)
        }
        box.addView(spinner)

        val checkEnabled = CheckBox(ctx).apply {
            text = "Включён в расчёт"
            isChecked = existing?.enabled ?: true
        }
        box.addView(checkEnabled)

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
        info.append(String.format(loc, ", на руки %,.0f ₽", PayCalc.net(p, monthGross)))
        textRateInfo.text = info.toString()
    }

    private fun saveSettings() {
        prefs.edit()
            .putString(KEY_SALARY, editSalary.text.toString().trim())
            .putString(KEY_SHIFT_HOURS, editShiftHours.text.toString().trim())
            .putString(KEY_NDFL, editNdfl.text.toString().trim())
            .apply()
        updateRateCard()
        Toast.makeText(requireContext(), "Настройки сохранены", Toast.LENGTH_SHORT).show()
    }



    private fun exportBackup() {
        val db = DbHelper(requireContext())
        val root = org.json.JSONObject()
        root.put("app", "URIZZ WorkGuide")
        root.put("version", 4)
        root.put("created", SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date()))

        val settings = org.json.JSONObject()
        settings.put("salary", prefs.getString(KEY_SALARY, "28060") ?: "28060")
        settings.put("shifts_per_month", prefs.getString(KEY_SHIFTS, "21") ?: "21")
        settings.put("ndfl", prefs.getString(KEY_NDFL, "13") ?: "13")
        settings.put("shift_hours", prefs.getString(KEY_SHIFT_HOURS, "8") ?: "8")
        root.put("settings", settings)

        val formula = org.json.JSONArray()
        PayCalc.readOperands(prefs).forEach { op ->
            val o = org.json.JSONObject()
            o.put("name", op.name)
            o.put("percent", op.percent)
            o.put("base", op.base)
            o.put("enabled", op.enabled)
            formula.put(o)
        }
        root.put("formula", formula)

        val worksArray = org.json.JSONArray()
        db.getAllWorks().forEach { work ->
            val w = org.json.JSONObject()
            w.put("code", work.code)
            w.put("name", work.name)
            w.put("hours", work.hours)
            w.put("is_favorite", work.isFavorite)
            w.put("sort_order", work.sortOrder)
            w.put("instruction", db.getInstruction(work.id) ?: "")
            worksArray.put(w)
        }
        root.put("works", worksArray)

        val daysArray = org.json.JSONArray()
        db.getAllDays().forEach { day ->
            val d = org.json.JSONObject()
            d.put("date", day.date)
            d.put("note", day.note)
            d.put("total_hours", day.totalHours)
            d.put("earnings", day.earnings)
            d.put("overtime_hours", day.overtimeHours)
            val lines = org.json.JSONArray()
            db.getDayWorks(day.id).forEach { line ->
                val l = org.json.JSONObject()
                l.put("code", line.work.code)
                l.put("qty", line.qty)
                l.put("comment", line.comment)
                lines.put(l)
            }
            d.put("works", lines)
            daysArray.put(d)
        }
        root.put("days", daysArray)

        val calendarArray = org.json.JSONArray()
        db.getAllCalendarDays().forEach { (date, isWork) ->
            val c = org.json.JSONObject()
            c.put("date", date)
            c.put("is_work", isWork)
            calendarArray.put(c)
        }
        root.put("calendar", calendarArray)


        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val fileName = "urizz_backup_$stamp.json"
        try {
            val savedTo: String = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                }
                val uri = requireContext().contentResolver
                    .insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("Не удалось создать файл")
                requireContext().contentResolver.openOutputStream(uri)!!.use { out ->
                    out.write(root.toString(2).toByteArray(Charsets.UTF_8))
                }
                "папка «Загрузки»"
            } else {
                val dir = requireContext().getExternalFilesDir(null)!!
                java.io.File(dir, fileName).writeText(root.toString(2), Charsets.UTF_8)
                dir.absolutePath
            }
            Toast.makeText(requireContext(), "Копия $fileName сохранена в $savedTo", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка экспорта: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun importBackup(uri: Uri) {
        try {
            val text = requireContext().contentResolver
                .openInputStream(uri)!!.bufferedReader().use { it.readText() }
            val root = org.json.JSONObject(text)
            if (root.optString("app") != "URIZZ WorkGuide") {
                Toast.makeText(requireContext(), "Это не файл бэкапа URIZZ", Toast.LENGTH_LONG).show()
                return
            }
            val daysCount = root.optJSONArray("days")?.length() ?: 0
            AlertDialog.Builder(requireContext())
                .setTitle("Восстановление")
                .setMessage(
                    "Бэкап от ${root.optString("created")}, дней в файле: $daysCount.\n\n" +
                            "Дни с совпадающими датами будут перезаписаны. Продолжить?"
                )
                .setPositiveButton("Восстановить") { _, _ -> applyRestore(root) }
                .setNegativeButton("Отмена", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Не удалось прочитать файл: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun applyRestore(root: org.json.JSONObject) {
        val db = DbHelper(requireContext())
        try {

            // 1. Настройки
            root.optJSONObject("settings")?.let { s ->
                prefs.edit()
                    .putString(KEY_SALARY, s.optString("salary", "28060"))
                    .putString(KEY_SHIFTS, s.optString("shifts_per_month", "21"))
                    .putString(KEY_NDFL, s.optString("ndfl", "13"))
                    .putString(KEY_SHIFT_HOURS, s.optString("shift_hours", "8"))
                    .apply()
            }

            // 2. Формула
            root.optJSONArray("formula")?.let { arr ->
                val ops = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    Operand(
                        name = o.optString("name", "Операнд"),
                        percent = o.optDouble("percent", 0.0),
                        base = o.optInt("base", 0),
                        enabled = o.optBoolean("enabled", true)
                    )
                }
                if (ops.isNotEmpty()) PayCalc.writeOperands(prefs, ops)
            }

            // 3. Работы (по коду: обновить или создать)
            root.optJSONArray("works")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val w = arr.getJSONObject(i)
                    val code = w.optString("code")
                    if (code.isNotBlank()) {
                        db.upsertWorkByCode(
                            code = code,
                            name = w.optString("name"),
                            hours = w.optDouble("hours", 0.0),
                            isFavorite = w.optBoolean("is_favorite", false),
                            sortOrder = w.optInt("sort_order", 0),
                            instruction = w.optString("instruction", "")
                        )
                    }
                }
            }

            // 4. Дни с работами и комментариями
            root.optJSONArray("days")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val d = arr.getJSONObject(i)
                    val date = d.optString("date")
                    if (date.isBlank()) continue

                    val quantities = mutableMapOf<Long, Double>()
                    val comments = mutableMapOf<Long, String>()
                    d.optJSONArray("works")?.let { lines ->
                        for (j in 0 until lines.length()) {
                            val l = lines.getJSONObject(j)
                            val workId = db.workIdByCode(l.optString("code")) ?: continue
                            quantities[workId] = l.optDouble("qty", 0.0)
                            val c = l.optString("comment", "")
                            if (c.isNotBlank()) comments[workId] = c
                        }
                    }

                    db.saveDay(
                        date = date,
                        status = "",
                        note = d.optString("note", ""),
                        quantities = quantities,
                        comments = comments,
                        totalHours = d.optDouble("total_hours", 0.0),
                        earnings = d.optDouble("earnings", 0.0),
                        overtimeHours = d.optDouble("overtime_hours", 0.0)
                    )
                }
            }

            // 5. Календарь
            root.optJSONArray("calendar")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val c = arr.getJSONObject(i)
                    val date = c.optString("date")
                    if (date.isNotBlank()) db.setWorkDay(date, c.optBoolean("is_work", false))
                }
            }

            // 6. Обновить экран
            editSalary.setText(prefs.getString(KEY_SALARY, "28060"))
            editShiftHours.setText(prefs.getString(KEY_SHIFT_HOURS, "8"))
            editNdfl.setText(prefs.getString(KEY_NDFL, "13"))
            refreshOperandList()
            updateRateCard()

            Toast.makeText(requireContext(), "Восстановление завершено", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(requireContext(), "Ошибка восстановления: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

}
