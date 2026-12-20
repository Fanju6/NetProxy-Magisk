package com.fanjv.netproxy.feature.inbound.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.NetworkInterface
import java.util.Collections

internal actual suspend fun localInterfaceNames(): List<String> = withContext(Dispatchers.IO) {
    NetworkInterface.getNetworkInterfaces()?.let { Collections.list(it).map { network -> network.name }.sorted() }.orEmpty()
}
