package com.example.service

import com.example.domain.LiveScannerState
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Shared in-process state bus connecting ApexScannerService, FloatingBubbleController,
 * and MainActivity Compose screens with zero cloud dependencies.
 */
object ScannerSessionHub {
    private val _state = MutableStateFlow(LiveScannerState())
    val state: StateFlow<LiveScannerState> = _state.asStateFlow()

    // Callback emitted when floating menu requests opening Results tab
    var onOpenResultsRequested: (() -> Unit)? = null
    var onTogglePauseRequested: (() -> Unit)? = null
    var onStopServiceRequested: (() -> Unit)? = null
    var onWorkflowStageChanged: ((WorkflowStage) -> Unit)? = null
    var onTickRecorderToggled: ((Boolean) -> Unit)? = null
    var onMenuExpandedChanged: ((Boolean) -> Unit)? = null

    fun update(transform: (LiveScannerState) -> LiveScannerState) {
        _state.update(transform)
    }

    fun setMenuExpanded(expanded: Boolean) {
        _state.update {
            it.copy(
                isMenuExpanded = expanded,
                isCaptureMasked = expanded || it.isPaused,
                hasEntryCall = if (expanded) false else it.hasEntryCall
            )
        }
        onMenuExpandedChanged?.invoke(expanded)
    }

    fun resetStopped() {
        _state.update {
            it.copy(
                isServiceRunning = false,
                isPaused = false,
                isMenuExpanded = false,
                isCaptureMasked = false,
                signal = SignalType.WAIT,
                hasEntryCall = false,
                signalReason = "স্ক্যান বন্ধ আছে"
            )
        }
    }
}
