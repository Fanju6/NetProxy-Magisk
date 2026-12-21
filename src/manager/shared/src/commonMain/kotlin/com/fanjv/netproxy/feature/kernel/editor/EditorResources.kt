package com.fanjv.netproxy.feature.kernel.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.allStringResources
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun rememberBundledEditorSchema(): SingBoxEditorSchema {
    val schema by produceState(SingBoxEditorSchema { error("Schema is loading") }) {
        value = try {
            val bytes = Res.readBytes("files/sing-box.schema.json")
            val root = withContext(Dispatchers.Default) {
                singBoxSchemaJson.parseToJsonElement(bytes.decodeToString()).jsonObject
            }
            SingBoxEditorSchema { root }
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Exception) {
            SingBoxEditorSchema { throw failure }
        }
    }
    return schema
}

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
