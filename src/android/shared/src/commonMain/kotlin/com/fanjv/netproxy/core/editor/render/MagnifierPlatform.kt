package com.fanjv.netproxy.core.editor.render

import androidx.compose.ui.graphics.RenderEffect

expect fun magnifierGlassRenderEffect(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    cornerRadius: Float,
    refractionHeight: Float,
    refractionAmount: Float,
    depthEffect: Float,
    chromaticAberration: Float,
): RenderEffect?

expect fun isMagnifierGlassSupported(): Boolean
