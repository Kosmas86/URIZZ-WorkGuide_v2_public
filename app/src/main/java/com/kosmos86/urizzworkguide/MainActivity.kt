package com.kosmos86.urizzworkguide

import android.os.Bundle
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

        // Отступ под статус-бар и вырез. На Android 15+ система игнорирует
        // setDecorFitsSystemWindows, поэтому применяем отступы вручную
        ViewCompat.setOnApplyWindowInsetsListener(binding.fragmentContainer) { v, insets ->
            val top = insets.getInsets(
                WindowInsetsCompat.Type.statusBars()
                        or WindowInsetsCompat.Type.displayCutout()
            ).top
            v.setPadding(0, top, 0, 0)
            insets
        }

        if (savedInstanceState == null) {
            val editDate = intent.getStringExtra("edit_date")
            if (editDate != null) {
                // Редактирование дня из истории: открываем «Внести» на нужной дате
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

    private fun replaceFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()
    }
}