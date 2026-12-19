package com.kosmos86.urizzworkguide

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.kosmos86.urizzworkguide.databinding.ActivityWorkInfoBinding

class WorkInfoActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_WORK_ID = "work_id"
    }

    private lateinit var binding: ActivityWorkInfoBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeApplier.apply(this)

        binding = ActivityWorkInfoBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Отступ под статус-бар, вырез и нижнюю панель жестов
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
        val db = DbHelper.get(this)

        val work = db.getWorkById(workId)
        binding.textWorkName.text =
            if (work != null) "${work.code} ${work.name}" else "Работа не найдена"

        val instruction = db.getInstruction(workId)
        binding.textInstruction.text =
            if (instruction.isNullOrBlank()) "Инструкция пока не добавлена" else instruction
    }
}