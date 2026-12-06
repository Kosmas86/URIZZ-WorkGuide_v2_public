package com.kosmos86.urizzworkguide

import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat


class WorkInfoActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_WORK_ID = "work_id"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeApplier.apply(this)
        setContentView(R.layout.activity_work_info)
        // Отступ под статус-бар, вырез и нижнюю панель жестов.
        // На Android 15+ setDecorFitsSystemWindows игнорируется, применяем отступы вручную
        val content = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.statusBars()
                        or WindowInsetsCompat.Type.displayCutout()
                        or WindowInsetsCompat.Type.navigationBars()
            )
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }



        setTitle("Инструкция")

        val workId = intent.getLongExtra(EXTRA_WORK_ID, -1L)
        val db = DbHelper(this)

        val work = db.getWorkById(workId)
        findViewById<TextView>(R.id.text_work_name).text =
            if (work != null) "${work.code} ${work.name}" else "Работа не найдена"

        val instruction = db.getInstruction(workId)
        findViewById<TextView>(R.id.text_instruction).text =
            if (instruction.isNullOrBlank()) "Инструкция пока не добавлена" else instruction
    }
}

