package com.fanjv.netproxy.core.module

import kotlinx.coroutines.flow.Flow

interface ServiceControl {
    suspend fun status(): ServiceStatusSnapshot
    fun observe(): Flow<Result<ServiceStatusSnapshot>>
    suspend fun action(action: String)
    suspend fun setMode(mode: String)
}
