package com.fanjv.netproxy.feature.kernel.editor

import java.math.BigDecimal

private class JvmSchemaDecimal(private val value: BigDecimal) : SchemaDecimal {
    override val normalizedScale: Long get() = value.stripTrailingZeros().scale().toLong()
    override fun compareTo(other: SchemaDecimal): Int = value.compareTo((other as JvmSchemaDecimal).value)
    override fun toString(): String = value.toString()
}

internal actual fun String.parseSchemaDecimal(): SchemaDecimal? = toBigDecimalOrNull()?.let(::JvmSchemaDecimal)
