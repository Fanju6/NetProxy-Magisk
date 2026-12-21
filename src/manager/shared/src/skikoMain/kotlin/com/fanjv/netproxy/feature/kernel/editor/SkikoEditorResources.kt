package com.fanjv.netproxy.feature.kernel.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.fanjv.netproxy.shared.resources.Res
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.jsonObject

@Composable
internal actual fun rememberBundledEditorSchema(): SingBoxEditorSchema {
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
