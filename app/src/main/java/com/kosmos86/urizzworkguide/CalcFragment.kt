package com.kosmos86.urizzworkguide

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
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
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import com.google.android.material.color.MaterialColors
import com.kosmos86.urizzworkguide.databinding.FragmentCalcSettingsBinding
import kotlinx.coroutines.launch
import java.util.Locale
import com.google.android.material.R as MaterialR
import androidx.appcompat.R as AppCompatR
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
class CalcFragment : Fragment() {

    private var _binding: FragmentCalcSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var prefs: SharedPreferences
    private lateinit var calendarAdapter: CalendarAdapter

    private val viewModel: CalcViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentCalcSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }
    private var lastState: CalcUiState? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        prefs = requireActivity().getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)

        // Сетка календаря: тап по дню решает только фрагмент (диалог — это UI),
        // а запись в базу просит у ViewModel
        calendarAdapter = CalendarAdapter { date, state ->
            val key = date.toString()

            if (state == 1) {
                viewModel.dayHasEntries(key) { has ->
                    val ctx = context ?: return@dayHasEntries
                    if (has) {
                        AlertDialog.Builder(ctx)
                            .setTitle("В дне есть работы")
                            .setMessage("Отметить день больничным/отпуском? Внесённые работы будут удалены, и день не будет считаться сменой.")
                            .setPositiveButton("Удалить и отметить") { _, _ -> viewModel.applyDayMark(key, state) }
                            .setNegativeButton("Отмена", null)
                            .show()
                    } else {
                        viewModel.applyDayMark(key, state)
                    }
                }
            } else {
                viewModel.applyDayMark(key, state)
            }
        }

        binding.calendarGrid.layoutManager = GridLayoutManager(requireContext(), 7)
        binding.calendarGrid.adapter = calendarAdapter

        binding.editSalary.setText(PreferencesHelper.getSalaryString(prefs))
        binding.editShiftHours.setText(PreferencesHelper.getShiftHoursString(prefs))
        binding.editNdfl.setText(PreferencesHelper.getNdflString(prefs))
        binding.switchShowNet.isChecked = PreferencesHelper.isShowNet(prefs)
        binding.switchShowNet.setOnCheckedChangeListener { _, checked ->
            PreferencesHelper.setShowNet(prefs, checked)
            viewModel.rebuild()
        }



        binding.editFio.setText(PreferencesHelper.getUserFio(prefs))
        binding.editTabNum.setText(PreferencesHelper.getUserTableNum(prefs))

        binding.btnPrevMonth.setOnClickListener { viewModel.shiftMonth(-1) }
        binding.btnNextMonth.setOnClickListener { viewModel.shiftMonth(1) }
        binding.btnFill.setOnClickListener { viewModel.fillMonth() }
        binding.btnClearMonth.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Сбросить месяц")
                .setMessage("${binding.textMonth.text}: все дни будут отмечены нерабочими. Продолжить?")
                .setPositiveButton("Сбросить") { _, _ -> viewModel.clearMonth() }
                .setNegativeButton("Отмена", null)
                .show()
        }

        binding.buttonAutofillYear.setOnClickListener { viewModel.autoFillYear() }

        binding.buttonSave.setOnClickListener {
            viewModel.saveSettings(
                salary = binding.editSalary.text.toString().trim(),
                hours = binding.editShiftHours.text.toString().trim(),
                ndfl = binding.editNdfl.text.toString().trim(),
                fio = binding.editFio.text.toString().trim(),
                tabNum = binding.editTabNum.text.toString().trim()
            ) {
                Toast.makeText(requireContext(), "Настройки сохранены", Toast.LENGTH_SHORT).show()
            }
        }

        binding.buttonAddOperand.setOnClickListener { operandDialog(null, -1) }
        binding.buttonResetFormula.setOnClickListener {
            AlertDialog.Builder(requireContext())
                .setTitle("Стандартная формула")
                .setMessage("Вернуть Премия 35% + РК 70% + Северные 50%?")
                .setPositiveButton("Вернуть") { _, _ -> viewModel.resetFormula() }
                .setNegativeButton("Отмена", null).show()
        }

        setupThemeSwitch()
        setupPaletteButtons()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { st ->
                    lastState = st
                    renderState(st)
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    // ---- Отрисовка состояния: никаких запросов к базе ----
    private fun renderState(st: CalcUiState) {
        binding.textMonth.text = st.monthTitle
        calendarAdapter.submitList(st.cells)
        binding.textShifts.text = st.textShifts
        binding.textRates.text = st.textRates
        binding.textRateInfo.text = st.rateInfo
        binding.textMonthTotal.text = styledMonthTotal(st.textMonthTotal, st.showNet)

        renderOperands(st.operands)
    }

    private fun getThemeColor(attrId: Int): Int = MaterialColors.getColor(requireView(), attrId, 0)

    private fun styledMonthTotal(full: String, showNet: Boolean): CharSequence {
        val sb = SpannableStringBuilder(full)
        val color = getThemeColor(AppCompatR.attr.colorPrimary)
        val netStart = full.indexOf("на руки")
        if (netStart >= 0) {
            val from: Int
            val to: Int
            if (!showNet) {
                from = 0; to = netStart
            } else {
                from = netStart; to = full.length
            }
            sb.setSpan(ForegroundColorSpan(color), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), from, to, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return sb
    }


    private fun renderOperands(ops: List<Operand>) {
        binding.listOperands.removeAllViews()
        val loc = Locale.forLanguageTag("ru")
        val textColor = getThemeColor(MaterialR.attr.colorOnSurface)

        ops.forEachIndexed { index, op ->
            val row = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, 12, 0, 12)
            }
            val label = TextView(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = String.format(loc, "%s — %.0f%% от %s%s", op.name, op.percent, PayCalc.baseName(op.base), if (op.enabled) "" else " (выкл)")
                textSize = 15f; setTextColor(textColor); setOnClickListener { operandDialog(op, index) }
            }
            row.addView(label)
            val del = Button(requireContext()).apply {
                text = "✕"; minWidth = 0; setPadding(24, 0, 24, 0)
                setOnClickListener {
                    AlertDialog.Builder(requireContext())
                        .setTitle("Удалить операнд")
                        .setMessage("Убрать «${op.name}» из формулы?")
                        .setPositiveButton("Удалить") { _, _ -> viewModel.removeOperandAt(index) }
                        .setNegativeButton("Отмена", null).show()
                }
            }
            row.addView(del); binding.listOperands.addView(row)
        }
    }

    private fun operandDialog(existing: Operand?, index: Int) {
        val ctx = requireContext()
        val pad = (16 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad / 2, pad, 0) }
        fun addLabel(text: String) { box.addView(TextView(ctx).apply { this.text = text }) }

        addLabel("Название")
        val editName = EditText(ctx).apply { setText(existing?.name ?: "") }
        box.addView(editName)

        addLabel("Процент, %")
        val editPercent = EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(if (existing != null) existing.percent.toString() else "")
        }
        box.addView(editPercent)

        addLabel("База расчёта")
        val spinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, R.layout.item_spinner, listOf(0, 1, 2).map { PayCalc.baseName(it) })
                .apply { setDropDownViewResource(R.layout.item_spinner_dropdown) }
            setSelection(existing?.base ?: 0)
            box.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 })
        }

        val checkEnabled = CheckBox(ctx).apply {
            text = "Включён в расчёт"; isChecked = existing?.enabled ?: true
            box.addView(this, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = pad / 2 })
        }

        AlertDialog.Builder(ctx).setTitle(if (existing == null) "Новый операнд" else "Изменить операнд").setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = editName.text.toString().trim()
                val percent = editPercent.text.toString().replace(',', '.').trim().toDoubleOrNull()
                if (name.isEmpty() || percent == null) {
                    Toast.makeText(ctx, "Заполните название и процент", Toast.LENGTH_SHORT).show(); return@setPositiveButton
                }
                val updated = Operand(name, percent, spinner.selectedItemPosition, checkEnabled.isChecked)
                viewModel.saveOperand(updated, index)
            }.setNegativeButton("Отмена", null).show()
    }

    // ==========================================
    // ТЕМА: две плитки «Светлая / Тёмная» + палитра (свотчи)
    // ==========================================

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    /** Рипл поверх кастомного фона. */
    private fun ripple(): Drawable? {
        val tv = TypedValue()
        requireContext().theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
        return ContextCompat.getDrawable(requireContext(), tv.resourceId)
    }

    /** Плитка с фирменной тенью-подложкой: нижний слой смещён вниз-вправо на 4dp. */
    private fun offsetShadowBackground(fill: Int, stroke: Int?): Drawable {
        val r = dp(26).toFloat()
        val shadow = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(getThemeColor(R.attr.shadowColor))
        }
        val top = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = r
            setColor(fill)
            if (stroke != null) setStroke(dp(1), stroke)
        }
        return LayerDrawable(arrayOf(shadow, top)).apply {
            setLayerInset(0, dp(2), dp(4), 0, 0)   // тень: сдвинута вниз-вправо
            setLayerInset(1, 0, 0, dp(2), dp(4))   // лицо кнопки
        }
    }

    private fun setupThemeSwitch() {
        val light = binding.segmentLight
        val dark = binding.segmentDark

        val darkMode = ThemeApplier.isDarkMode(requireContext())
        val onSurface = getThemeColor(MaterialR.attr.colorOnSurface)
        val textSecondary = getThemeColor(R.attr.textSecondary)
        val selectedBg = ContextCompat.getDrawable(requireContext(), R.drawable.bg_segment_selected)

        fun paint(isSelected: Boolean, v: TextView) {
            v.background = if (isSelected) selectedBg?.constantState?.newDrawable()?.mutate() else null
            v.setTextColor(if (isSelected) onSurface else textSecondary)
        }

        paint(!darkMode, light)
        paint(darkMode, dark)

        light.setOnClickListener {
            if (ThemeApplier.isDarkMode(requireContext())) {
                ThemeApplier.setDarkMode(requireActivity(), false)
            }
        }
        dark.setOnClickListener {
            if (!ThemeApplier.isDarkMode(requireContext())) {
                ThemeApplier.setDarkMode(requireActivity(), true)
            }
        }
    }


    /** Свотч из 4 секторов с рамкой: база + три слоя-квартала + прозрачный контур сверху. */
    private fun quadrantSwatch(colors: IntArray, selected: Boolean, radius: Float, sizePx: Int): Drawable {
        val half = sizePx / 2
        val borderColor = getThemeColor(if (selected) R.attr.starGold else R.attr.cardStroke)
        val borderW = if (selected) dp(3) else dp(1)

        fun layer(color: Int, l: Int, t: Int, r: Int, b: Int,
                  tl: Float, tr: Float, br: Float, bl: Float) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadii = floatArrayOf(tl, tl, tr, tr, br, br, bl, bl)
            setColor(color)
        }

        val outline = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(Color.TRANSPARENT)
            setStroke(borderW, borderColor)
        }

        return LayerDrawable(arrayOf(
            layer(colors[2], 0, 0, 0, 0, radius, radius, radius, radius),  // база — правый-нижний тон
            layer(colors[0], 0, 0, half, half, radius, 0f, 0f, 0f),        // левый-верхний
            layer(colors[3], half, 0, 0, half, 0f, radius, 0f, 0f),        // правый-верхний (акцент)
            layer(colors[1], 0, half, half, 0, 0f, 0f, 0f, radius),        // левый-нижний
            outline                                                        // рамка поверх секторов
        ))
    }

    private fun setupPaletteButtons() {
        val container = binding.paletteContainer
        container.removeAllViews()

        val size = dp(56)
        val radius = dp(18).toFloat()
        val dotSize = dp(8)
        val dotTopMargin = dp(8)
        val selectionColor = getThemeColor(R.attr.cardStroke)

        val dark = ThemeApplier.isDarkMode(requireContext())
        val palettes = AppPalette.listFor(dark)
        val current = ThemeApplier.getPalette(requireContext())

        palettes.forEach { palette ->
            val colors = ThemeApplier.swatchColors(requireContext(), palette)
            val isSelected = palette == current

            val column = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                )
            }

            // Плитка свотча: тень-подложка снизу + цветное лицо с рамкой сверху
            val swatchBg = LayerDrawable(arrayOf(
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = radius
                    setColor(getThemeColor(R.attr.shadowColor))
                },
                GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = radius
                    setColor(colors[3])
                    if (isSelected) {
                        setStroke(dp(3), selectionColor)
                    } else {
                        setStroke(dp(1), selectionColor)
                    }
                }
            )).apply {
                setLayerInset(0, dp(2), dp(4), 0, 0)   // тень: сдвинута вниз-вправо
                setLayerInset(1, 0, 0, dp(2), dp(4))   // лицо плитки
            }

            val swatch = android.view.View(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(size, size)
                background = swatchBg
                setOnClickListener {
                    if (!isSelected) ThemeApplier.setPalette(requireActivity(), palette)
                }
            }
            column.addView(swatch)

            val dot = android.view.View(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(dotSize, dotSize).apply {
                    topMargin = dotTopMargin
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (isSelected) {
                        setColor(selectionColor)
                    } else {
                        setColor(Color.TRANSPARENT)
                        setStroke(dp(2), getThemeColor(R.attr.cardStroke))
                    }
                }
            }
            column.addView(dot)

            container.addView(column)
        }
    }

}

