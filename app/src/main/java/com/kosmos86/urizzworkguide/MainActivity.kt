package com.kosmos86.urizzworkguide

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // Отступ под статус-бар: контент не заезжает под часы и значки
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)


        val nav = findViewById<BottomNavigationView>(R.id.bottom_nav)

        if (savedInstanceState == null) {
            val editDate = intent.getStringExtra("edit_date")
            if (editDate != null) {
                // Редактирование дня из истории: открываем «Внести» на нужной дате
                nav.selectedItemId = R.id.nav_entry
                val fragment = EntryFragment()
                fragment.arguments = Bundle().apply { putString("edit_date", editDate) }
                replaceFragment(fragment)
            } else {
                replaceFragment(HomeFragment())
            }
        }

        nav.setOnItemSelectedListener { item ->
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
