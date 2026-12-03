package dev.caraalink.diagnostics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface BugReportListUiState {
    data object Loading : BugReportListUiState
    data class Success(val reports: List<BugReport>) : BugReportListUiState
    data class Error(val message: String) : BugReportListUiState
}

sealed interface SubmitReportState {
    data object Idle : SubmitReportState
    data object Submitting : SubmitReportState
    data object Success : SubmitReportState
    data class Error(val message: String) : SubmitReportState
}

class BugReportViewModel(
    private val repository: BugReportRepository,
    userId: String,
) : ViewModel() {

    val listState: StateFlow<BugReportListUiState> = repository
        .observeReports(userId)
        .map<List<BugReport>, BugReportListUiState> { reports ->
            BugReportListUiState.Success(reports)
        }
        .catch { e ->
            emit(BugReportListUiState.Error(e.message ?: "Failed to load reports"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = BugReportListUiState.Loading,
        )

    private val _submitState = MutableStateFlow<SubmitReportState>(SubmitReportState.Idle)
    val submitState: StateFlow<SubmitReportState> = _submitState.asStateFlow()

    fun clearSubmitState() {
        _submitState.value = SubmitReportState.Idle
    }

    fun submit(
        category: BugReportCategory,
        title: String,
        description: String,
        deviceModel: String,
        androidVersion: String,
        appVersion: String,
        connectionSummary: String,
        logExcerpt: String,
    ) {
        if (_submitState.value == SubmitReportState.Submitting) return
        _submitState.value = SubmitReportState.Submitting
        viewModelScope.launch {
            val result = repository.submitReport(
                category = category,
                title = title,
                description = description,
                deviceModel = deviceModel,
                androidVersion = androidVersion,
                appVersion = appVersion,
                connectionSummary = connectionSummary,
                logExcerpt = logExcerpt,
            )
            _submitState.value = result.fold(
                onSuccess = { SubmitReportState.Success },
                onFailure = { SubmitReportState.Error(it.message ?: "Failed to send report") },
            )
        }
    }

    fun delete(reportId: String) {
        viewModelScope.launch {
            repository.deleteReport(reportId)
        }
    }

    class Factory(
        private val repository: BugReportRepository,
        private val userId: String,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BugReportViewModel(repository, userId) as T
        }
    }
}
