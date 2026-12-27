package fr.minot.actions

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

private val ask = Regex("""(?i)^(?:(?:groak|groac|croak|minot)[ ,]+)?(?:(?:peux-tu |tu peux )?calcule[rz]?(?:[- ]moi)?|combien (?:font|fait|ça fait|vaut|donne)|(?:ça fait |c'est )combien|quel est le r[ée]sultat de|que (?:font|vaut)|quelle est la (?=racine))\s*:?\s*""")
private val number = Regex("""\d{1,3}(?: \d{3})+(?:[,.]\d+)?|\d+(?:[.,]\d+)?""")
private val wordy = listOf(
    Regex("""(?i)\b(?:la )?racine(?: carr[ée]e)?(?: de)?""") to "√", Regex("""(?i)\bau carr[ée](?!\p{L})""") to "^2", Regex("""(?i)\bau cube\b""") to "^3", Regex("""(?i)(?<!\p{L})(?:à la )?puissance\b""") to "^",
    Regex("""(?i)\bdivis[ée]e?s? par\b|\bsur\b""") to "/", Regex("""(?i)\bmultipli[ée]e?s? par\b|\bfois\b|(?<=\d)\s*x\s*(?=[\d(])""") to "*", Regex("""(?i)\bplus\b""") to "+", Regex("""(?i)\bmoins\b""") to "-",
    Regex("""(?i)\bpour ?cents?\b""") to "%", Regex("""(?i)%\s*(?:de|d'|du)\s*""") to "%*", Regex("""\*\*""") to "^", Regex("[×·]") to "*", Regex("[÷:]") to "/", Regex("[−–]") to "-",
)

/** Résultat exact d’une opération, ou null si le texte n’en est pas une. */
internal fun calculate(input: String): String? {
    if (input.length > 200) return null
    val start = ask.find(input)
    val shown = (if (start != null) input.substring(start.range.last + 1) else input).trim().trimEnd('?', '=', ' ', '.', '!').trim()
    var text = shown
    wordy.forEach { (from, to) -> text = text.replace(from, to) }
    if (text.isEmpty() || !text.replace(number, "").matches(Regex("""[\s+\-*/^%()√]*"""))) return null
    val count = number.findAll(text).count()
    if (!text.contains(Regex("""[+\-*/^%√]""")) || (count < 2 && !text.contains('√') && !text.contains('^'))) return null
    // « 10/12 » ou « 04-91 » ressemblent à une date ou à un numéro : il faut un indice de plus.
    if (start == null && !input.contains('=') && !text.contains(Regex("""[*^√+%]|\s[-/]\s"""))) return null
    return try {
        val parser = Parser(text)
        val value = parser.all()
        "${shown.replace('*', '×')} ${if (parser.exact) "=" else "≈"} **${format(value)}**"
    } catch (_: ArithmeticException) { "Cette opération n’a pas de résultat : division par zéro, racine négative ou nombre trop grand." }
      catch (_: IllegalArgumentException) { null }
}

private fun format(value: BigDecimal): String {
    val clean = value.stripTrailingZeros()
    if (clean.signum() != 0 && (clean.precision() - clean.scale() > 21 || clean.precision() - clean.scale() < -8))
        return clean.round(MathContext(10)).let { String.format(Locale.FRANCE, "%.6e", it) }
    return DecimalFormat("#,##0.##########", DecimalFormatSymbols(Locale.FRANCE).apply { groupingSeparator = '\u202f' }).apply { roundingMode = RoundingMode.HALF_UP }.format(clean)
}

private class Parser(private val text: String) {
    private var at = 0
    var exact = true
        private set
    private fun skip() { while (at < text.length && text[at].isWhitespace()) at++ }
    private fun take(c: Char): Boolean { skip(); if (at < text.length && text[at] == c) { at++; return true }; return false }

    fun all(): BigDecimal { val v = sum(); skip(); require(at == text.length); if (v.stripTrailingZeros().scale() > 10) exact = false; return v }
    private fun sum(): BigDecimal {
        var left = product()
        while (true) {
            val sign = if (take('+')) 1 else if (take('-')) -1 else return left
            val from = at
            val right = product()
            // « 80 + 20 % » ajoute 20 % de 80, comme une calculatrice.
            val change = if (Regex("""\s*[\d .,]+%\s*""").matches(text.substring(from, at))) left * right else right
            left = check(if (sign > 0) left + change else left - change)
        }
    }
    private fun product(): BigDecimal {
        var left = signed()
        while (true) left = check(when {
            take('*') -> left * signed()
            take('/') -> divide(left, signed())
            else -> { skip(); if (at < text.length && (text[at] == '(' || text[at] == '√')) left * signed() else return left }
        })
    }
    private fun divide(a: BigDecimal, b: BigDecimal): BigDecimal {
        if (b.signum() == 0) throw ArithmeticException()
        return try { a.divide(b) } catch (_: ArithmeticException) { exact = false; a.divide(b, MathContext(34)) }
    }
    private fun signed(): BigDecimal = if (take('-')) signed().negate() else if (take('+')) signed() else power()
    private fun power(): BigDecimal {
        val base = postfix()
        if (!take('^')) return base
        val exponent = signed().stripTrailingZeros()
        if (exponent.scale() > 0) { exact = false; return BigDecimal(Math.pow(base.toDouble(), exponent.toDouble()).also { if (!it.isFinite()) throw ArithmeticException() }) }
        val n = exponent.intValueExact()
        if (n !in -999..999 || base.precision().toLong() * Math.abs(n) > 20_000) throw ArithmeticException()
        return if (n >= 0) base.pow(n) else divide(BigDecimal.ONE, base.pow(-n))
    }
    private fun postfix(): BigDecimal { var v = atom(); while (take('%')) v = v.movePointLeft(2); return v }
    private fun atom(): BigDecimal {
        if (take('(')) return sum().also { require(take(')')) }
        if (take('√')) return root(signed())
        skip()
        val m = number.matchAt(text, at) ?: throw IllegalArgumentException()
        at = m.range.last + 1
        return BigDecimal(m.value.replace(" ", "").replace(',', '.'))
    }
    private fun root(v: BigDecimal): BigDecimal {
        if (v.signum() < 0) throw ArithmeticException()
        if (v.signum() == 0) return v
        // Newton, faute de BigDecimal.sqrt avant Android 13.
        val precise = MathContext(40)
        var x = BigDecimal(Math.sqrt(v.toDouble()).takeIf { it.isFinite() && it > 0 } ?: throw ArithmeticException())
        repeat(6) { x = x.add(v.divide(x, precise)).divide(BigDecimal(2), precise) }
        val short = x.setScale(15, RoundingMode.HALF_UP).stripTrailingZeros()
        if (short.multiply(short).compareTo(v) != 0) exact = false
        return short
    }
    private fun check(v: BigDecimal): BigDecimal { if (v.precision() > 20_000) throw ArithmeticException(); return v }
}
