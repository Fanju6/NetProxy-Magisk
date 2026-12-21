package com.fanjv.netproxy.core.api

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException

internal fun androidConnectionStore(context: Context): ConnectionStore {
    val file = AtomicFile(File(context.noBackupFilesDir, "module-http.json"))
    return ConnectionStore(
        readContent = {
            val input = try { file.openRead() } catch (_: FileNotFoundException) { null }
            input?.use { it.bufferedReader().readText() }
        },
        persistContent = { content ->
            val output = file.startWrite()
            try {
                output.write(content.toByteArray(Charsets.UTF_8))
                file.finishWrite(output)
            } catch (error: Throwable) {
                file.failWrite(output)
                throw error
            }
        },
    )
}
