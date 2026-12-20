package com.fanjv.netproxy.feature.about.presentation.effect

import android.annotation.SuppressLint
import android.graphics.RuntimeShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.DrawScope

@SuppressLint("NewApi")
internal actual class AboutShader actual constructor(source: String) {
    private val shader = RuntimeShader(source)
    private val brush = ShaderBrush(shader)

    actual fun setFloatUniform(name: String, value: Float) = shader.setFloatUniform(name, value)
    actual fun setFloatUniform(name: String, values: FloatArray) = shader.setFloatUniform(name, values)
    actual fun draw(scope: DrawScope, alpha: Float) = scope.drawRect(brush, alpha = alpha)
    actual fun close() = Unit
}
