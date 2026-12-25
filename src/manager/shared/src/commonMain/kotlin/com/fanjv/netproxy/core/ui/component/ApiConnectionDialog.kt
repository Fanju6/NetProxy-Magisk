package com.fanjv.netproxy.core.ui.component

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.api.ApiConnection
import com.fanjv.netproxy.core.ui.userMessage
import com.fanjv.netproxy.shared.resources.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.glass.GlassTextField as TextField
import top.yukonga.miuix.kmp.basic.Text

@Composable
fun ApiConnectionDialog(
    show: Boolean,
    readConnection: suspend () -> ApiConnection,
    connect: suspend (ApiConnection) -> Unit,
    remote: Boolean = false,
    editHost: Boolean = false,
    onDismiss: () -> Unit,
) {
    var address by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }
    var request by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf("") }
    val invalidAddress = stringResource(if (remote) Res.string.web_connection_invalid else Res.string.module_address_invalid)
    val invalidSecret = stringResource(Res.string.module_secret_invalid)
    val scope = rememberCoroutineScope()
    val title = stringResource(if (editHost) Res.string.host_api else Res.string.module_reconnect)
    val disconnected = stringResource(Res.string.web_connection_failed)
    val unauthorized = stringResource(Res.string.module_key_rejected)
    val dismiss = { request?.cancel(); onDismiss() }
    LaunchedEffect(show) {
        loaded = false
        error = ""
        if (show) {
            val saved = readConnection()
            address = saved.address
            secret = saved.secret
            loaded = true
        } else {
            secret = ""
        }
    }
    AppBottomSheet(show, title, dismiss) {
        Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(colors = dialogTextFieldColors(error.isNotBlank()), value = address, onValueChange = { address = it; error = "" },
                label = stringResource(if (editHost) Res.string.host_listen else if (remote) Res.string.web_api_address else Res.string.module_address),
                singleLine = true, enabled = loaded && !connecting,
                modifier = Modifier.fillMaxWidth())
            TextField(colors = dialogTextFieldColors(error.isNotBlank()), value = secret, onValueChange = { secret = it; error = "" },
                label = stringResource(Res.string.module_secret), singleLine = true, enabled = loaded && !connecting,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth())
            if (editHost) Text(stringResource(Res.string.host_api_hint), style = top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.footnote1)
            if (error.isNotEmpty()) Text(error, style = top.yukonga.miuix.kmp.theme.MiuixTheme.textStyles.footnote1,
                color = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppDialogButton(platformSystemLabel("cancel"), modifier = Modifier.weight(1f), onClick = dismiss)
                AppDialogButton(stringResource(if (editHost) Res.string.save_text else if (connecting) Res.string.module_connecting else Res.string.module_reconnect),
                    modifier = Modifier.weight(1f), enabled = loaded && !connecting && address.isNotBlank(),
                    role = DialogActionRole.Primary, onClick = {
                        if (!ApiConnection.isValidSecret(secret)) {
                            error = invalidSecret
                            return@AppDialogButton
                        }
                        connecting = true
                        error = ""
                        request = scope.launch {
                            try { connect(ApiConnection(address.trim(), secret)); onDismiss() }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (failure: Exception) {
                                error = when {
                                    failure is IllegalArgumentException -> invalidAddress
                                    failure is ModuleApiException && failure.resultCode == "api.unauthorized" -> unauthorized
                                    remote && failure is ModuleApiException && failure.resultCode == "api.connection_failed" -> disconnected
                                    else -> failure.userMessage()
                                }
                            }
                            finally { connecting = false; request = null }
                        }
                    })
            }
        }
    }
}
