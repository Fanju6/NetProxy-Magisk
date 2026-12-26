package com.fanjv.netproxy.feature.activity.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.feature.activity.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class RequestsViewModel(private val repository: ActivityRepository) : ViewModel() {
    val connections = repository.connections.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), null)
    suspend fun disconnect(id: String?) = repository.disconnect(id)
}

internal data class UsageState(val query: UsageQuery = UsageQuery(), val report: Usage? = null, val failed: Boolean = false)

internal class UsageViewModel(private val repository: ActivityRepository) : ViewModel() {
    private val query = MutableStateFlow(UsageQuery())
    val requested = query.asStateFlow()
    private val refresh = MutableStateFlow(0)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val reports = combine(query, refresh) { current, _ -> current }.flatMapLatest { current ->
        flow {
            // 标签立即响应，日期、图表和排行等同一份报表到达后再一起替换。
            while (true) {
                val usage = try {
                    repository.usage(current)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emit(UsageState(current, failed = true))
                    break
                }
                emit(UsageState(current, usage))
                if (!usage.enabled || current.offset > 0) break
                delay(5_000)
            }
        }
    }.shareIn(viewModelScope, SharingStarted.WhileSubscribed(0, 0), replay = 1)

    // 详情和总榜共用一次轮询。详情打开时，底层列表保留最后一份未筛选的报表。
    val overview = reports.filter { it.query.filter == null }
    val details = reports.filter { it.query.filter != null }

    fun show(value: UsageQuery) { query.value = value }
    fun reload() { refresh.update { it + 1 } }
    suspend fun record(enabled: Boolean) { repository.record(enabled); reload() }
    suspend fun clearUsage() { repository.clear(); show(UsageQuery()); reload() }
}
