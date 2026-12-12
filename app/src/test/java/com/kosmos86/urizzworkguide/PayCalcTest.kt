package com.kosmos86.urizzworkguide

import org.junit.Assert.assertEquals
import org.junit.Test

class PayCalcTest {

    private val testParams = PayCalc.Params(
        salary = 28060.0,
        shiftsPerMonth = 21.0,
        ndfl = 0.13,
        shiftHours = 8.0,
        operands = listOf(
            Operand("Премия", 35.0, 0),
            Operand("Районный коэффициент", 70.0, 1),
            Operand("Северная надбавка", 50.0, 1)
        )
    )

    private val delta = 0.01

    @Test
    fun testDayOklad() {
        // 28060 / 21 = 1336.190476...
        assertEquals(1336.19, PayCalc.dayOklad(testParams), delta)
    }

    @Test
    fun testOkladHour() {
        // 1336.190476... / 8 = 167.0238095...
        assertEquals(167.02, PayCalc.okladHour(testParams), delta)
    }

    @Test
    fun testNormHour() {
        // 167.0238095 * 1.35 * 2.2 = 496.0607142857...
        assertEquals(496.06, PayCalc.normHour(testParams), delta)
    }

    @Test
    fun testOverHour() {
        // 167.0238095 * 2.2 = 367.4523809...
        assertEquals(367.45, PayCalc.overHour(testParams), delta)
    }

    @Test
    fun testMonthGross() {
        // 28060 * 1.35 * 2.2 = 83338.2
        assertEquals(83338.20, PayCalc.monthGross(testParams), delta)
    }

    @Test
    fun testNet() {
        // 83338.2 * 0.87 = 72504.234
        val gross = PayCalc.monthGross(testParams)
        assertEquals(72504.23, PayCalc.net(testParams, gross), delta)
    }

    @Test
    fun testDayGross_NormalHours() {
        // 8 * 496.0607142857 = 3968.4857142857
        assertEquals(3968.49, PayCalc.dayGross(testParams, 8.0), delta)
    }

    @Test
    fun testDayGross_Overtime() {
        // 8 * 496.0607 + 2 * 367.4524 = 4703.3904761904
        assertEquals(4703.39, PayCalc.dayGross(testParams, 10.0), delta)
    }

    @Test
    fun testDayGross_Deficit() {
        // 6 * 496.0607142857 = 2976.3642857142
        assertEquals(2976.36, PayCalc.dayGross(testParams, 6.0), delta)
    }

    @Test
    fun testDayGross_ZeroHours() {
        assertEquals(0.0, PayCalc.dayGross(testParams, 0.0), delta)
    }
}