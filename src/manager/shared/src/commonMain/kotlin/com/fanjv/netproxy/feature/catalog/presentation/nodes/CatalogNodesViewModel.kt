package com.fanjv.netproxy.feature.catalog.presentation.nodes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fanjv.netproxy.shared.resources.*
import com.fanjv.netproxy.core.api.ModuleApiException
import com.fanjv.netproxy.core.ui.UiText
import com.fanjv.netproxy.core.ui.UiTextException
import com.fanjv.netproxy.core.ui.toUiText
import com.fanjv.netproxy.feature.catalog.data.NodeRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CatalogNodesUiState(
    val operation: String = "",
    val notice: UiText = UiText.Empty,
    val error: UiText = UiText.Empty,
    val noticeId: Long = 0,
)

class CatalogNodesViewModel(
    private val repository: NodeRepository,
) : ViewModel() {
    private val mutable = MutableStateFlow(CatalogNodesUiState())
    val state = mutable.asStateFlow()

    fun addNode(groupId: String, link: String) {
        if (link.isBlank()) return
        runOperation("add", UiText.SharedResource(Res.string.node_added)) { repository.add(groupId, link.trim()) }
    }

    fun importFile(groupId: String, read: suspend () -> String) = runOperation("import", UiText.SharedResource(Res.string.node_file_added)) {
        val content = try {
            read()
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            throw UiTextException(UiText.SharedResource(Res.string.node_file_invalid))
        }
        try {
            repository.import(groupId, content)
        } catch (error: ModuleApiException) {
            if (error.resultCode != "api.body_too_large") throw error
            throw UiTextException(UiText.SharedResource(Res.string.node_file_invalid))
        }
    }

    suspend fun loadNodeConfigContent(reference: String): String = repository.get(reference)

    fun saveNodeConfigContent(nodeRef: String, content: String, onResult: (Boolean) -> Unit) =
        runOperation("edit", onResult = onResult) { repository.editJson(nodeRef, content) }

    fun clearNotice() = mutable.update { it.copy(notice = UiText.Empty, error = UiText.Empty) }

    private fun runOperation(
        operation: String,
        success: UiText = UiText.Empty,
        onResult: (Boolean) -> Unit = {},
        action: suspend () -> Unit,
    ) {
        if (mutable.value.operation.isNotEmpty()) return
        mutable.update { it.copy(operation = operation, error = UiText.Empty) }
        viewModelScope.launch {
            val error = try {
                action()
                UiText.Empty
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                error.toUiText()
            } finally {
                mutable.update { it.copy(operation = "") }
            }
            val ok = error == UiText.Empty
            val notice = if (ok) success else UiText.Empty
            if (error != UiText.Empty || notice != UiText.Empty) {
                mutable.update { it.copy(error = error, notice = notice, noticeId = it.noticeId + 1) }
            }
            onResult(ok)
        }
    }
}
