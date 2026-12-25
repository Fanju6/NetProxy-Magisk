// 改编自 YuKongA/Scripta（Apache-2.0），由 NETPROXY 修改。
package com.fanjv.netproxy.core.editor.completion

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.fanjv.netproxy.core.editor.EditorPopupSurface
import com.fanjv.netproxy.core.editor.text.TextPosition
import com.fanjv.netproxy.core.ui.component.AppOverlayListDivider
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private val COMPLETION_WIDTH = 260.dp
private val COMPLETION_GAP = 6.dp

/** 光标附近的非抢焦点补全列表，软键盘打开时点击候选不会销毁输入会话。 */
@Composable
internal fun CompletionPopup(
    result: CompletionResult,
    selectedIndex: Int,
    caret: TextPosition,
    topInset: Float,
    bottomInset: Float,
    posRect: (TextPosition) -> FloatArray?,
    onSelect: (Int) -> Unit,
    onAccept: (Int) -> Unit,
) {
    if (result.items.isEmpty()) return

    val density = LocalDensity.current
    val gapPx = with(density) { COMPLETION_GAP.roundToPx() }
    val marginPx = with(density) { GlassPopupDefaults.SafeMargin.roundToPx() }
    val availableWidth = LocalWindowInfo.current.containerSize.width - 2 * marginPx
    val provider = remember(caret, gapPx, marginPx, topInset, bottomInset) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val rect = posRect(caret) ?: return IntOffset(anchorBounds.left, anchorBounds.top)
                val x = (anchorBounds.left + rect[0].roundToInt()).coerceIn(
                    marginPx,
                    (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx),
                )
                val top = (anchorBounds.top + topInset.roundToInt()).coerceAtLeast(0) + gapPx
                val bottom = minOf(windowSize.height, anchorBounds.bottom - bottomInset.roundToInt()) - gapPx
                val below = anchorBounds.top + rect[2].roundToInt() + gapPx
                val above = anchorBounds.top + rect[1].roundToInt() - gapPx
                val height = popupContentSize.height
                val y = if (bottom - below >= height || bottom - below >= above - top) below else above - height
                return IntOffset(x, y.coerceIn(top, (bottom - height).coerceAtLeast(top)))
            }
        }
    }
    val items = result.items
    val selected = selectedIndex.coerceIn(items.indices)
    val description = items[selected].documentation?.takeIf { it.isNotBlank() }
    val single = items.size == 1
    val listState = rememberLazyListState()
    LaunchedEffect(selected, items) {
        val layout = listState.layoutInfo
        val row = layout.visibleItemsInfo.firstOrNull { it.index == selected }
        if (row == null || row.offset < 0 || row.offset + row.size > layout.viewportEndOffset) {
            listState.scrollToItem(selected)
        }
    }

    Popup(
        popupPositionProvider = provider,
        properties = PopupProperties(focusable = false),
    ) {
        val width = minOf(COMPLETION_WIDTH, with(density) { availableWidth.coerceAtLeast(0).toDp() })
        EditorPopupSurface(Modifier.width(width), cornerRadius = GlassPopupDefaults.CornerRadius) {
            Column(Modifier.padding(vertical = GlassPopupDefaults.ContentPaddingVertical)) {
                LazyColumn(
                    modifier = Modifier.heightIn(max = GlassPopupDefaults.ItemMinHeight * 3),
                    state = listState,
                ) {
                    itemsIndexed(items) { index, item ->
                        CompletionRow(
                            item = item,
                            selected = index == selected,
                            single = single,
                            onHover = { onSelect(index) },
                            onClick = { onAccept(index) },
                        )
                    }
                }
                if (!single && description != null) {
                    AppOverlayListDivider()
                    CompletionSummary(
                        description,
                        Modifier.padding(horizontal = GlassPopupDefaults.ItemPaddingHorizontal)
                            .padding(top = 8.dp, bottom = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompletionRow(
    item: CompletionItem,
    selected: Boolean,
    single: Boolean,
    onHover: () -> Unit,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    LaunchedEffect(hovered) {
        if (hovered) onHover()
    }
    val palette = MiuixTheme.colorScheme
    val inset = GlassPopupDefaults.ItemPressInset
    val highlight = if (selected && !single) {
        Modifier.background(palette.primary.copy(alpha = 0.12f), GlassPopupDefaults.shape(GlassPopupDefaults.ItemPressRadius))
    } else Modifier

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = inset)
            .heightIn(min = GlassPopupDefaults.ItemMinHeight)
            .then(highlight)
            .hoverable(interaction)
            .pointerInput(item) { detectTapGestures(onTap = { onClick() }) }
            .padding(
                horizontal = GlassPopupDefaults.ItemPaddingHorizontal - inset,
                vertical = GlassPopupDefaults.ItemPaddingVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(GlassPopupDefaults.ItemIconGap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = item.label,
                modifier = Modifier.weight(1f),
                style = MiuixTheme.textStyles.body2.copy(
                    color = if (selected) palette.primary else palette.onSurfaceContainer,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            item.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                BasicText(
                    text = detail,
                    style = MiuixTheme.textStyles.footnote2.copy(color = palette.onSurfaceContainerVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (single) item.documentation?.takeIf { it.isNotBlank() }?.let { CompletionSummary(it) }
    }
}

@Composable
private fun CompletionSummary(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text = text,
        modifier = modifier,
        style = MiuixTheme.textStyles.footnote1.copy(color = MiuixTheme.colorScheme.onSurfaceContainerVariant),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
