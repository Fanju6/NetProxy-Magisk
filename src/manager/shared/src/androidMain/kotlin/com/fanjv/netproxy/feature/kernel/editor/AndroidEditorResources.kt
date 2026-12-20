package com.fanjv.netproxy.feature.kernel.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.serialization.json.jsonObject
import java.math.BigDecimal

@Composable
internal actual fun rememberBundledEditorSchema(): SingBoxEditorSchema {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        SingBoxEditorSchema {
            context.assets.open("sing-box.schema.json").bufferedReader().use {
                singBoxSchemaJson.parseToJsonElement(it.readText()).jsonObject
            }
        }
    }
}

private class AndroidSchemaDecimal(private val value: BigDecimal) : SchemaDecimal {
    override val normalizedScale: Long get() = value.stripTrailingZeros().scale().toLong()
    override fun compareTo(other: SchemaDecimal): Int = value.compareTo((other as AndroidSchemaDecimal).value)
    override fun toString(): String = value.toString()
}

internal actual fun String.parseSchemaDecimal(): SchemaDecimal? = toBigDecimalOrNull()?.let(::AndroidSchemaDecimal)
