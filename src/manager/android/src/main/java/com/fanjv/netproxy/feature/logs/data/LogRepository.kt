package com.fanjv.netproxy.feature.logs.data

import android.content.Context
import com.fanjv.netproxy.BuildConfig
import com.fanjv.netproxy.core.api.NetProxyApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/** 日志读取、清理和诊断包导出的模块数据入口。 */
internal class LogRepository(
    private val client: NetProxyApiClient,
    private val reportsDir: File
) : ModuleLogRepository(client) {
    constructor(client: NetProxyApiClient, context: Context) :
        this(client, File(context.applicationContext.cacheDir, "reports"))

    suspend fun export(outputPath: String): String {
        client.download("/diagnostics/export", mapOf("manager_version" to BuildConfig.VERSION_NAME,
            "manager_version_code" to BuildConfig.VERSION_CODE.toString()), File(outputPath))
        return outputPath
    }

    suspend fun createReport(): File {
        var target: File? = null
        try {
            return withContext(Dispatchers.IO) { createReportFile().also { target = it } }
        } catch (error: Throwable) {
            target?.delete()
            throw error
        }
    }

    private suspend fun createReportFile(): File {
        check(reportsDir.mkdirs() || reportsDir.isDirectory) { "无法创建诊断包目录" }
        // 分享接收方可能稍后才读取，报告保留一天；保存副本由调用方立即删除。
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1_000L
        reportsDir.listFiles()?.filter { it.name.startsWith("NetProxy_Logs_") && it.lastModified() < cutoff }
            ?.forEach(File::delete)
        val target = File.createTempFile("NetProxy_Logs_", ".tar.gz", reportsDir)
        try {
            export(target.absolutePath)
            if (!target.isFile || target.length() == 0L) {
                throw IOException("诊断包导出后为空")
            }
            return target
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
    }

}
