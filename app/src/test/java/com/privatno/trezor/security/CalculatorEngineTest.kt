package com.privatno.trezor.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CalculatorEngineTest {

    @Test
    fun basicArithmeticOperationsWorkProperly() {
        val calc = CalculatorEngine()
        calc.onDigit('1')
        calc.onDigit('5')
        calc.onOperator(CalculatorEngine.Op.MUL)
        calc.onDigit('4')
        val res = calc.onEquals()

        assertEquals("60", res.display)
        assertNull("Normalno računanje ne smije aktivirati PIN kandidata", res.secretPinCandidate)
    }

    @Test
    fun pureFourToTwelveDigitEntryTriggersPinCandidate() {
        val calc = CalculatorEngine()
        "258099".forEach { calc.onDigit(it) }
        val res = calc.onEquals()
        assertEquals("258099", res.secretPinCandidate)
    }

    @Test
    fun mathResultWithFourDigitsDoesNotTriggerFalseIntruderPin() {
        val calc = CalculatorEngine()
        "1000".forEach { calc.onDigit(it) }
        calc.onOperator(CalculatorEngine.Op.ADD)
        "234".forEach { calc.onDigit(it) }
        val firstEq = calc.onEquals()
        assertEquals("1234", firstEq.display)
        assertNull(firstEq.secretPinCandidate)

        // Ponovni pritisak '=' na rezultatu izračuna također ne smije biti lažni PIN
        val secondEq = calc.onEquals()
        assertNull(secondEq.secretPinCandidate)
    }

    @Test
    fun divisionByZeroShowsErrorSafely() {
        val calc = CalculatorEngine()
        calc.onDigit('9')
        calc.onOperator(CalculatorEngine.Op.DIV)
        calc.onDigit('0')
        val res = calc.onEquals()
        assertEquals("Greška", res.display)
    }
}
