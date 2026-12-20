package com.fanjv.netproxy.feature.logs.presentation

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import org.jetbrains.compose.resources.stringResource
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.feature.logs.data.LogRepository

@Composable
internal fun androidReportActions(
    repository: LogRepository,
    showMessage: (String, Boolean) -> Unit,
): LogReportActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sendLogTitle = stringResource(Res.string.send_log)
    val logSavedMessage = stringResource(Res.string.log_saved)
    val saveLocationFailed = stringResource(Res.string.log_save_location_failed)
    val saveEmptyFailed = stringResource(Res.string.log_save_empty_failed)
    val saveFailed = stringResource(Res.string.log_save_failed)
    val shareFailed = stringResource(Res.string.log_share_failed)
    val exportFailed = stringResource(Res.string.log_export_failed)
    val shareFailedDetail = stringResource(Res.string.log_share_failed_detail)

    // 导出保存启动器
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/gzip")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val logFile = repository.createReport()
                    try {
                        val descriptor = context.contentResolver.openFileDescriptor(uri, "rwt")
                            ?: error(saveLocationFailed)
                        val copiedBytes =
                            ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use { output ->
                                logFile.inputStream().use { input ->
                                    input.copyTo(output).also { output.flush() }
                                }
                            }
                        check(copiedBytes == logFile.length() && copiedBytes > 0L) {
                            saveEmptyFailed
                        }
                    } finally {
                        logFile.delete()
                    }
                }
                showMessage(logSavedMessage, false)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                showMessage(e.message ?: saveFailed, true)
            }
        }
    }

    fun shareLogs() {
        scope.launch {
            try {
                val logFile = withContext(Dispatchers.IO) { repository.createReport() }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", logFile)
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/gzip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(sendLogTitle, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, sendLogTitle))
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                showMessage(e.message ?: shareFailedDetail.format(shareFailed), true)
            }
        }
    }

    fun saveLogs() {
        try {
            val timestamp = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
                .format(java.time.LocalDateTime.now())
            exportLauncher.launch("NetProxy_Logs_$timestamp.tar.gz")
        } catch (e: Exception) {
            showMessage(exportFailed.format(e.message ?: saveFailed), true)
        }
    }

    return LogReportActions(save = ::saveLogs, share = ::shareLogs)
}
