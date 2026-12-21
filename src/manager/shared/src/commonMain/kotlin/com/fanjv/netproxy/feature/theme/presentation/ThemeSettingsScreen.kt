package com.fanjv.netproxy.feature.theme.presentation

import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Wallpaper
import top.yukonga.miuix.kmp.icon.symbol.HighlighterPen
import top.yukonga.miuix.kmp.icon.symbol.ThemeCategories
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.ScreenSize
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.core.ui.component.AdaptiveTopAppBar
import com.fanjv.netproxy.core.ui.component.BackIconButton
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.groupedCardItems
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.core.ui.theme.AppThemeDefaults
import com.fanjv.netproxy.core.ui.theme.keyColorOptions
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.shared.resources.*
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import com.fanjv.netproxy.core.ui.component.AppDropdown as OverlayDropdownPreference

/** 外观页：预览、配色与界面缩放。 */
@Composable
fun ThemeSettingsScreen(
    viewModel: ThemeControls
) {
    val navigator = LocalNavigator.current
    val theme by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()

    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(Res.string.settings_theme),
                    navigationIcon = { BackIconButton(onClick = { navigator.pop() }) },
                    scrollBehavior = scrollBehavior
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal)
    ) { innerPadding ->
        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxHeight()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .padding(horizontal = 12.dp),
                contentPadding = innerPadding,
                overscrollEffect = null,
            ) {
                item(key = "theme_preview") {
                    ThemePreviewCard()
                }

                groupedCardItems(
                    keyPrefix = "theme_monet",
                    outerTopPadding = 0.dp,
                    items = buildList {
                        add(CardItem("enabled") {
                            SwitchPreference(
                                title = stringResource(Res.string.settings_monet),
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.Wallpaper.toImageVector(),
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground
                                    )
                                },
                                checked = theme.miuixMonet,
                                onCheckedChange = viewModel::setMiuixMonet
                            )
                        })
                        if (theme.miuixMonet) {
                            add(CardItem("keyColor") {
                                val colorItems = listOf(
                                    stringResource(Res.string.settings_key_color_default),
                                    stringResource(Res.string.color_red),
                                    stringResource(Res.string.color_pink),
                                    stringResource(Res.string.color_purple),
                                    stringResource(Res.string.color_deep_purple),
                                    stringResource(Res.string.color_indigo),
                                    stringResource(Res.string.color_blue),
                                    stringResource(Res.string.color_cyan),
                                    stringResource(Res.string.color_teal),
                                    stringResource(Res.string.color_green),
                                    stringResource(Res.string.color_yellow),
                                    stringResource(Res.string.color_amber),
                                    stringResource(Res.string.color_orange),
                                    stringResource(Res.string.color_brown),
                                    stringResource(Res.string.color_blue_grey),
                                    stringResource(Res.string.color_sakura),
                                )
                                val colorValues = listOf(0) + keyColorOptions
                                OverlayDropdownPreference(
                                    title = stringResource(Res.string.settings_key_color),
                                    items = colorItems,
                                    startAction = {
                                        Icon(
                                        MiuixIcons.Symbol.HighlighterPen.toImageVector(),
                                            modifier = Modifier.padding(end = 6.dp),
                                            contentDescription = null,
                                            tint = colorScheme.onBackground
                                        )
                                    },
                                    selectedIndex = colorValues.indexOf(theme.keyColor)
                                        .takeIf { it >= 0 } ?: 0,
                                    onSelectedIndexChange = { index ->
                                        viewModel.setKeyColor(colorValues[index])
                                    }
                                )
                            })
                            if (theme.keyColor != 0) {
                                add(CardItem("colorStyle") {
                                    val styles = ThemePaletteStyle.entries
                                    OverlayDropdownPreference(
                                        title = stringResource(Res.string.settings_color_style),
                                        items = styles.map { it.name },
                                        startAction = {
                                            Icon(
                                        MiuixIcons.Symbol.ThemeCategories.toImageVector(),
                                                modifier = Modifier.padding(end = 6.dp),
                                                contentDescription = null,
                                                tint = colorScheme.onBackground
                                            )
                                        },
                                        selectedIndex = styles.indexOfFirst { it.name == theme.colorStyle }
                                            .coerceAtLeast(0),
                                        onSelectedIndexChange = { index ->
                                            viewModel.setColorStyle(styles[index].name)
                                        }
                                    )
                                })
                                add(CardItem("colorSpec") {
                                    val style = ThemePaletteStyle.entries.firstOrNull { it.name == theme.colorStyle }
                                        ?: AppThemeDefaults.paletteStyle
                                    val specs = when (style) {
                                        ThemePaletteStyle.Cmf -> listOf("Spec2026")
                                        ThemePaletteStyle.TonalSpot, ThemePaletteStyle.Neutral,
                                        ThemePaletteStyle.Vibrant, ThemePaletteStyle.Expressive ->
                                            ThemeColorSpec.entries.map { it.name }
                                        else -> listOf(ThemeColorSpec.Spec2021.name)
                                    }
                                    OverlayDropdownPreference(
                                        title = stringResource(Res.string.settings_color_spec),
                                        items = specs,
                                        enabled = specs.size > 1,
                                        startAction = {
                                            Icon(
                                        MiuixIcons.Symbol.Theme.toImageVector(),
                                                modifier = Modifier.padding(end = 6.dp),
                                                contentDescription = null,
                                                tint = colorScheme.onBackground
                                            )
                                        },
                                        selectedIndex = specs.indexOf(theme.colorSpec).coerceAtLeast(0),
                                        onSelectedIndexChange = { index ->
                                            viewModel.setColorSpec(specs[index])
                                        }
                                    )
                                })
                            }
                        }
                    },
                )

                groupedCardItems(
                    keyPrefix = "theme_appearance",
                    outerTopPadding = 12.dp,
                    items = listOf(
                        CardItem("pageScale") {
                            var sliderValue by remember(theme.pageScale) { mutableFloatStateOf(theme.pageScale) }
                            val showPageScalePanel = rememberSaveable { mutableStateOf(false) }
                            ArrowPreference(
                                title = stringResource(Res.string.settings_page_scale),
                                summary = stringResource(Res.string.settings_page_scale_summary),
                                startAction = {
                                    Icon(
                                        MiuixIcons.Symbol.ScreenSize.toImageVector(),
                                        modifier = Modifier.padding(end = 6.dp),
                                        contentDescription = null,
                                        tint = colorScheme.onBackground
                                    )
                                },
                                endActions = {
                                    Text(
                                        text = "${kotlin.math.round(sliderValue * 100).toInt()}%",
                                        color = colorScheme.onSurfaceVariantActions,
                                    )
                                },
                                onClick = { showPageScalePanel.value = !showPageScalePanel.value },
                                holdDownState = showPageScalePanel.value,
                                bottomAction = {
                                    Slider(
                                        value = sliderValue,
                                        onValueChange = {
                                            sliderValue = it
                                        },
                                        onValueChangeFinished = {
                                            viewModel.setPageScale(sliderValue)
                                        },
                                        valueRange = 0.8f..1.1f,
                                        showKeyPoints = true,
                                        keyPoints = listOf(0.8f, 0.9f, 1f, 1.1f),
                                        magnetThreshold = 0.01f,
                                        hapticEffect = SliderDefaults.SliderHapticEffect.Step,
                                    )
                                },
                            )
                        },
                    ),
                )
                item {
                    Spacer(
                        Modifier.height(
                            WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() +
                                    WindowInsets.captionBar.asPaddingValues()
                                        .calculateBottomPadding() +
                                    12.dp
                        )
                    )
                }
            }
        }
    }
}
