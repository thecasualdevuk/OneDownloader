package io.github.thecasualdevuk.onedownloader.download

import io.github.thecasualdevuk.onedownloader.model.DownloadStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-process bridge between [DownloadService] and the ViewModel.
 *
 * The service owns the actual work; the ViewModel mirrors progress into MediaItem state.
 */
object DownloadBus {

    data class ItemState(
        val status: DownloadStatus,
        val progress: Float = 0f,
        val error: String? = null,
        val fileName: String? = null
    )

    data class State(
        val isRunning: Boolean = false,
        val progress: Float = 0f,
        val message: String = "",
        val items: Map<String, ItemState> = emptyMap(),
        val failed: List<DownloadEntry> = emptyList(),
        val payload: DownloadPayload? = null,
        val finished: Boolean = false,
        val cancelled: Boolean = false
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun reset() {
        _state.value = State()
    }

    fun start(payload: DownloadPayload) {
        _state.value = State(
            isRunning = true,
            message = "Preparing download…",
            payload = payload,
            items = payload.items.associate { it.id to ItemState(DownloadStatus.PENDING) }
        )
    }

    fun itemDownloading(id: String) = updateItem(id) {
        it.copy(status = DownloadStatus.DOWNLOADING, progress = 0f, error = null)
    }

    fun itemProgress(id: String, fraction: Float) = updateItem(id) {
        it.copy(status = DownloadStatus.DOWNLOADING, progress = fraction.coerceIn(0f, 1f))
    }

    fun itemCompleted(id: String, fileName: String) = updateItem(id) {
        it.copy(
            status = DownloadStatus.COMPLETED,
            progress = 1f,
            error = null,
            fileName = fileName
        )
    }

    fun itemFailed(id: String, error: String) = updateItem(id) {
        it.copy(status = DownloadStatus.FAILED, error = error)
    }

    fun overall(progress: Float) {
        _state.update { it.copy(progress = progress.coerceIn(0f, 1f)) }
    }

    fun message(message: String) {
        _state.update { it.copy(message = message) }
    }

    fun finish(message: String, failed: List<DownloadEntry>) {
        _state.update {
            it.copy(
                isRunning = false,
                finished = true,
                message = message,
                failed = failed,
                progress = if (failed.isEmpty()) 1f else it.progress
            )
        }
    }

    fun cancel() {
        _state.update {
            it.copy(
                isRunning = false,
                finished = true,
                cancelled = true,
                message = "Download cancelled"
            )
        }
    }

    private fun updateItem(id: String, transform: (ItemState) -> ItemState) {
        _state.update { state ->
            val current = state.items[id] ?: return@update state
            state.copy(items = state.items + (id to transform(current)))
        }
    }
}
