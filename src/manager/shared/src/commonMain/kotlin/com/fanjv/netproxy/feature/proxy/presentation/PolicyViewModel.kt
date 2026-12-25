package com.fanjv.netproxy.feature.proxy.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.toUiText
import com.fanjv.netproxy.feature.proxy.data.PolicyDelayStore
import com.fanjv.netproxy.feature.proxy.data.PolicyDelays
import com.fanjv.netproxy.feature.proxy.data.PolicyGroup
import com.fanjv.netproxy.feature.proxy.data.PolicyMember
import com.fanjv.netproxy.feature.proxy.data.PolicyRepository
import com.fanjv.netproxy.feature.proxy.data.PolicySnapshot
import com.fanjv.netproxy.core.config.policyGroupTypes
import com.fanjv.netproxy.feature.proxy.data.withRuntime
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PolicyData(
    val configured: PolicySnapshot? = null,
    val runtime: PolicySnapshot? = null,
    val runtimeConfirmed: Boolean = runtime != null,
    val runtimeUnavailable: Boolean = false,
    val delays: PolicyDelays = PolicyDelays(),
) {
    val snapshot: PolicySnapshot? by lazy {
        configured?.withRuntime(runtime.takeUnless { runtimeUnavailable }) { tag, member ->
            if (runtimeConfirmed && delays.coreIdentity == runtime?.coreIdentity) {
                delays.groups[tag]?.get(member.tag) ?: member.delay.coerceAtLeast(0)
            } else 0
        }
    }
}

data class PolicyState(
    val data: PolicyData = PolicyData(),
    val refreshing: Boolean = false,
    val stale: Boolean = false,
    val operating: Boolean = false,
    val notice: UiText = UiText.Empty,
    val noticeId: Long = 0,
    val noticeIsError: Boolean = false,
    val manualTests: Map<String, ManualPolicyTest> = emptyMap(),
    val timedOut: Set<String> = emptySet(),
) {
    val loading: Boolean get() = refreshing || (data.configured == null && !stale)
    val live: Boolean get() = !stale && data.runtimeConfirmed && snapshot?.live == true
    val stopped: Boolean get() = !stale && data.runtimeConfirmed && data.runtime?.live == false && data.runtime.canSelectOffline

    fun latency(member: PolicyMember): String? = when {
        !live || !member.runtimeAvailable || !member.supportsDelay -> null
        manualTests.values.any { member.tag in it.previous } -> "testing..."
        member.tag in timedOut -> "timeout"
        member.delay > 0 -> member.delay.toString()
        else -> null
    }

    fun canTest(group: PolicyGroup?): Boolean = live && !operating && group != null &&
        group.tag !in manualTests && group.items.any { it.runtimeAvailable } &&
        data.runtime?.testTargets(group.tag, firstOnly = true)?.isNotEmpty() == true

    fun selectedMember(group: PolicyGroup): String =
        if (stale) "" else if (stopped && group.type == "selector") group.configuredDefault else group.selected

    fun canSelect(group: PolicyGroup, member: PolicyMember): Boolean = !operating &&
        (live && group.selectable && member.runtimeAvailable ||
            stopped && group.type == "selector" && member.type.isNotEmpty())

    val snapshot: PolicySnapshot? get() = data.snapshot
}

// 内核递归测试引用组，共享的出站按原生标签只跟踪一次。
private fun PolicySnapshot.testTargets(group: String, firstOnly: Boolean = false): Map<String, PolicyMember> {
    val groupsByTag = groups.associateBy { it.tag }
    val visited = mutableSetOf<String>()
    val targets = mutableMapOf<String, PolicyMember>()
    fun visit(tag: String) {
        if (!visited.add(tag)) return
        for (item in groupsByTag[tag]?.items.orEmpty()) {
            if (!item.supportsDelay) continue
            if (item.tag in groupsByTag) visit(item.tag) else targets[item.tag] = item
            if (firstOnly && targets.isNotEmpty()) return
        }
    }
    visit(group)
    return targets
}

data class ManualPolicyTest(
    val coreIdentity: Long,
    val requestedAtSeconds: Long,
    val previous: Map<String, PolicyMember>,
    val id: Long = 0,
) {
    fun isNew(member: PolicyMember): Boolean {
        if (member.delay <= 0 || member.delayTime < requestedAtSeconds) return false
        val old = previous[member.tag] ?: return false
        // The core exposes whole seconds, so a changed result can also arrive in the same second.
        return member.delayTime > old.delayTime || (member.delayTime == old.delayTime && member.delay != old.delay)
    }
}

class PolicyViewModel(
    private val repository: PolicyRepository,
    scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val delayStore: PolicyDelayStore? = null,
) : ViewModel(scope) {
    private val mutable = MutableStateFlow(PolicyState(PolicyData(delays = delayStore?.load() ?: PolicyDelays())))
    val state = mutable.asStateFlow()
    private var testId = 0L
    private val deadlines = mutableMapOf<String, Job>()
    private var changes: Job? = null
    private var read: Job? = null
    private var runtimeRead: Job? = null
    private var visible = false
    private var visibilityGeneration = 0L
    private var runtimeRevision = 0L
    private var configuredEventRevision = ""
    private var configuredRefreshPending = false

    fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        visibilityGeneration++
        if (!value) {
            deadlines.values.forEach { it.cancel() }
            deadlines.clear()
            changes?.cancel()
            read?.cancel()
            runtimeRead?.cancel()
            mutable.update { it.copy(data = it.data.copy(runtimeConfirmed = false), refreshing = false, manualTests = emptyMap()) }
            return
        }
        refresh()
        refreshRuntime()
        changes = viewModelScope.launch {
            repository.changes().collect { result ->
                val snapshot = result.getOrNull()
                val revision = snapshot?.configRevision.orEmpty()
                val current = mutable.value
                if (revision.isEmpty() || revision != configuredEventRevision || current.stale) {
                    configuredEventRevision = revision
                    if (snapshot != null && !snapshot.live && snapshot.coreIdentity == 0L && revision.isNotEmpty() &&
                        current.data.runtime?.live != true && !current.operating && !current.refreshing
                    ) {
                        // 停服事件已携带该版本的完整配置，不再重复请求 source=config。
                        read?.cancel()
                        mutable.update { it.copy(data = it.data.copy(configured = snapshot), stale = false) }
                    } else {
                        configuredRefreshPending = true
                        refresh()
                    }
                }
                if (snapshot != null && (snapshot.live || mutable.value.data.runtime?.live != true)) {
                    runtimeRevision++
                    applyRuntime(snapshot)
                } else {
                    mutable.update { it.copy(data = it.data.copy(runtimeConfirmed = false)) }
                    refreshRuntime()
                }
            }
        }
    }

    fun refresh(showProgress: Boolean = false) {
        if (!visible || mutable.value.operating) return
        configuredRefreshPending = false
        if (showProgress) refreshRuntime()
        read?.cancel()
        if (showProgress) mutable.update { it.copy(refreshing = true) }
        read = viewModelScope.launch {
            try {
                val snapshot = repository.snapshot()
                ensureActive()
                mutable.update { it.copy(data = it.data.copy(configured = snapshot), stale = false, refreshing = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ensureActive()
                mutable.update { it.copy(stale = true, refreshing = false) }
            }
        }
    }

    private fun refreshRuntime() {
        if (!visible || mutable.value.operating) return
        runtimeRead?.cancel()
        val revision = runtimeRevision
        runtimeRead = viewModelScope.launch {
            try {
                val snapshot = repository.runtimeSnapshot()
                ensureActive()
                if (revision == runtimeRevision) applyRuntime(snapshot)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                ensureActive()
                if (revision == runtimeRevision && !mutable.value.data.runtimeConfirmed) markRuntimeUnavailable()
            }
        }
    }

    private fun applyRuntime(snapshot: PolicySnapshot, newTest: Pair<String, ManualPolicyTest>? = null) {
        val current = mutable.value
        if (newTest == null && current.data.runtimeConfirmed && current.data.runtime == snapshot) return
        var delays = current.data.delays
        val tests = current.manualTests.filterValues { snapshot.live && it.coreIdentity == snapshot.coreIdentity }
            .toMutableMap()
        val timedOut = if (snapshot.live && snapshot.coreIdentity == current.data.runtime?.coreIdentity) {
            current.timedOut.toMutableSet()
        } else mutableSetOf()
        if (snapshot.live && snapshot.coreIdentity > 0) {
            if (delays.coreIdentity != snapshot.coreIdentity) delays = PolicyDelays(snapshot.coreIdentity)
            if (newTest != null) {
                tests[newTest.first] = newTest.second
                timedOut.removeAll(newTest.second.previous.keys)
            }
            val fresh = mutableMapOf<String, Int>()
            for (group in snapshot.groups) for (member in group.items) {
                if (member.delay > 0) timedOut.remove(member.tag)
                if (tests.values.any { it.isNew(member) }) fresh[member.tag] = member.delay
            }
            for ((tag, test) in tests.toMap()) {
                val remaining = test.previous - fresh.keys
                if (remaining.isEmpty()) tests.remove(tag) else tests[tag] = test.copy(previous = remaining)
            }
            if (newTest != null || fresh.isNotEmpty() || delays.groups.isNotEmpty()) {
                val groups = buildMap {
                    for (group in snapshot.groups) {
                        val results = buildMap {
                            for (item in group.items) {
                                if (!item.supportsDelay) continue
                                val cached = delays.groups[group.tag]?.get(item.tag)
                                if (item.tag in fresh) put(item.tag, fresh.getValue(item.tag))
                                else if (cached != null && item.delay > 0 && item.tag !in newTest?.second?.previous.orEmpty()) {
                                    put(item.tag, cached)
                                }
                            }
                        }
                        if (results.isNotEmpty()) put(group.tag, results)
                    }
                }
                delays = delays.copy(groups = groups)
            }
        }
        for (tag in deadlines.keys - tests.keys) deadlines.remove(tag)?.cancel()
        if (delays != current.data.delays) delayStore?.save(delays)
        mutable.value = current.copy(
            data = PolicyData(current.data.configured, snapshot, delays = delays),
            manualTests = tests,
            timedOut = timedOut,
        )
    }

    private fun watchTest(group: String, test: ManualPolicyTest) {
        deadlines.remove(group)?.cancel()
        if (group !in mutable.value.manualTests) return
        deadlines[group] = viewModelScope.launch {
            // 锁定内核每批并发 10 个，单次 TCP 超时 15 秒；失败可能没有 SSE 变化。
            delay(((test.previous.size + 9) / 10) * 15_000L + 1_000L)
            deadlines.remove(group)
            val revision = runtimeRevision
            val result = try {
                repository.runtimeSnapshot()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (!visible || mutable.value.manualTests[group]?.id != test.id) return@launch
            if (result != null && runtimeRevision == revision) applyRuntime(result)
            mutable.update { state ->
                val pending = state.manualTests[group] ?: return@update state
                val missing = if (result != null && state.live && result.coreIdentity == test.coreIdentity) {
                    result.testTargets(group).filter { (tag, member) -> tag in pending.previous && member.delay <= 0 }.keys
                } else emptySet()
                state.copy(manualTests = state.manualTests - group, timedOut = state.timedOut + missing)
            }
        }
    }

    private fun markRuntimeUnavailable() = mutable.update {
        it.copy(data = it.data.copy(runtimeConfirmed = false, runtimeUnavailable = true), manualTests = emptyMap())
    }

    fun select(group: String, member: String) {
        val current = mutable.value
        val target = current.snapshot?.groups?.firstOrNull { it.tag == group } ?: return
        val item = target.items.firstOrNull { it.tag == member } ?: return
        if (!current.canSelect(target, item) ||
            (current.selectedMember(target) == member && target.configuredDefault == member)
        ) return
        operate(group) { identity -> repository.select(identity, group, member) }
    }

    fun delay(group: String) = operate(group, testDelay = true) { identity ->
        repository.delay(identity, group)
        null
    }

    fun deleteGroup(tag: String, type: String) {
        val current = mutable.value
        if (type !in policyGroupTypes ||
            current.data.configured?.groups?.none { it.tag == tag && it.type == type } != false
        ) return
        updateGroups {
            repository.deleteGroup(tag, type)
            UiText.Empty
        }
    }

    fun createSubscriptionGroups(suffix: String) = updateGroups {
        val count = repository.createSubscriptionGroups(suffix)
        if (count == 0) UiText.SharedResource(Res.string.policy_subscription_groups_none)
        else UiText.SharedResource(Res.string.policy_subscription_groups_created, listOf(count))
    }

    private fun updateGroups(change: suspend () -> UiText) {
        if (!visible || mutable.value.stale || mutable.value.operating) return
        read?.cancel()
        mutable.update { it.copy(operating = true, notice = UiText.Empty) }
        viewModelScope.launch {
            try {
                val message = change()
                ensureActive()
                if (message != UiText.Empty) postNotice(message)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                postNotice(error.toUiText(), isError = true)
            } finally {
                mutable.update { it.copy(operating = false) }
                refresh()
            }
        }
    }

    private fun operate(group: String, testDelay: Boolean = false, action: suspend (Long) -> PolicySnapshot?) {
        val current = mutable.value
        val snapshot = current.snapshot ?: return
        if (!visible || current.operating || (!current.live && (testDelay || !current.stopped))) return
        if (testDelay && !current.canTest(snapshot.groups.find { it.tag == group })) return
        val generation = visibilityGeneration
        val test = if (testDelay) ManualPolicyTest(
            snapshot.coreIdentity,
            Clock.System.now().epochSeconds,
            current.data.runtime?.testTargets(group).orEmpty(),
            ++testId,
        ) else null
        read?.cancel()
        runtimeRead?.cancel()
        mutable.update { it.copy(operating = true, notice = UiText.Empty) }
        viewModelScope.launch {
            try {
                val confirmed = action(snapshot.coreIdentity)
                ensureActive()
                if (test != null && generation == visibilityGeneration) {
                    val latest = mutable.value
                    val runtime = latest.data.runtime
                    if (runtime != null && latest.data.runtimeConfirmed && runtime.coreIdentity == test.coreIdentity) {
                        // An event may have delivered results before the request was acknowledged.
                        applyRuntime(runtime, group to test)
                        watchTest(group, test)
                    }
                }
                if (visible && generation == visibilityGeneration && confirmed != null) {
                    val latest = mutable.value
                    if (!confirmed.live && latest.stopped) {
                        mutable.update { it.copy(data = it.data.copy(configured = confirmed)) }
                    } else if (confirmed.live && confirmed.coreIdentity == snapshot.coreIdentity &&
                        latest.data.runtime?.coreIdentity == confirmed.coreIdentity && latest.data.runtimeConfirmed
                    ) {
                        runtimeRevision++
                        applyRuntime(confirmed)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                postNotice(error.toUiText(), isError = true)
            } finally {
                mutable.update { it.copy(operating = false) }
                if (!testDelay || configuredRefreshPending || mutable.value.data.configured == null) refresh()
                if (!mutable.value.data.runtimeConfirmed) refreshRuntime()
            }
        }
    }

    private fun postNotice(message: UiText, isError: Boolean = false) =
        mutable.update { it.copy(notice = message, noticeId = it.noticeId + 1, noticeIsError = isError) }

    fun clearNotice() = mutable.update { it.copy(notice = UiText.Empty) }
}
