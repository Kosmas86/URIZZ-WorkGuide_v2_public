package com.kosmos86.urizzworkguide

import android.content.Context
import android.os.Bundle
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.kosmos86.urizzworkguide.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        // Тема применяется ДО super.onCreate, иначе AppCompatActivity
        // успевает применить тему из манифеста.
        ThemeApplier.apply(this)
        super.onCreate(savedInstanceState)

        // Инициализация ViewBinding
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Одноразовый пересчёт после миграции 9→10.
        // Флаг needs_recalc в prefs гарантирует, что пересчёт выполнится
        // ровно один раз — при первом запуске после обновления приложения.
        // Дальше метод просто делает return (см. DbHelper.runPendingRecalc).
        //
        // Почему здесь, а не в HomeFragment: пользователь может сразу
        // уйти на вкладку «Работа» или «История» и не заходить на «Главную» —
        // а пересчёт нужен, чтобы цифры в истории совпадали с новым округлением.
        val appPrefs = getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        DbHelper.get(this).runPendingRecalc(appPrefs)

        // Применяем отступы под статус-бар
        ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainer) { v, insets ->
            val top = insets.getInsets(
                WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
            ).top
            v.setPadding(0, top, 0, 0)
            insets
        }

        // Вызываем проверку ФИО (функция находится ниже)
        askForNameIfNeeded()

        if (savedInstanceState == null) {
            val editDate = intent.getStringExtra("edit_date")
            if (editDate != null) {
                binding.bottomNav.selectedItemId = R.id.nav_entry
                val fragment = EntryFragment()
                fragment.arguments = Bundle().apply { putString("edit_date", editDate) }
                replaceFragment(fragment)
            } else {
                replaceFragment(HomeFragment())
            }
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_home -> { replaceFragment(HomeFragment()); true }
                R.id.nav_entry -> { replaceFragment(EntryFragment()); true }
                R.id.nav_history -> { replaceFragment(HistoryFragment()); true }
                R.id.nav_settings -> { replaceFragment(CalcFragment()); true }
                else -> false
            }
        }
    }

    // ==========================================
    // ПЕРВЫЙ ЗАПУСК: ПРЕДЛАГАЕМ ФИО + ТАБЕЛЬНЫЙ НОМЕР
    // ==========================================
    private fun askForNameIfNeeded() {
        val prefs = getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val currentFio = PreferencesHelper.getUserFio(prefs)
        val currentTab = PreferencesHelper.getUserTableNum(prefs)

        // Всё заполнено — не спрашиваем
        if (currentFio != "Сотрудник" && currentFio.isNotBlank() && currentTab.isNotBlank()) return

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(64, 32, 64, 0)
        }
        val fioInput = EditText(this).apply {
            hint = "Иванов Иван Иванович"
            setText(if (currentFio == "Сотрудник") "" else currentFio)
            setPadding(48, 32, 48, 32)
        }
        val tabInput = EditText(this).apply {
            hint = "Табельный номер (можно позже)"
            setText(currentTab)
            setPadding(48, 32, 48, 16)
        }
        container.addView(fioInput)
        container.addView(tabInput)

        AlertDialog.Builder(this)
            .setTitle("Как вас зовут?")
            .setMessage("ФИО и табельный номер попадают в отчёты CSV и Excel. Можно заполнить сейчас или позже — в настройках.")
            .setView(container)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = fioInput.text.toString().trim()
                if (name.isNotEmpty()) PreferencesHelper.setUserFio(prefs, name)
                val tab = tabInput.text.toString().trim()
                if (tab.isNotEmpty()) PreferencesHelper.setUserTableNum(prefs, tab)
            }
            .setNegativeButton("Заполню позже") { _, _ -> }
            .show()
    }

    private fun replaceFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }
}