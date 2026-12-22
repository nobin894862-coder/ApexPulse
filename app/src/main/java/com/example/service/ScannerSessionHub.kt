package com.example.service

import com.example.domain.LiveScannerState
import com.example.domain.MarketMode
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

    // Shared in-memory diagnostics tracker (zero Room writes for FAULT_TEST_ONLY)
    val diagnosticsTracker = com.example.engine.ScannerDiagnosticsTracker()

    // Callback emitted when floating menu requests opening Results tab
    var onOpenResultsRequested: (() -> Unit)? = null
    var onTogglePauseRequested: (() -> Unit)? = null
    var onStopServiceRequested: (() -> Unit)? = null
    var onWorkflowStageChanged: ((WorkflowStage) -> Unit)? = null
    var onTickRecorderToggled: ((Boolean) -> Unit)? = null
    var onMenuExpandedChanged: ((Boolean) -> Unit)? = null
    var onStartLiveCalibrationRequested: (() -> Unit)? = null
    var onQuickPeekRequested: (() -> Unit)? = null
    var onMarketModeChanged: ((MarketMode) -> Unit)? = null
    var onAnalysisTimeframeChanged: ((com.example.strategy.model.Timeframe) -> Unit)? = null

    fun update(transform: (LiveScannerState) -> LiveScannerState) {
        _state.update(transform)
    }

    fun refreshHealth() {
        _state.update { current ->
            val snap = diagnosticsTracker.snapshot(
                isServiceRunning = current.isServiceRunning,
                isOnChart = current.isOnChart,
                isStale = current.signal == SignalType.STALE,
                isPaused = current.isPaused
            )
            current.copy(health = snap)
        }
    }

    fun resetDiagnosticsAndResume() {
        diagnosticsTracker.resetAndResume()
        _state.update { current ->
            val snap = diagnosticsTracker.snapshot(
                isServiceRunning = current.isServiceRunning,
                isOnChart = current.isOnChart,
                isStale = false,
                isPaused = false
            )
            current.copy(
                isPaused = false,
                signal = if (current.signal == SignalType.STALE) SignalType.WAIT else current.signal,
                hasEntryCall = false,
                health = snap,
                signalReason = "ডায়াগনস্টিকস রিসেট — স্ক্যানিং পুনরায় চালু"
            )
        }
    }

    fun setMenuExpanded(expanded: Boolean) {
        _state.update {
            it.copy(
                isMenuExpanded = expanded,
                isCaptureMasked = expanded || it.isPaused || it.isAppInForeground,
                hasEntryCall = if (expanded) false else it.hasEntryCall
            )
        }
        onMenuExpandedChanged?.invoke(expanded)
    }

    fun setAppInForeground(inForeground: Boolean) {
        _state.update {
            it.copy(
                isAppInForeground = inForeground,
                isCaptureMasked = inForeground || it.isPaused || it.isMenuExpanded || it.isLiveCalibrating || it.isQuickPeeking,
                isMenuExpanded = if (inForeground) false else it.isMenuExpanded,
                hasEntryCall = if (inForeground) false else it.hasEntryCall,
                anchorStatus = if (inForeground) "PAUSED_IN_APP" else it.anchorStatus
            )
        }
    }

    fun resetStopped() {
        _state.update {
            val snap = diagnosticsTracker.snapshot(
                isServiceRunning = false,
                isOnChart = false,
                isStale = false,
                isPaused = false
            )
            it.copy(
                isServiceRunning = false,
                isPaused = false,
                isMenuExpanded = false,
                isCaptureMasked = false,
                isLiveCalibrating = false,
                isQuickPeeking = false,
                signal = SignalType.WAIT,
                hasEntryCall = false,
                health = snap,
                signalReason = "স্ক্যান বন্ধ আছে"
            )
        }
    }
}
