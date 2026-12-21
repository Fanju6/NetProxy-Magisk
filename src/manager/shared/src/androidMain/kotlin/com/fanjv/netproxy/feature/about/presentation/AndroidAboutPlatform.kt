package com.fanjv.netproxy.feature.about.presentation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext

@Composable
internal actual fun aboutArtwork(): Painter {
    val context = LocalContext.current
    return remember(context) {
        val icon = context.packageManager.getApplicationIcon(context.applicationInfo)
        val bitmap = Bitmap.createBitmap(icon.intrinsicWidth.takeIf { it > 0 } ?: 256,
            icon.intrinsicHeight.takeIf { it > 0 } ?: 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        icon.setBounds(0, 0, canvas.width, canvas.height)
        icon.draw(canvas)
        BitmapPainter(bitmap.asImageBitmap())
    }
}

internal actual fun aboutEffectSupported() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
internal actual fun aboutEffectAnimated() = aboutEffectSupported() &&
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM
