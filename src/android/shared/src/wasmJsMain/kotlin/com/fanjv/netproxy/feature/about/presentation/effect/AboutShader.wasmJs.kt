package com.fanjv.netproxy.feature.about.presentation.effect

import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeShader
import androidx.compose.ui.graphics.drawscope.DrawScope
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

internal actual class AboutShader actual constructor(source: String) {
    private val effect = RuntimeEffect.makeForShader(source)
    private val builder = RuntimeShaderBuilder(effect)

    actual fun setFloatUniform(name: String, value: Float) = builder.uniform(name, value)
    actual fun setFloatUniform(name: String, values: FloatArray) = builder.uniform(name, values)
    actual fun draw(scope: DrawScope, alpha: Float) {
        val shader = builder.makeShader()
        try {
            scope.drawRect(ShaderBrush(shader.asComposeShader()), alpha = alpha)
        } finally {
            shader.close()
        }
    }

    actual fun close() {
        builder.close()
        effect.close()
    }
}
