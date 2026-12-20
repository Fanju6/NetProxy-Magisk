package com.fanjv.netproxy.feature.about.presentation

import androidx.compose.runtime.Immutable

@Immutable
data class AboutUiState(
    val title: String,
    val appName: String,
    val versionName: String,
    val links: List<AboutLink>,
)

@Immutable
data class AboutScreenActions(
    val onBack: () -> Unit,
    val onOpenLink: (String) -> Unit,
)

@Immutable
data class AboutLink(
    val label: String,
    val url: String,
)
