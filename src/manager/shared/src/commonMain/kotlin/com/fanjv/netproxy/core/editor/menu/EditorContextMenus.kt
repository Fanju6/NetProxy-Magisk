// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.menu

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import org.jetbrains.compose.resources.stringResource
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.editor.EditorPopupSurface
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.fanjv.netproxy.core.editor.EditorColors
import com.fanjv.netproxy.core.editor.EditorEngine
import com.fanjv.netproxy.core.editor.text.TextPosition
import kotlin.math.roundToInt

private val MENU_GAP = 10.dp     // 悬浮条与选区/光标之间的竖直间距
private val MENU_MARGIN = 8.dp   // 菜单贴窗口边缘的留白（钳制用）
private val TOOLBAR_BUTTON_SHAPE = RoundedCornerShape(6.dp)
private val CONTEXT_MENU_ACTIONS = listOf(
    EditorContextAction.Undo, EditorContextAction.Redo,
    EditorContextAction.Cut, EditorContextAction.Copy,
    EditorContextAction.Paste, EditorContextAction.SelectAll,
)

@Composable
private fun EditorContextAction.label(): String = when (this) {
    EditorContextAction.Undo -> stringResource(Res.string.json_undo)
    EditorContextAction.Redo -> stringResource(Res.string.json_redo)
    else -> platformEditorActionLabel(this)
}

@Composable
internal expect fun platformEditorActionLabel(action: EditorContextAction): String

/** 选区是否恰好覆盖整篇文档（全选态）——据此从可选项里去掉「全选」。 */
private fun EditorEngine.isAllSelected(): Boolean =
    selStart == TextPosition(0, 0) && selEnd == buffer.endPosition()

/**
 * 触屏文本操作悬浮条 + 粘贴气泡（宿主在窗口级 [Popup]，可浮出编辑器 clipToBounds）。有非空选区时于选区上方浮出
 * 「剪切·复制·粘贴·全选」（按 [readOnly] 与全选态裁剪）；无选区（[show] 由点按落光标触发）时浮出「粘贴·全选」气泡。
 *
 * [show] 由调用方综合「已触发 && 非鼠标 && 未在拖手柄/框选」得出——在此 lambda 内读，只重组本可组合、不牵动编辑器主体。
 * 位置读实时几何 [posRect]（光标/端点的编辑器局部 [x, top, bottom]），经自定义 [PopupPositionProvider] 居中于选区、
 * 上方不够翻到下方并钳进窗口。按钮用 [detectTapGestures] 落点——**不碰 Compose 焦点**，故点菜单不销毁 IME 会话/收键盘。
 */
@Composable
internal fun SelectionActionToolbar(
    engine: EditorEngine,
    colors: EditorColors,
    show: () -> Boolean,
    readOnly: Boolean,
    posRect: (TextPosition) -> FloatArray?,
    topInset: Float,
    bottomInset: Float,
    onPerform: (EditorContextAction) -> Unit,
) {
    if (!show()) return
    val sel = engine.selection
    val hasSel = !sel.isEmpty
    val actions = visibleTouchActions(
        contextActionAvailability(
            readOnly = readOnly,
            hasSelection = hasSel,
            allSelected = engine.isAllSelected(),
            docNonEmpty = engine.buffer.totalLength() > 0,
        ),
        hasSelection = hasSel,
    )
    if (actions.isEmpty()) return

    val density = LocalDensity.current
    val gapPx = with(density) { MENU_GAP.roundToPx() }
    val marginPx = with(density) { MENU_MARGIN.roundToPx() }
    val anchor = engine.selectAllOrigin ?: sel
    val start = anchor.start
    val end = anchor.end
    // 位置在 layout 阶段（calculatePosition）读实时几何——posRect 内含 scrollX/scrollY，若在组合阶段读会订阅逐帧滚动、
    // 使本悬浮条每帧重组（项目纪律：帧率状态只在 draw/layout 读，见 MagnifierOverlay 的 offset{} 锚）。上锚取选区首行顶、
    // 翻下时用末行底；水平单行选区取两端中点、多行/无选区对齐起点。posRect 为 null（行未测量）时退到编辑器左上角兜底。
    val provider = remember(start, end, hasSel, gapPx, marginPx, topInset, bottomInset) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val top = (anchorBounds.top + topInset.toInt()).coerceAtLeast(0)
                val bottom = minOf(windowSize.height, anchorBounds.bottom - bottomInset.toInt())
                val startR = posRect(start) ?: floatArrayOf(anchorBounds.width / 2f, topInset, topInset)
                val endR = if (hasSel) posRect(end) else startR
                val anchorTopY = startR[1]
                val anchorBottomY = endR?.get(2) ?: startR[2]
                val centerX = when {
                    !hasSel -> startR[0]
                    start.line == end.line && endR != null -> (startR[0] + endR[0]) / 2f
                    else -> startR[0]
                }
                val position = toolbarTopLeft(
                    anchorCenterX = anchorBounds.left + centerX,
                    anchorTopY = anchorBounds.top + anchorTopY,
                    anchorBottomY = anchorBounds.top + anchorBottomY,
                    contentW = popupContentSize.width,
                    contentH = popupContentSize.height,
                    windowW = windowSize.width,
                    windowH = windowSize.height,
                    gap = gapPx,
                    margin = marginPx,
                )
                val maxY = (bottom - marginPx - popupContentSize.height).coerceAtLeast(top)
                return position.copy(y = position.y.coerceIn(top, maxY))
            }
        }
    }

    Popup(popupPositionProvider = provider, properties = PopupProperties(focusable = false)) {
        val buttonStyle = remember(colors.foreground) {
            TextStyle(color = colors.foreground, fontSize = 15.sp)
        }
        EditorPopupSurface {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                actions.forEach { action ->
                    ToolbarButton(label = action.label(), pressedColor = colors.pressed, textStyle = buttonStyle) {
                        onPerform(action)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarButton(label: String, pressedColor: Color, textStyle: TextStyle, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        Modifier
            .clip(TOOLBAR_BUTTON_SHAPE)
            .drawBehind { if (pressed) drawRect(pressedColor) }
            .pointerInput(label) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                    onTap = { onClick() },
                )
            }
            .defaultMinSize(minWidth = 44.dp, minHeight = 40.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text = label, style = textStyle)
    }
}

/**
 * 桌面右键上下文菜单（竖排下拉）：右键在编辑器内某点弹出，锚在点击点 [anchor]（编辑器局部像素）。四项常显、
 * 不适用者置灰禁用（符合桌面习惯）；选中某项 / 点菜单外 / Esc 触发 [onDismiss]（[PopupProperties] focusable=true）。
 */
@Composable
internal fun EditorContextMenu(
    engine: EditorEngine,
    colors: EditorColors,
    readOnly: Boolean,
    show: () -> Boolean,
    anchor: () -> Offset?,
    onDismiss: () -> Unit,
    onPerform: (EditorContextAction) -> Unit,
) {
    if (!show()) return
    val at = anchor() ?: return
    val availability = contextActionAvailability(
        readOnly = readOnly,
        hasSelection = !engine.selection.isEmpty,
        allSelected = engine.isAllSelected(),
        docNonEmpty = engine.buffer.totalLength() > 0,
        canUndo = engine.canUndo,
        canRedo = engine.canRedo,
    )

    val density = LocalDensity.current
    val marginPx = with(density) { MENU_MARGIN.roundToPx() }
    val provider = remember(at, marginPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = (anchorBounds.left + at.x.roundToInt())
                    .coerceIn(marginPx, (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx))
                val y = (anchorBounds.top + at.y.roundToInt())
                    .coerceIn(marginPx, (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx))
                return IntOffset(x, y)
            }
        }
    }

    Popup(
        popupPositionProvider = provider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true),
    ) {
        EditorPopupSurface {
            Column(Modifier.padding(vertical = 4.dp).width(IntrinsicSize.Max)) {
                CONTEXT_MENU_ACTIONS.forEach { action ->
                    ContextMenuRow(
                        label = action.label(),
                        enabled = availability.isAvailable(action),
                        colors = colors,
                    ) { onPerform(action) }
                }
            }
        }
    }
}

@Composable
private fun ContextMenuRow(label: String, enabled: Boolean, colors: EditorColors, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier
            .fillMaxWidth()
            .hoverable(interaction, enabled = enabled)
            .then(
                if (enabled) {
                    Modifier.pointerInput(label) { detectTapGestures(onTap = { onClick() }) }
                } else {
                    Modifier
                }
            )
            .drawBehind { if (hovered && enabled) drawRect(colors.pressed) }
            .defaultMinSize(minWidth = 132.dp, minHeight = 32.dp)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val rowStyle = remember(colors.foreground, enabled) {
            TextStyle(
                color = colors.foreground.copy(alpha = if (enabled) 1f else 0.38f),
                fontSize = 14.sp,
                textAlign = TextAlign.Start,
            )
        }
        BasicText(text = label, style = rowStyle)
    }
}
