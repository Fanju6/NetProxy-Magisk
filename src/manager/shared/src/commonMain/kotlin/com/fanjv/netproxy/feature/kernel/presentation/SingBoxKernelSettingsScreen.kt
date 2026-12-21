package com.fanjv.netproxy.feature.kernel.presentation


import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Document
import top.yukonga.miuix.kmp.symbol.toImageVector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.component.AdaptiveTopAppBar
import com.fanjv.netproxy.core.ui.component.AppSnackbarHost
import com.fanjv.netproxy.core.ui.component.BackIconButton
import com.fanjv.netproxy.core.ui.component.BlurredBar
import com.fanjv.netproxy.core.ui.component.CardItem
import com.fanjv.netproxy.core.ui.component.ContentStatus
import com.fanjv.netproxy.core.ui.component.TopBarMenuAction
import com.fanjv.netproxy.core.ui.component.TopBarMoreMenu
import com.fanjv.netproxy.core.ui.component.groupedCardSection
import com.fanjv.netproxy.core.ui.component.firstSectionTitleTopPadding
import com.fanjv.netproxy.core.ui.component.rememberAppSnackbarHostState
import com.fanjv.netproxy.core.ui.component.rememberBlurBackdrop
import com.fanjv.netproxy.navigation.LocalNavigator
import com.fanjv.netproxy.navigation.Route
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/** 主配置分区、本地规则和只读运行时共用配置工作台。 */
@Composable
fun SingBoxKernelSettingsScreen(
    viewModel: SingBoxConfigViewModel,
    onBack: () -> Unit,
) {
    val navigator = LocalNavigator.current
    val snackbarHostState = rememberAppSnackbarHostState()
    val coroutineScope = rememberCoroutineScope()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val scrollBehavior = MiuixScrollBehavior()
    val backdrop = rememberBlurBackdrop()

    LaunchedEffect(Unit) { viewModel.refreshDocuments() }

    val configDocuments = state.documents.filter {
        it.category == SingBoxDocumentCategory.Config
    }
    val runtimeDocuments = state.documents.filter {
        it.category == SingBoxDocumentCategory.Runtime
    }
    val checkSuccess = stringResource(Res.string.singbox_check_success)
    val checkFailed = stringResource(Res.string.singbox_check_failed)

    TopBarMoreMenu(
        actions = listOf(
                                TopBarMenuAction(
                                    text = stringResource(Res.string.restart_core),
                                    enabled = state.documents.isNotEmpty(),
                                    onClick = viewModel::restartService,
                                ),
                                TopBarMenuAction(
                                    text = stringResource(Res.string.singbox_check_all),
                                    enabled = state.documents.isNotEmpty(),
                                    onClick = {
                                        viewModel.checkConfig { success ->
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar(
                                                    message = if (success) checkSuccess else checkFailed,
                                                    withDismissAction = !success,
                                                    duration = if (success) {
                                                        SnackbarDuration.Short
                                                    } else {
                                                        SnackbarDuration.Long
                                                    }
                                                )
                                            }
                                        }
                                    },
                                ),
        ),
        contentDescription = stringResource(Res.string.more_actions),
    ) { moreButton ->
    Scaffold(
        snackbarHost = { AppSnackbarHost(snackbarHostState) },
        topBar = {
            BlurredBar(backdrop) {
                AdaptiveTopAppBar(
                    title = stringResource(Res.string.kernel_settings),
                    navigationIcon = { BackIconButton(onClick = onBack) },
                    scrollBehavior = scrollBehavior,
                    actions = { moreButton() },
                )
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
        ) {
            if (state.documents.isEmpty()) {
                ContentStatus(innerPadding, stringResource(
                    if (state.documentsError) Res.string.singbox_documents_load_failed else Res.string.singbox_documents_empty),
                    loading = state.isLoadingDocuments)
            } else {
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
                    if (configDocuments.isNotEmpty()) {
                        documentSection(
                            keyPrefix = "singbox_config",
                            title = { stringResource(Res.string.singbox_main_config) },
                            documents = configDocuments,
                            first = true,
                            onOpen = { navigator.push(Route.JsonEdit(it.id)) },
                        )
                    }
                    if (runtimeDocuments.isNotEmpty()) {
                        documentSection(
                            keyPrefix = "singbox_runtime",
                            title = { stringResource(Res.string.singbox_runtime_configs) },
                            documents = runtimeDocuments,
                            first = configDocuments.isEmpty(),
                            onOpen = { navigator.push(Route.JsonEdit(it.id)) },
                        )
                    }
                    item { Spacer(Modifier.height(80.dp)) }
                }
            }
        }
    }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.documentSection(
    keyPrefix: String,
    title: @Composable () -> String,
    documents: List<SingBoxDocument>,
    first: Boolean,
    onOpen: (SingBoxDocument) -> Unit,
) {
    groupedCardSection(
        keyPrefix = keyPrefix,
        title = title,
        titleTopPadding = if (first) firstSectionTitleTopPadding else 20.dp,
        items = documents.map { document ->
            CardItem(document.id) {
                ArrowPreference(
                    title = documentTitle(document),
                    summary = documentSummary(document),
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Symbol.Document.toImageVector(),
                            contentDescription = null,
                            modifier = Modifier.padding(end = 6.dp),
                            tint = colorScheme.onBackground,
                        )
                    },
                    onClick = { onOpen(document) },
                )
            }
        },
    )
}

@Composable
fun documentTitle(document: SingBoxDocument): String = when (
    if (document.id == "inbound" || document.id.startsWith("inbound/")) document.id
    else document.section.ifEmpty { document.id }
) {
    "inbound" -> stringResource(Res.string.inbound_full_json)
    "inbound/backend" -> stringResource(Res.string.inbound_backend)
    "inbound/root_policy" -> stringResource(Res.string.inbound_root_processes)
    "inbound/ebpf" -> stringResource(Res.string.ebpf_core_settings)
    "inbound/tun" -> stringResource(Res.string.tun_settings)
    "singbox/config.json" -> stringResource(Res.string.singbox_document_full)
    "outbounds" -> stringResource(Res.string.singbox_document_outbounds)
    "log" -> stringResource(Res.string.singbox_document_log)
    "experimental" -> stringResource(Res.string.singbox_document_experimental)
    "dns" -> stringResource(Res.string.singbox_document_dns)
    "inbounds" -> stringResource(Res.string.singbox_document_inbounds)
    "providers" -> stringResource(Res.string.singbox_document_providers)
    "endpoints" -> stringResource(Res.string.singbox_document_endpoints)
    "ntp" -> stringResource(Res.string.singbox_document_ntp)
    "certificate" -> stringResource(Res.string.singbox_document_certificate)
    "certificate_providers" -> stringResource(Res.string.singbox_document_certificate_providers)
    "network_namespaces" -> stringResource(Res.string.singbox_document_network_namespaces)
    "route" -> stringResource(Res.string.singbox_document_route)
    "http_clients" -> stringResource(Res.string.singbox_document_http_clients)
    "services" -> stringResource(Res.string.singbox_document_services)
    else -> document.filename
}

@Composable
private fun documentSummary(document: SingBoxDocument): String {
    val description = when (document.section.ifEmpty { document.id }) {
        "singbox/config.json" -> stringResource(Res.string.singbox_document_full_summary)
        "outbounds" -> stringResource(Res.string.singbox_document_outbounds_summary)
        "log" -> stringResource(Res.string.singbox_document_log_summary)
        "experimental" -> stringResource(Res.string.singbox_document_experimental_summary)
        "dns" -> stringResource(Res.string.singbox_document_dns_summary)
        "inbounds" -> stringResource(Res.string.singbox_document_inbounds_summary)
        "providers" -> stringResource(Res.string.singbox_document_providers_summary)
        "endpoints" -> stringResource(Res.string.singbox_document_endpoints_summary)
        "ntp" -> stringResource(Res.string.singbox_document_ntp_summary)
        "certificate" -> stringResource(Res.string.singbox_document_certificate_summary)
        "certificate_providers" -> stringResource(Res.string.singbox_document_certificate_providers_summary)
        "network_namespaces" -> stringResource(Res.string.singbox_document_network_namespaces_summary)
        "route" -> stringResource(Res.string.singbox_document_route_summary)
        "http_clients" -> stringResource(Res.string.singbox_document_http_clients_summary)
        "services" -> stringResource(Res.string.singbox_document_services_summary)
        else -> when (document.category) {
            SingBoxDocumentCategory.Runtime -> stringResource(Res.string.singbox_document_runtime_summary)
            SingBoxDocumentCategory.Config -> stringResource(Res.string.singbox_document_custom_summary)
            SingBoxDocumentCategory.Inbound -> stringResource(Res.string.inbound_full_json)
        }
    }
    return if (document.editable) {
        "${document.filename} · $description"
    } else {
        "${document.filename} · ${stringResource(Res.string.read_only)} · $description"
    }
}
