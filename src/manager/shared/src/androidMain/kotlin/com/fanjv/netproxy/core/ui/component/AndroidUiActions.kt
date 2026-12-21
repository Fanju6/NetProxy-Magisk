package com.fanjv.netproxy.core.ui.component

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource

@Composable
internal actual fun platformUiActions(): PlatformUiActions {
    val context = LocalContext.current
    return remember(context) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        PlatformUiActions(
            copy = { label, text ->
                clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
                Build.VERSION.SDK_INT < 33
            },
            paste = { clipboard?.primaryClip?.getItemAt(0)?.text?.toString() },
            toast = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show(); true },
        )
    }
}

@Composable
internal actual fun platformLocaleKey(): String = LocalConfiguration.current.locales.toLanguageTags()

@Composable
internal actual fun platformSystemLabel(action: String): String = stringResource(when (action) {
    "copy" -> android.R.string.copy
    "ok" -> android.R.string.ok
    else -> android.R.string.cancel
})
