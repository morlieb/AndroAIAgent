package de.androaiagent.app.core.agent

/**
 * Pure Kotlin safe recursive-descent calculator & offline unit converter (zero eval!).
 */
object SafeMathEvaluator {
    fun evaluateExpression(input: String): Double {
        val cleaned = input.trim()
            .replace(",", ".")
            .replace("×", "*")
            .replace("÷", "/")
            .replace("²", "^2")
            .replace("³", "^3")
        require(cleaned.isNotEmpty() && cleaned.length <= 160) { "Expression too long or empty" }
        val parser = ExprParser(cleaned)
        val result = parser.parseExpression()
        parser.skipWs()
        require(parser.isAtEnd()) { "Unexpected token at position ${parser.pos}" }
        require(result.isFinite()) { "Result is not finite" }
        return result
    }

    fun convertUnit(value: Double, fromUnit: String, toUnit: String): Double? {
        val f = fromUnit.trim().lowercase()
        val t = toUnit.trim().lowercase()
        if (f == t) return value
        return when (f to t) {
            "km" to "mi" -> value * 0.62137119
            "mi" to "km" -> value * 1.609344
            "m" to "ft" -> value * 3.2808399
            "ft" to "m" -> value / 3.2808399
            "cm" to "in" -> value / 2.54
            "in" to "cm" -> value * 2.54
            "kg" to "lb", "kg" to "lbs" -> value * 2.20462262
            "lb" to "kg", "lbs" to "kg" -> value / 2.20462262
            "g" to "oz" -> value / 28.3495231
            "oz" to "g" -> value * 28.3495231
            "c" to "f", "°c" to "°f" -> value * 9.0 / 5.0 + 32.0
            "f" to "c", "°f" to "°c" -> (value - 32.0) * 5.0 / 9.0
            "c" to "k" -> value + 273.15
            "k" to "c" -> value - 273.15
            "l" to "gal" -> value * 0.26417205
            "gal" to "l" -> value / 0.26417205
            else -> null
        }
    }

    private class ExprParser(private val s: String) {
        var pos = 0
        private var depth = 0

        fun isAtEnd(): Boolean = pos >= s.length

        fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun consume(ch: Char): Boolean {
            skipWs()
            if (pos < s.length && s[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        fun parseExpression(): Double {
            depth++
            require(depth <= 32) { "Expression nesting too deep" }
            var x = parseTerm()
            while (true) {
                x = when {
                    consume('+') -> x + parseTerm()
                    consume('-') -> x - parseTerm()
                    else -> {
                        depth--
                        return x
                    }
                }
            }
        }

        private fun parseTerm(): Double {
            var x = parsePower()
            while (true) {
                x = when {
                    consume('*') -> x * parsePower()
                    consume('/') -> {
                        val d = parsePower()
                        require(d != 0.0) { "Division by zero" }
                        x / d
                    }
                    consume('%') -> {
                        val d = parsePower()
                        require(d != 0.0) { "Modulo by zero" }
                        x % d
                    }
                    else -> return x
                }
            }
        }

        private fun parsePower(): Double {
            var x = parseUnary()
            if (consume('^')) {
                val exp = parsePower()
                require(kotlin.math.abs(exp) <= 100.0) { "Exponent out of bounds" }
                x = Math.pow(x, exp)
            }
            return x
        }

        private fun parseUnary(): Double {
            skipWs()
            return when {
                consume('+') -> parseUnary()
                consume('-') -> -parseUnary()
                else -> parsePrimary()
            }
        }

        private fun parsePrimary(): Double {
            skipWs()
            if (consume('(')) {
                val v = parseExpression()
                require(consume(')')) { "Missing closing ')'" }
                return v
            }
            val start = pos
            if (pos < s.length && s[pos].isLetter()) {
                while (pos < s.length && s[pos].isLetter()) pos++
                val fn = s.substring(start, pos).lowercase()
                if (fn == "pi") return Math.PI
                if (fn == "e") return Math.E
                require(consume('(')) { "Expected '(' after function '$fn'" }
                val arg = parseExpression()
                require(consume(')')) { "Expected ')' after function arg" }
                return when (fn) {
                    "sqrt" -> {
                        require(arg >= 0.0) { "sqrt of negative number" }
                        kotlin.math.sqrt(arg)
                    }
                    "abs" -> kotlin.math.abs(arg)
                    "round" -> kotlin.math.round(arg)
                    else -> throw IllegalArgumentException("Unsupported function '$fn'")
                }
            }
            while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
            require(pos > start) { "Expected number at position $pos" }
            return s.substring(start, pos).toDoubleOrNull()
                ?: throw IllegalArgumentException("Invalid number")
        }
    }
}
