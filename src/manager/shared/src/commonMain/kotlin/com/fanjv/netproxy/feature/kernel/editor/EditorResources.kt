package com.fanjv.netproxy.feature.kernel.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.allStringResources
import org.jetbrains.compose.resources.stringResource

@Composable
internal expect fun rememberBundledEditorSchema(): SingBoxEditorSchema

internal interface SchemaDecimal : Comparable<SchemaDecimal> {
    val normalizedScale: Long
}

internal expect fun String.parseSchemaDecimal(): SchemaDecimal?

private val schemaStrings = Res.allStringResources.filterKeys { it.startsWith("schema_") }
private val schemaPlaceholder = Regex("%([1-9][0-9]*)\\\$s")

@Composable
internal fun rememberSchemaText(): SchemaText {
    val templates = schemaStrings.mapValues { (_, resource) -> stringResource(resource) }
    return remember(templates) {
        SchemaText { id, args ->
            schemaPlaceholder.replace(templates.getValue(id)) { match ->
                args[match.groupValues[1].toInt() - 1].toString()
            }
        }
    }
}
