package com.fanjv.netproxy.feature.kernel.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import kotlinx.serialization.json.jsonObject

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
