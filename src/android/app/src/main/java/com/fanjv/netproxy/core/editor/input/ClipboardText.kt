// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.input

import android.content.ClipData
import androidx.compose.ui.platform.ClipEntry

internal fun plainTextClipEntry(text: String): ClipEntry =
    ClipEntry(ClipData.newPlainText(null, text))

internal fun ClipEntry.plainText(): String? {
    if (clipData.itemCount == 0) return null
    return clipData.getItemAt(0).text?.toString()
}
