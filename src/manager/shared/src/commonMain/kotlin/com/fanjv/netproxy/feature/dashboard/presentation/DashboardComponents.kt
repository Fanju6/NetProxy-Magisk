package com.fanjv.netproxy.feature.dashboard.presentation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fanjv.netproxy.core.ui.component.AppContentCard
import com.fanjv.netproxy.shared.resources.Res
import com.fanjv.netproxy.shared.resources.dashboard_download
import com.fanjv.netproxy.shared.resources.dashboard_upload
import com.fanjv.netproxy.shared.resources.service_status
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

private val DownloadColor = Color(0xFF2196F3)
private val UploadColor = Color(0xFF4CAF50)

/** 服务状态、实时速率与最近流量趋势。 */
@Composable
fun SpeedChartCard(
    downloadSpeed: String,
    uploadSpeed: String,
    trafficSamples: List<TrafficSample>,
    statusSummary: String,
    isRunning: Boolean,
    serviceControlEnabled: Boolean,
    modifier: Modifier = Modifier,
    onToggleService: () -> Unit = {},
) {
    AppContentCard(modifier = modifier.fillMaxWidth()) {
        Column {
            val statusTitle = stringResource(Res.string.service_status)
            BasicComponent(
                title = statusTitle,
                summary = statusSummary,
                endActions = {
                    Switch(
                        checked = isRunning,
                        onCheckedChange = { if (serviceControlEnabled) onToggleService() },
                        enabled = serviceControlEnabled,
                        modifier = Modifier.semantics { contentDescription = statusTitle },
                    )
                },
            )
            AnimatedVisibility(
                visible = isRunning,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 7.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SpeedLabel(stringResource(Res.string.dashboard_download), downloadSpeed, DownloadColor, Modifier.weight(1f))
                        SpeedLabel(stringResource(Res.string.dashboard_upload), uploadSpeed, UploadColor, Modifier.weight(1f), TextAlign.End)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 15.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        SpeedChart(
                            trafficSamples = trafficSamples,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedLabel(label: String, value: String, color: Color, modifier: Modifier, align: TextAlign = TextAlign.Start) {
    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = color)) { append(label) }
            append("  ")
            append(value)
        },
        modifier = modifier,
        style = MiuixTheme.textStyles.body2,
        color = colorScheme.onSurfaceVariantActions,
        textAlign = align,
    )
}

/** 将最近一段流量采样绘制为双折线。 */
@Composable
private fun SpeedChart(
    trafficSamples: List<TrafficSample>,
    modifier: Modifier = Modifier
) {
    val geometry = remember(trafficSamples) { trafficChartGeometry(trafficSamples) }
    var fromGeometry by remember { mutableStateOf(geometry) }
    var targetGeometry by remember { mutableStateOf(geometry) }
    val animationProgress = remember { Animatable(1f) }
    LaunchedEffect(geometry) {
        if (geometry == targetGeometry) return@LaunchedEffect
        fromGeometry = targetGeometry
        targetGeometry = geometry
        animationProgress.snapTo(0f)
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing)
        )
    }
    val gridColor = colorScheme.onSurfaceVariantActions.copy(alpha = 0.12f)
    Spacer(modifier.drawWithCache {
        val line = Path()
        val fill = Path()
        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val down = Brush.verticalGradient(listOf(DownloadColor.copy(alpha = 0.25f), Color.Transparent))
        val up = Brush.verticalGradient(listOf(UploadColor.copy(alpha = 0.15f), Color.Transparent))
        // 在绘制阶段读取动画进度，避免每帧重组和创建两组插值点。
        onDrawBehind {
            for (index in 1..3) {
                val y = size.height * index / 4f
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            val progress = animationProgress.value
            val from = fromGeometry
            val to = targetGeometry
            fun drawSeries(start: List<Offset>, points: List<Offset>, color: Color, brush: Brush) {
                line.rewind()
                fill.rewind()
                val first = points.chartPoint(start, 0, progress)
                line.moveTo(first.x * size.width, (1f - first.y) * size.height)
                var current = points.chartPoint(start, 1, progress)
                for (index in 2..points.lastIndex) {
                    val next = points.chartPoint(start, index, progress)
                    val midpoint = (current + next) / 2f
                    line.quadraticTo(
                        current.x * size.width, (1f - current.y) * size.height,
                        midpoint.x * size.width, (1f - midpoint.y) * size.height,
                    )
                    current = next
                }
                line.lineTo(current.x * size.width, (1f - current.y) * size.height)
                fill.addPath(line)
                fill.lineTo(current.x * size.width, size.height)
                fill.lineTo(first.x * size.width, size.height)
                fill.close()
                drawPath(fill, brush)
                drawPath(line, color, style = stroke)
            }
            drawSeries(from.download, to.download, DownloadColor, down)
            drawSeries(from.upload, to.upload, UploadColor, up)
        }
    })
}

/** 仪表盘中的单行摘要。 */
@Composable
fun InfoRow(title: String, content: String, compactContent: String? = null) {
    val valueStyle = MiuixTheme.textStyles.body2
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            title,
            modifier = Modifier.weight(1f),
            style = MiuixTheme.textStyles.body1,
            maxLines = if (compactContent == null) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            compactContent ?: content,
            modifier = Modifier.weight(if (compactContent == null) 1.4f else 2f)
                .then(if (compactContent == null) Modifier else Modifier.clearAndSetSemantics {
                    text = AnnotatedString(content)
                }),
            textAlign = TextAlign.End,
            style = valueStyle,
            autoSize = compactContent?.let { TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = valueStyle.fontSize) },
            maxLines = if (compactContent == null) Int.MAX_VALUE else 1,
            overflow = TextOverflow.Ellipsis,
            color = colorScheme.onSurfaceVariantActions
        )
    }
}
