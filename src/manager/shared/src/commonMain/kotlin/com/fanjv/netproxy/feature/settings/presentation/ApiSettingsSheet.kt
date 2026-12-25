package com.fanjv.netproxy.feature.settings.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.ui.component.*
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.feature.settings.model.ApiSettings
import com.fanjv.netproxy.feature.settings.model.HostApi
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ApiSettingsSheet(
    original: HostApi,
    save: suspend (ApiSettings) -> ApiConnection?,
    onDismiss: (ApiConnection?) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(original.initial) }
    var visible by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf<ApiConnection?>(null) }
    var error by remember { mutableStateOf("") }
    val dismiss = { if (!saving) visible = false }
    AppBottomSheet(
        show = visible, title = stringResource(Res.string.host_api),
        allowDismiss = !saving, onDismissRequest = dismiss, onDismissFinished = { onDismiss(retry) },
        startAction = {
            AppBarButton(onClick = dismiss, enabled = !saving) {
                Icon(MiuixIcons.Symbol.Close1.toImageVector(), stringResource(Res.string.common_cancel))
            }
        },
    ) {
        val focus = LocalFocusManager.current
        val message = when {
            !draft.validPort -> stringResource(Res.string.api_port_invalid)
            !draft.validSecret -> stringResource(Res.string.module_secret_invalid)
            else -> error
        }
        Column(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SwitchPreference(title = stringResource(Res.string.api_lan), summary = stringResource(Res.string.api_lan_hint),
                    checked = draft.lan, enabled = !saving, onCheckedChange = { draft = draft.copy(lan = it); error = "" })
                GlassTextField(value = draft.port, onValueChange = { draft = draft.copy(port = it); error = "" },
                    label = stringResource(Res.string.api_port), colors = dialogTextFieldColors(!draft.validPort),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true, enabled = !saving, modifier = Modifier.fillMaxWidth())
                GlassTextField(value = draft.secret, onValueChange = { draft = draft.copy(secret = it); error = "" },
                    label = stringResource(Res.string.module_secret), colors = dialogTextFieldColors(!draft.validSecret),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(), singleLine = true,
                    enabled = !saving, modifier = Modifier.fillMaxWidth())
                GlassTextField(value = draft.origins, onValueChange = { draft = draft.copy(origins = it); error = "" },
                    label = stringResource(Res.string.api_origins), colors = dialogTextFieldColors(),
                    enabled = !saving, maxLines = 4, singleLine = false, modifier = Modifier.fillMaxWidth())
                Text(stringResource(Res.string.api_origins_hint), style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
            if (message.isNotEmpty()) Text(message, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error)
            AppDialogButton(text = stringResource(if (saving) Res.string.routing_saving else Res.string.save_text),
                modifier = Modifier.fillMaxWidth(), role = DialogActionRole.Primary,
                enabled = visible && !saving && draft.validPort && draft.validSecret && draft != original.initial,
                onClick = {
                    if (saving) return@AppDialogButton
                    focus.clearFocus()
                    saving = true
                    error = ""
                    scope.launch {
                        try {
                            retry = save(draft)
                            visible = false
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.userMessage()
                        } finally {
                            saving = false
                        }
                    }
                })
        }
    }
}

// 重新绑定监听端口时只重试读取 /info，不重复写入配置。
internal suspend fun confirmConnection(next: ApiConnection, connect: suspend (ApiConnection) -> Unit): Boolean {
    repeat(2) { attempt ->
        try {
            connect(next)
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (attempt != 0 || e !is ModuleApiException || e.resultCode != "api.connection_failed") return false
            delay(300)
        }
    }
    return false
}
