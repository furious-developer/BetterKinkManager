package com.privatno.trezor.security

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

/**
 * Potpuno funkcionalan kalkulator za Stealth ekran.
 * Pametno razlikuje normalno računanje od unosa PIN-a (čisti niz 4–12 znamenki bez operatora + '=')
 * kako obično računanje nikad ne bi punilo Intruder Log.
 */
class CalculatorEngine {
    enum class Op(val symbol: String) {
        ADD("+"), SUB("−"), MUL("×"), DIV("÷")
    }

    data class State(
        val display: String = "0",
        val expression: String = "",
        val secretPinCandidate: String? = null
    )

    private var currentInput: String = "0"
    private var previousValue: BigDecimal? = null
    private var pendingOp: Op? = null
    private var resetNextDigit: Boolean = false
    private var usedOperatorOrDecimalSinceClear: Boolean = false

    val state: State
        get() = State(
            display = currentInput,
            expression = buildExpression()
        )

    fun onDigit(digit: Char): State {
        if (resetNextDigit) {
            currentInput = digit.toString()
            resetNextDigit = false
            if (pendingOp == null) {
                usedOperatorOrDecimalSinceClear = false
            }
        } else {
            currentInput = if (currentInput == "0") digit.toString() else {
                if (currentInput.length < 15) currentInput + digit else currentInput
            }
        }
        return state
    }

    fun onDecimal(): State {
        usedOperatorOrDecimalSinceClear = true
        if (resetNextDigit) {
            currentInput = "0."
            resetNextDigit = false
        } else if (!currentInput.contains(".")) {
            currentInput += "."
        }
        return state
    }

    fun onClear(): State {
        currentInput = "0"
        previousValue = null
        pendingOp = null
        resetNextDigit = false
        usedOperatorOrDecimalSinceClear = false
        return state
    }

    fun onBackspace(): State {
        if (resetNextDigit) return onClear()
        currentInput = if (currentInput.length <= 1 || (currentInput.length == 2 && currentInput.startsWith("-"))) {
            "0"
        } else {
            currentInput.dropLast(1)
        }
        return state
    }

    fun onToggleSign(): State {
        usedOperatorOrDecimalSinceClear = true
        if (currentInput != "0") {
            currentInput = if (currentInput.startsWith("-")) currentInput.drop(1) else "-$currentInput"
        }
        return state
    }

    fun onPercent(): State {
        usedOperatorOrDecimalSinceClear = true
        val num = currentInput.toBigDecimalOrNull() ?: return state
        currentInput = formatDecimal(num.divide(BigDecimal(100), MathContext.DECIMAL64))
        return state
    }

    fun onOperator(op: Op): State {
        usedOperatorOrDecimalSinceClear = true
        val currentNum = currentInput.toBigDecimalOrNull() ?: BigDecimal.ZERO
        if (previousValue != null && pendingOp != null && !resetNextDigit) {
            val computed = compute(previousValue!!, currentNum, pendingOp!!)
            if (computed == null) {
                currentInput = "Greška"
                previousValue = null
                pendingOp = null
                resetNextDigit = true
                return state
            }
            previousValue = computed
            currentInput = formatDecimal(computed)
        } else {
            previousValue = currentNum
        }
        pendingOp = op
        resetNextDigit = true
        return state
    }

    fun onEquals(): State {
        // Provjeri je li unos čisti niz znamenki duljine 4–12 bez operatora -> kandidat za PIN
        val isPurePinAttempt = !usedOperatorOrDecimalSinceClear &&
            pendingOp == null &&
            previousValue == null &&
            currentInput.length in 4..12 &&
            currentInput.all { it.isDigit() }

        if (isPurePinAttempt) {
            val candidate = currentInput
            resetNextDigit = true
            return State(
                display = currentInput,
                expression = "",
                secretPinCandidate = candidate
            )
        }

        val prev = previousValue
        val op = pendingOp
        val curr = currentInput.toBigDecimalOrNull()
        if (prev != null && op != null && curr != null) {
            val exprText = "${formatDecimal(prev)} ${op.symbol} ${formatDecimal(curr)} ="
            val result = compute(prev, curr, op)
            previousValue = null
            pendingOp = null
            resetNextDigit = true
            usedOperatorOrDecimalSinceClear = true
            currentInput = if (result == null) "Greška" else formatDecimal(result)
            return State(
                display = currentInput,
                expression = exprText,
                secretPinCandidate = null
            )
        }
        resetNextDigit = true
        return state
    }

    private fun compute(a: BigDecimal, b: BigDecimal, op: Op): BigDecimal? {
        return try {
            when (op) {
                Op.ADD -> a.add(b, MathContext.DECIMAL64)
                Op.SUB -> a.subtract(b, MathContext.DECIMAL64)
                Op.MUL -> a.multiply(b, MathContext.DECIMAL64)
                Op.DIV -> {
                    if (b.compareTo(BigDecimal.ZERO) == 0) null
                    else a.divide(b, 10, RoundingMode.HALF_UP)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun buildExpression(): String {
        val prev = previousValue ?: return ""
        val op = pendingOp ?: return ""
        return "${formatDecimal(prev)} ${op.symbol}"
    }

    private fun formatDecimal(value: BigDecimal): String {
        val stripped = value.stripTrailingZeros()
        val str = if (stripped.scale() <= 0) stripped.toPlainString() else stripped.toPlainString()
        return if (str == "-0") "0" else str
    }
}
