package com.fanjv.netproxy.feature.routing.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.R
import com.fanjv.netproxy.core.di.netProxyViewModel
import com.fanjv.netproxy.core.ui.component.AppBarButton
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.ContentStatus
import com.fanjv.netproxy.core.ui.component.groupedCardSection
import com.fanjv.netproxy.core.ui.component.firstSectionTitleTopPadding
import androidx.compose.runtime.key
import com.fanjv.netproxy.feature.routing.model.MAIN_CONFIG
import com.fanjv.netproxy.feature.routing.model.RuleTarget
import com.fanjv.netproxy.feature.routing.model.RuleField
import com.fanjv.netproxy.feature.routing.model.SimpleRule
import com.fanjv.netproxy.feature.routing.model.policyRule
import com.fanjv.netproxy.feature.routing.model.simpleRule
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal enum class RuleSection(val title: Int) {
    Apps(R.string.routing_section_apps),
    Address(R.string.routing_section_address),
    Advanced(R.string.routing_section_advanced),
}

internal data class RuleListEntry(val identity: RuleIdentity, val match: SimpleRule?, val policyTag: String?)

internal fun RoutingRulesState.groupedRules(): Map<RuleSection, List<RuleListEntry>> = rules.map { identity ->
    val rule = file.document!!.rules[identity.index]
    val policy = rule.policyRule()
    RuleListEntry(identity, policy?.second ?: rule.simpleRule(), policy?.first?.takeIf { identity.target == RuleTarget.Policy })
}.groupBy {
    when (it.match?.field) {
        null -> RuleSection.Advanced
        RuleField.PackageName -> RuleSection.Apps
        else -> RuleSection.Address
    }
}

@Composable
internal fun RoutingRulesScreen(onBack: () -> Unit, viewModel: RoutingRulesViewModel = netProxyViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val navigator = LocalNavigator.current
    val groups = remember(state.file) { state.groupedRules() }
    val hasAppRules = RuleSection.Apps in groups
    val customOrder = state.file.document?.let { it.automaticInsertion == null } == true
    val appNames by produceState(emptyMap<String, String>(), viewModel, hasAppRules) {
        value = if (hasAppRules) {
            try {
                viewModel.installedApps().associate { it.packageName to it.label }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                emptyMap()
            }
        } else emptyMap()
    }
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    RoutingPage(
        title = stringResource(R.string.routing_rules),
        onBack = onBack,
        actions = {
            AppBarButton(onClick = { viewModel.openEditor(null, null) }, enabled = state.canAdd) {
                Icon(MiuixIcons.Symbol.Add.toImageVector(), stringResource(R.string.routing_add))
            }
        },
    ) {
        if (!state.hasDocuments && (state.isLoading || !state.file.requiresReload)) {
            item("loading") {
                ContentStatus(PaddingValues(0.dp), "", loading = true, modifier = Modifier.fillParentMaxHeight())
            }
        }
        if (state.isEmpty && !customOrder) item("empty") {
            Column(
                Modifier.fillParentMaxHeight().fillMaxWidth().padding(horizontal = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Text(stringResource(R.string.routing_empty), style = MiuixTheme.textStyles.body1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
                Text(stringResource(R.string.routing_empty_hint), style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary, textAlign = TextAlign.Center)
            }
        }
        if (state.showPageError) {
            item("error") {
                val file = state.file
                RoutingError(file, state, onReload = { viewModel.refresh() })
                if (file.invalidDocument) ArrowPreference(
                    title = stringResource(R.string.routing_raw),
                    onClick = { navigator.push(Route.JsonEdit(MAIN_CONFIG)) },
                    enabled = !state.isLoading,
                )
            }
        }
        var firstSection = true
        for (section in RuleSection.entries) {
            val rows = groups[section].orEmpty().map { entry ->
                val (target, index) = entry.identity
                CardItem("${target.tag}:$index") {
                    val match = entry.match
                    val value = match?.values?.first()
                    val appName = if (match?.field == RuleField.PackageName) value?.let(appNames::get) else null
                    ArrowPreference(
                        title = (appName ?: value)?.take(100) ?: stringResource(R.string.routing_advanced),
                        summary = listOfNotNull(
                            entry.policyTag ?: stringResource(target.title()),
                            if (section != RuleSection.Apps) match?.field?.let { stringResource(it.title()) } else value?.takeIf { appName != null && appName != it },
                            match?.values?.size?.takeIf { it > 1 }?.let { stringResource(R.string.routing_values_count, it) },
                        ).joinToString(" · "),
                        enabled = state.editable,
                        onClick = { viewModel.openEditor(entry.identity, state.file.revision) },
                    )
                }
            }
            val items = if (section == RuleSection.Advanced && customOrder) rows + CardItem("native") {
                ArrowPreference(
                    title = stringResource(R.string.routing_raw),
                    summary = stringResource(R.string.routing_advanced_hint),
                    onClick = { navigator.push(Route.JsonEdit(MAIN_CONFIG)) },
                )
            } else rows
            if (items.isNotEmpty()) {
                groupedCardSection(section.name, { stringResource(section.title) }, items,
                    titleTopPadding = if (firstSection) firstSectionTitleTopPadding else 20.dp)
                firstSection = false
            }
        }
    }
    state.editor?.let { editor ->
        key(editor.session) {
            RoutingRuleEditorSheet(state, viewModel, onEditJson = { navigator.push(Route.JsonEdit(MAIN_CONFIG)) })
        }
    }
}
