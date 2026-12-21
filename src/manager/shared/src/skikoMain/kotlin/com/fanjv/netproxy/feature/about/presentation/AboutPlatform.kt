package com.fanjv.netproxy.feature.about.presentation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.netproxy_icon_artwork
import org.jetbrains.compose.resources.painterResource

@Composable
internal actual fun aboutArtwork(): Painter {
    val artwork = painterResource(Res.drawable.netproxy_icon_artwork)
    return remember(artwork) {
        object : Painter() {
            override val intrinsicSize: Size get() = artwork.intrinsicSize
            override fun DrawScope.onDraw() {
                drawRect(Color.White)
                with(artwork) { draw(size = size) }
            }
        }
    }
}
internal actual fun aboutEffectSupported() = true
internal actual fun aboutEffectAnimated() = true
