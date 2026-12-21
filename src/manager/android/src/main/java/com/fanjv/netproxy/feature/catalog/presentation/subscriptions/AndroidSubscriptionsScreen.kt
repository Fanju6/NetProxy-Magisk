package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.fanjv.netproxy.feature.catalog.data.readNodeFile
import com.fanjv.netproxy.feature.catalog.presentation.nodes.CatalogNodesViewModel

@Composable
internal fun rememberNodePicker(nodes: CatalogNodesViewModel): (String) -> Unit {
    val resolver = LocalContext.current.applicationContext.contentResolver
    var targetId by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && targetId.isNotEmpty()) nodes.importFile(targetId) { readNodeFile { resolver.openInputStream(uri) } }
    }
    return {
        targetId = it
        picker.launch(arrayOf("*/*"))
    }
}
