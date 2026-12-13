package com.kosmos86.urizzworkguide

import android.content.Context
import android.os.Bundle
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.kosmos86.urizzworkguide.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeApplier.apply(this)

        // Инициализация ViewBinding
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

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
    // ФУНКЦИЯ ВЫНЕСЕНА НА УРОВЕНЬ КЛАССА (ВНЕ onCreate)
    // ==========================================
    private fun askForNameIfNeeded() {
        val prefs = getSharedPreferences(AppPrefs.PREFS_NAME, Context.MODE_PRIVATE)
        val currentFio = PreferencesHelper.getUserFio(prefs)

        // Если ФИО не введено (или стоит заглушка), показываем диалог
        if (currentFio == "Сотрудник" || currentFio.isBlank()) {
            val input = EditText(this).apply {
                hint = "Иванов Иван Иванович"
                setPadding(48, 32, 48, 32)
            }

            AlertDialog.Builder(this)
                .setTitle("Как вас зовут?")
                .setMessage("ФИО нужно для отчётов в Excel и CSV")
                .setView(input)
                .setCancelable(false) // Блокируем кнопку "Назад", пока не введут
                .setPositiveButton("Сохранить") { _, _ ->
                    val name = input.text.toString().trim()
                    if (name.isNotEmpty()) {
                        PreferencesHelper.setUserFio(prefs, name)
                    }
                }
                .show()
        }
    }

    private fun replaceFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }
}