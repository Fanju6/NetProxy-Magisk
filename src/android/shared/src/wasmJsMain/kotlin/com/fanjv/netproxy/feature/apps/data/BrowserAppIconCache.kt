package com.fanjv.netproxy.feature.apps.data

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image

internal actual fun decodeAppIcon(bytes: ByteArray): ImageBitmap? {
    val image = Image.makeFromEncoded(bytes)
    return try { image.toComposeImageBitmap() } finally { image.close() }
}
