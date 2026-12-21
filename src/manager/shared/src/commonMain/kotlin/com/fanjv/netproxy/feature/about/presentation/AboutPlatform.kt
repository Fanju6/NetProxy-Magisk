package com.fanjv.netproxy.feature.about.presentation

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter

@Composable internal expect fun aboutArtwork(): Painter
internal expect fun aboutEffectSupported(): Boolean
internal expect fun aboutEffectAnimated(): Boolean
