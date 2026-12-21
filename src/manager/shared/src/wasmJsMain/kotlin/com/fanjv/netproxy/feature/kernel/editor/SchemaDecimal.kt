package com.fanjv.netproxy.feature.kernel.editor

private val decimal = Regex("([+-]?)([0-9]+)(?:\\.([0-9]*))?(?:[eE]([+-]?[0-9]+))?")

private class BrowserSchemaDecimal(
    private val raw: String, private val sign: Int, private val digits: String, override val normalizedScale: Long,
) : SchemaDecimal {
    override fun compareTo(other: SchemaDecimal): Int {
        other as BrowserSchemaDecimal
        if (sign != other.sign) return sign.compareTo(other.sign)
        if (sign == 0) return 0
        val magnitude = (digits.length.toLong() - normalizedScale).compareTo(other.digits.length.toLong() - other.normalizedScale)
        if (magnitude != 0) return sign * magnitude
        for (index in 0 until maxOf(digits.length, other.digits.length)) {
            val digit = digits.getOrElse(index) { '0' }.compareTo(other.digits.getOrElse(index) { '0' })
            if (digit != 0) return sign * digit
        }
        return 0
    }
    override fun toString(): String = raw
}

internal actual fun String.parseSchemaDecimal(): SchemaDecimal? {
    val (_, polarity, whole, fraction, exponent) = decimal.matchEntire(this)?.groupValues ?: return null
    val exp = if (exponent.isEmpty()) 0 else exponent.toIntOrNull() ?: return null
    val significant = (whole + fraction).trimStart('0')
    if (significant.isEmpty()) return BrowserSchemaDecimal(this, 0, "", 0)
    val digits = significant.trimEnd('0')
    val scale = fraction.length.toLong() - exp - (significant.length - digits.length)
    return BrowserSchemaDecimal(this, if (polarity == "-") -1 else 1, digits, scale)
}
