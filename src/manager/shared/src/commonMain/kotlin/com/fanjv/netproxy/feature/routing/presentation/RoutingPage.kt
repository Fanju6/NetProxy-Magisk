package com.fanjv.netproxy.feature.routing.presentation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.AdaptiveTopAppBar
import com.fanjv.netproxy.core.ui.component.BackIconButton
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.appBarOverscroll
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.feature.routing.model.RuleTarget
import com.fanjv.netproxy.feature.routing.model.RuleField
import com.fanjv.netproxy.feature.routing.model.RuleInputError
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
internal fun RoutingPage(
    title: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    val scroll = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()
    Scaffold(
        topBar = {
            BlurredBar(backdrop) {
                AdaptiveTopAppBar(
                    title = title,
                    navigationIcon = { BackIconButton(onClick = onBack) },
                    scrollBehavior = scroll,
                    actions = actions,
                )
            }
        },
        contentWindowInsets = WindowInsets.systemBars.add(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
    ) { padding ->
        val direction = LocalLayoutDirection.current
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().then(if (backdrop == null) Modifier else Modifier.layerBackdrop(backdrop))
                .imePadding().scrollEndHaptic().appBarOverscroll(scroll).nestedScroll(scroll.nestedScrollConnection),
            contentPadding = PaddingValues(
                top = padding.calculateTopPadding(),
                start = padding.calculateStartPadding(direction) + 12.dp,
                end = padding.calculateEndPadding(direction) + 12.dp,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            overscrollEffect = null,
            content = content,
        )
    }
}

@Composable
internal fun RoutingError(
    file: RuleFileState,
    state: RoutingRulesState,
    onReload: () -> Unit,
    backToList: Boolean = false,
    reloadTitle: org.jetbrains.compose.resources.StringResource? = null,
) {
    val message = if (file.invalidDocument) stringResource(Res.string.routing_invalid_document)
        else file.error.ifBlank { stringResource(Res.string.routing_read_failed) }
    Text(message, Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        color = MiuixTheme.colorScheme.error, style = MiuixTheme.textStyles.body2)
    if (file.requiresReload) ArrowPreference(
        title = stringResource(reloadTitle ?: when {
            backToList -> Res.string.routing_back_to_list
            state.draft != null || state.deleting != null -> Res.string.routing_reload_draft
            else -> Res.string.inbound_reload
        }),
        enabled = !state.isLoading && !state.isSaving,
        onClick = onReload,
    )
}

internal fun RuleTarget.title(): org.jetbrains.compose.resources.StringResource = when (this) {
    RuleTarget.Proxy -> Res.string.routing_proxy
    RuleTarget.Direct -> Res.string.routing_direct
    RuleTarget.Block -> Res.string.routing_block
    RuleTarget.Policy -> Res.string.routing_policy_target
}

internal fun RuleField.title(): org.jetbrains.compose.resources.StringResource = when (this) {
    RuleField.DomainSuffix -> Res.string.routing_domain_suffix
    RuleField.Domain -> Res.string.routing_domain
    RuleField.DomainKeyword -> Res.string.routing_domain_keyword
    RuleField.DomainRegex -> Res.string.routing_domain_regex
    RuleField.IpCidr -> Res.string.routing_ip_cidr
    RuleField.Port -> Res.string.routing_port
    RuleField.PortRange -> Res.string.routing_port_range
    RuleField.ProcessName -> Res.string.routing_process_name
    RuleField.ProcessPath -> Res.string.routing_process_path
    RuleField.PackageName -> Res.string.routing_app_condition
}

internal fun RuleField.hint(): org.jetbrains.compose.resources.StringResource = when (this) {
    RuleField.DomainSuffix -> Res.string.routing_domain_suffix_hint
    RuleField.Domain -> Res.string.routing_domain_hint
    RuleField.DomainKeyword -> Res.string.routing_domain_keyword_hint
    RuleField.DomainRegex -> Res.string.routing_domain_regex_hint
    RuleField.IpCidr -> Res.string.routing_ip_cidr_hint
    RuleField.Port -> Res.string.routing_port_hint
    RuleField.PortRange -> Res.string.routing_port_range_hint
    RuleField.ProcessName -> Res.string.routing_process_name_hint
    RuleField.ProcessPath -> Res.string.routing_process_path_hint
    RuleField.PackageName -> Res.string.routing_package_name_hint
}

internal fun RuleInputError.message(): org.jetbrains.compose.resources.StringResource = when (this) {
    RuleInputError.Empty -> Res.string.routing_error_empty
    RuleInputError.Domain -> Res.string.routing_error_domain
    RuleInputError.Port -> Res.string.routing_error_port
    RuleInputError.PortRange -> Res.string.routing_error_port_range
    RuleInputError.PackageName -> Res.string.routing_error_package_name
}
