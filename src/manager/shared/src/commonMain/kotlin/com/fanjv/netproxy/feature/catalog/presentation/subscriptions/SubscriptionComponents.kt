package com.fanjv.netproxy.feature.catalog.presentation.subscriptions

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.feature.catalog.model.CatalogGroupSummary
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

@Composable
internal fun OverlayActionIcon(imageVector: androidx.compose.ui.graphics.vector.ImageVector, destructive: Boolean = false) {
    Icon(
        imageVector = imageVector,
        modifier = Modifier.size(22.dp),
        tint = if (destructive) colorScheme.error else colorScheme.onSurfaceVariantSummary,
        contentDescription = null
    )
}

@Composable
internal fun SectionLabel(text: String) {
    SmallTitle(
        text = text,
        insideMargin = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 0.dp)
    )
}

internal enum class SubscriptionUpdateStatus(val label: org.jetbrains.compose.resources.StringResource) {
    Updating(Res.string.subscription_update_in_progress),
    Failed(Res.string.subscription_update_failed),
    Expired(Res.string.subscription_expired),
    NeverUpdated(Res.string.subscription_never_updated),
}

private val activeProgressStages = setOf("download", "convert", "validate", "apply")

internal fun subscriptionBadge(
    subscription: CatalogGroupSummary,
    now: Long = kotlin.time.Clock.System.now().epochSeconds,
): SubscriptionUpdateStatus? {
    if (subscription.type != "subscription") return null
    val expire = subscription.usage?.expire ?: 0L
    return when {
        subscription.progress?.stage?.let(activeProgressStages::contains) == true -> SubscriptionUpdateStatus.Updating
        subscription.lastError.isNotBlank() -> SubscriptionUpdateStatus.Failed
        expire > 0 && expire <= now -> SubscriptionUpdateStatus.Expired
        subscription.lastSuccessAt.isBlank() -> SubscriptionUpdateStatus.NeverUpdated
        else -> null
    }
}
