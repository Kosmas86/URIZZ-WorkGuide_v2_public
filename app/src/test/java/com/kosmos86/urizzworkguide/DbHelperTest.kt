package com.kosmos86.urizzworkguide

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Тесты базы данных на Robolectric: база создаётся заново на каждый тест
 * и проходит тот же путь onCreate, что и в приложении.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DbHelperTest {

    private lateinit var db: DbHelper

    @Before
    fun setUp() {
        db = DbHelper(ApplicationProvider.getApplicationContext())
    }

    // ---------- Вспомогательные ----------

    private fun uniqueCode(prefix: String): String = "$prefix.${System.nanoTime()}"

    private fun makeWork(code: String, hours: Double = 4.0, instruction: String = ""): Long =
        db.upsertWorkByCode(code, "Работа $code", hours, false, 0, instruction)

    private fun createDay(
        date: String,
        workId: Long? = null,
        qty: Double = 1.0,
        comment: String = ""
    ) {
        db.saveDay(
            date = date,
            status = "",
            note = "",
            quantities = if (workId != null) mapOf(workId to qty) else emptyMap(),
            comments = if (workId != null && comment.isNotBlank()) mapOf(workId to comment) else emptyMap(),
            totalHours = 8.0,
            earnings = 500.0,
            overtimeHours = 0.0
        )
    }

    // ---------- Работы: CRUD ----------

    @Test
    fun upsertWork_insert_then_update() {
        val code = uniqueCode("T")
        val id = makeWork(code, hours = 4.5, instruction = "Первая версия")
        assertEquals(id, db.workIdByCode(code))

        // Обновление по тому же коду не должно создавать дубликат
        val id2 = db.upsertWorkByCode(code, "Новое имя", 6.0, true, 5, "Новая инструкция")
        assertEquals(id, id2)
        assertEquals(1, db.getAllWorks().count { it.code == code })

        val work = db.getWorkById(id)!!
        assertEquals("Новое имя", work.name)
        assertEquals(6.0, work.hours, 0.001)
        assertTrue(work.isFavorite)
        assertEquals("Новая инструкция", work.instruction)
    }

    @Test
    fun upsertWork_emptyInstruction_overwrites_old() {
        // Регрессия: раньше пустая инструкция не записывалась в базу,
        // и после очистки в редакторе возвращалось старое значение
        val code = uniqueCode("T")
        val id = makeWork(code, instruction = "Была инструкция")

        db.upsertWorkByCode(code, "Работа", 4.0, false, 0, "")
        assertEquals("", db.getInstruction(id))
    }

    @Test
    fun getAllWorks_containsSeedWorks() {
        // onCreate наполняет базу типовыми работами из WorkSeed
        assertTrue(db.getAllWorks().isNotEmpty())
    }

    // ---------- day_works: регрессия на сдвиг индексов ----------

    @Test
    fun getDayWorks_returnsQtyComment_andFullWork() {
        // Регрессия: когда в запрос getDayWorks добавили instruction,
        // индексы qty и comment сдвинулись — теперь это ловится здесь
        val code = uniqueCode("T")
        val workId = makeWork(code, hours = 8.0, instruction = "Инструкция")
        createDay("2026-01-15", workId, qty = 3.0, comment = "акт не подписан")

        val dayId = db.getDay("2026-01-15")!!.id
        val lines = db.getDayWorks(dayId)
        assertEquals(1, lines.size)

        val line = lines[0]
        assertEquals(code, line.work.code)
        assertEquals("Работа $code", line.work.name)
        assertEquals(8.0, line.work.hours, 0.001)
        assertEquals("Инструкция", line.work.instruction)
        assertEquals(3.0, line.qty, 0.001)
        assertEquals("акт не подписан", line.comment)
    }

    @Test
    fun deleteDay_removesDayAndItsWorks() {
        val workId = makeWork(uniqueCode("T"))
        createDay("2026-02-10", workId)

        db.deleteDay("2026-02-10")

        assertNull(db.getDay("2026-02-10"))
        val remaining = db.readableDatabase
            .rawQuery("SELECT COUNT(*) FROM day_works", null)
            .use { c -> c.moveToFirst(); c.getInt(0) }
        assertEquals(0, remaining)
    }

    // ---------- Дни по периоду ----------

    @Test
    fun getDaysBetween_filtersCorrectly() {
        createDay("2026-05-01")
        createDay("2026-05-10")
        createDay("2026-06-01")

        val days = db.getDaysBetween("2026-05-01", "2026-05-31")
        assertEquals(2, days.size)
        assertTrue(days.all { it.date.startsWith("2026-05") })
        // ORDER BY date DESC — первым идёт более поздний день
        assertEquals("2026-05-10", days[0].date)
    }

    // ---------- Календарь ----------

    @Test
    fun setWorkDay_and_workDaysInMonth() {
        db.setWorkDay("2026-03-05", true)
        db.setWorkDay("2026-03-06", true)
        db.setWorkDay("2026-03-07", false)

        assertTrue(db.isWorkDay("2026-03-05"))
        assertEquals(false, db.isWorkDay("2026-03-07"))
        assertEquals(2, db.workDaysInMonth(2026, 3))
    }

    @Test
    fun setDayKind_storedAndReadable() {
        db.setWorkDay("2026-04-01", true)
        db.setDayKind("2026-04-01", 2) // больничный/отпуск

        assertEquals(2, db.getDayKind("2026-04-01"))
        val month = db.getMonthCalendar(2026, 4)
        assertEquals(Pair(true, 2), month["2026-04-01"])
    }
}
