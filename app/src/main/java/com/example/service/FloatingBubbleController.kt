package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.MainActivity
import com.example.R
import com.example.domain.LiveScannerState
import com.example.domain.MarketMode
import com.example.domain.RiskStatus
import com.example.domain.SignalType
import com.example.domain.WorkflowStage
import kotlin.math.abs

/**
 * Manages the SYSTEM_ALERT_WINDOW floating circular bubble and compact expanded control menu.
 * Uses pure Android Views with bundled Hind Siliguri & JetBrains Mono fonts for crash-proof,
 * ultra-lightweight Service overlay rendering across API 24–37.
 */
class FloatingBubbleController(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val monoTypeface: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono)
    }.getOrNull()
    private val bnTypeface: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.hind_siliguri)
    }.getOrNull()

    private var rootView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var bubbleContainer: LinearLayout? = null
    private var menuContainer: LinearLayout? = null

    // Bubble views (collapsed state)
    private var bubbleSignalText: TextView? = null
    private var bubbleTimerText: TextView? = null
    private var bubblePayoutText: TextView? = null

    // Expanded menu views
    private var menuEntryBanner: TextView? = null
    private var menuLatencyText: TextView? = null
    private var menuRiskText: TextView? = null
    private var menuFilterText: TextView? = null
    private var menuTickBtn: TextView? = null
    private var menuPauseBtn: TextView? = null
    private var stageHtfBtn: TextView? = null
    private var stageM5Btn: TextView? = null
    private var stageM1Btn: TextView? = null
    private var tf1mBtn: TextView? = null
    private var tf2mBtn: TextView? = null
    private var tf3mBtn: TextView? = null
    private var tf5mBtn: TextView? = null
    private var modeAutoBtn: TextView? = null
    private var modeOtcBtn: TextView? = null
    private var modeRealBtn: TextView? = null

    private var isShown = false
    private var lastRenderedState: LiveScannerState = LiveScannerState()

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).toInt()

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    fun show(initialState: LiveScannerState) {
        if (isShown) {
            update(initialState)
            return
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        val bubble = buildCollapsedBubble()
        val menu = buildExpandedMenu()
        menu.visibility = View.GONE

        container.addView(bubble)
        container.addView(menu)

        val layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(24)
            y = dp(160)
        }

        var startX = 0
        var startY = 0
        var startTouchX = 0f
        var startTouchY = 0f
        var moved = false

        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = layoutParams.x
                    startY = layoutParams.y
                    startTouchX = event.rawX
                    startTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - startTouchX).toInt()
                    val dy = (event.rawY - startTouchY).toInt()
                    if (abs(dx) > dp(6) || abs(dy) > dp(6)) {
                        moved = true
                    }
                    val dm = context.resources.displayMetrics
                    val maxX = (dm.widthPixels - dp(76)).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - dp(96)).coerceAtLeast(dp(24))
                    layoutParams.x = (startX + dx).coerceIn(0, maxX)
                    layoutParams.y = (startY + dy).coerceIn(dp(24), maxY)
                    runCatching { windowManager.updateViewLayout(container, layoutParams) }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (event.action == MotionEvent.ACTION_UP && !moved) {
                        val expand = !lastRenderedState.isMenuExpanded
                        ScannerSessionHub.setMenuExpanded(expand)
                    }
                    true
                }
                else -> false
            }
        }

        bubbleContainer = bubble
        menuContainer = menu
        rootView = container
        params = layoutParams

        runCatching {
            windowManager.addView(container, layoutParams)
            isShown = true
            update(initialState)
        }
    }

    private fun buildCollapsedBubble(): LinearLayout {
        val sizePx = dp(76)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx)
            background = createCircleBackground(Color.parseColor("#0B1117"), Color.parseColor("#00E5FF"), dp(2))
            elevation = dp(8).toFloat()
            contentDescription = "ApexPulse floating scanner bubble"

            val sig = TextView(context).apply {
                text = "WAIT"
                setTextColor(Color.parseColor("#F59E0B"))
                textSize = 13f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            val timer = TextView(context).apply {
                text = "60s"
                setTextColor(Color.parseColor("#F1F5F9"))
                textSize = 11f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            val payout = TextView(context).apply {
                text = "--%"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 10f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                gravity = Gravity.CENTER
                includeFontPadding = false
            }

            addView(sig)
            addView(timer)
            addView(payout)

            bubbleSignalText = sig
            bubbleTimerText = timer
            bubblePayoutText = payout
        }
    }

    private fun buildExpandedMenu(): LinearLayout {
        val widthPx = dp(248)
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(widthPx, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            }
            background = createRoundedBackground(Color.parseColor("#F20B1117"), Color.parseColor("#1E2C3A"), dp(16), dp(1))
            elevation = dp(12).toFloat()

            // Mask notice
            val maskLabel = TextView(context).apply {
                text = "স্ক্যান মাস্কড • মেনু খোলা"
                setTextColor(Color.parseColor("#F59E0B"))
                textSize = 11f
                typeface = bnTypeface ?: Typeface.DEFAULT_BOLD
                setPadding(0, 0, 0, dp(6))
            }
            addView(maskLabel)

            // Entry call banner (strictly hidden on WAIT / STALE / Risk Block)
            val entryBanner = TextView(context).apply {
                text = ""
                textSize = 12f
                typeface = bnTypeface ?: Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(6), dp(8), dp(6))
                visibility = View.GONE
            }
            addView(entryBanner)
            menuEntryBanner = entryBanner

            // Workflow step pills
            val stageRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }

            val htf = createChipButton("15m/1h") {
                ScannerSessionHub.onWorkflowStageChanged?.invoke(WorkflowStage.HTF_15M_1H)
            }
            val m5 = createChipButton("5m") {
                ScannerSessionHub.onWorkflowStageChanged?.invoke(WorkflowStage.M5)
            }
            val m1 = createChipButton("1m") {
                ScannerSessionHub.onWorkflowStageChanged?.invoke(WorkflowStage.M1)
            }
            stageRow.addView(htf, LinearLayout.LayoutParams(0, dp(48), 1.3f).apply { marginEnd = dp(4) })
            stageRow.addView(m5, LinearLayout.LayoutParams(0, dp(48), 0.9f).apply { marginEnd = dp(4) })
            stageRow.addView(m1, LinearLayout.LayoutParams(0, dp(48), 0.9f))
            addView(stageRow)

            stageHtfBtn = htf
            stageM5Btn = m5
            stageM1Btn = m1

            // 1m / 2m / 3m / 5m Analysis Timeframe selector row
            val tfRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            val tf1m = createChipButton("1m") {
                ScannerSessionHub.onAnalysisTimeframeChanged?.invoke(com.example.strategy.model.Timeframe.M1)
            }
            val tf2m = createChipButton("2m") {
                ScannerSessionHub.onAnalysisTimeframeChanged?.invoke(com.example.strategy.model.Timeframe.M2)
            }
            val tf3m = createChipButton("3m") {
                ScannerSessionHub.onAnalysisTimeframeChanged?.invoke(com.example.strategy.model.Timeframe.M3)
            }
            val tf5m = createChipButton("5m") {
                ScannerSessionHub.onAnalysisTimeframeChanged?.invoke(com.example.strategy.model.Timeframe.M5)
            }
            tfRow.addView(tf1m, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
            tfRow.addView(tf2m, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
            tfRow.addView(tf3m, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
            tfRow.addView(tf5m, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(tfRow)

            tf1mBtn = tf1m
            tf2mBtn = tf2m
            tf3mBtn = tf3m
            tf5mBtn = tf5m

            // Hard Manual Market Mode Override row (AUTO | OTC | REAL)
            val modeRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            }
            val autoBtn = createChipButton("AUTO") {
                ScannerSessionHub.onMarketModeChanged?.invoke(MarketMode.AUTO)
            }
            val otcBtn = createChipButton("OTC") {
                ScannerSessionHub.onMarketModeChanged?.invoke(MarketMode.OTC)
            }
            val realBtn = createChipButton("REAL") {
                ScannerSessionHub.onMarketModeChanged?.invoke(MarketMode.REAL)
            }
            modeRow.addView(autoBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
            modeRow.addView(otcBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
            modeRow.addView(realBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(modeRow)

            modeAutoBtn = autoBtn
            modeOtcBtn = otcBtn
            modeRealBtn = realBtn

            // Guard & Latency rows
            val latencyTv = TextView(context).apply {
                text = "Latency: 0ms"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                setPadding(0, dp(8), 0, dp(2))
            }
            val riskTv = TextView(context).apply {
                text = "Risk Guard: OK"
                setTextColor(Color.parseColor("#10B981"))
                textSize = 11f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                setPadding(0, dp(2), 0, dp(2))
            }
            val filterTv = TextView(context).apply {
                text = "Filter: PASSED"
                setTextColor(Color.parseColor("#10B981"))
                textSize = 11f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                setPadding(0, dp(2), 0, dp(8))
            }
            addView(latencyTv)
            addView(riskTv)
            addView(filterTv)
            menuLatencyText = latencyTv
            menuRiskText = riskTv
            menuFilterText = filterTv

            // Tick recorder toggle button
            val tickBtn = createActionButton("Tick Recorder: OFF", "#111B24", "#94A3B8") {
                ScannerSessionHub.onTickRecorderToggled?.invoke(!lastRenderedState.tickRecorderEnabled)
            }
            addView(tickBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { bottomMargin = dp(6) })
            menuTickBtn = tickBtn

            // Live Overlay Calibration & 3-Second Quick Peek buttons
            val calibRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val liveEditBtn = createActionButton("লাইভ বক্স এডিট", "#003844", "#00E5FF") {
                ScannerSessionHub.setMenuExpanded(false)
                ScannerSessionHub.onStartLiveCalibrationRequested?.invoke()
            }
            val quickPeekBtn = createActionButton("বক্স দেখান (৩ সে.)", "#063727", "#10B981") {
                ScannerSessionHub.setMenuExpanded(false)
                ScannerSessionHub.onQuickPeekRequested?.invoke()
            }
            calibRow.addView(liveEditBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            calibRow.addView(quickPeekBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(calibRow, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { bottomMargin = dp(6) })

            // Open Results Tab
            val resultsBtn = createActionButton("ফলাফল ট্যাব (Results)", "#003844", "#00E5FF") {
                ScannerSessionHub.setMenuExpanded(false)
                ScannerSessionHub.onOpenResultsRequested?.invoke()
                val intent = Intent(context, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(MainActivity.EXTRA_OPEN_TAB, "results")
                }
                context.startActivity(intent)
            }
            addView(resultsBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { bottomMargin = dp(6) })

            // Pause & Close row
            val footerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val pauseBtn = createActionButton("বিরতি", "#111B24", "#F1F5F9") {
                ScannerSessionHub.onTogglePauseRequested?.invoke()
            }
            val closeBtn = createActionButton("বন্ধ", "#3F1215", "#EF4444") {
                ScannerSessionHub.onStopServiceRequested?.invoke()
            }
            footerRow.addView(pauseBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            footerRow.addView(closeBtn, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(footerRow)
            menuPauseBtn = pauseBtn
        }
    }

    private fun createChipButton(label: String, onClick: () -> Unit): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 11f
            typeface = monoTypeface ?: Typeface.MONOSPACE
            setTextColor(Color.parseColor("#94A3B8"))
            background = createRoundedBackground(Color.parseColor("#111B24"), Color.parseColor("#1E2C3A"), dp(10), dp(1))
            setOnClickListener { onClick() }
        }
    }

    private fun createActionButton(
        label: String,
        bgHex: String,
        fgHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 12f
            typeface = bnTypeface ?: Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(fgHex))
            background = createRoundedBackground(Color.parseColor(bgHex), Color.parseColor("#1E2C3A"), dp(10), dp(1))
            setOnClickListener { onClick() }
        }
    }

    fun update(state: LiveScannerState) {
        lastRenderedState = state
        if (!isShown) return

        // Clean Chart Mandate: hide floating bubble whenever ApexPulse is open OR during Live Box Edit
        if (state.isAppInForeground || state.isLiveCalibrating) {
            rootView?.visibility = View.GONE
            return
        } else {
            rootView?.visibility = View.VISIBLE
        }

        val notOnChart = state.isServiceRunning && !state.isPaused && !state.isOnChart
        val obsActive = state.obsEnabled && !notOnChart
        val (sigColor, borderHex) = when {
            notOnChart -> Color.parseColor("#F59E0B") to "#F59E0B"
            state.signal == SignalType.UP -> Color.parseColor("#10B981") to "#10B981"
            state.signal == SignalType.DOWN -> Color.parseColor("#EF4444") to "#EF4444"
            obsActive && state.obsPhase == "OBSERVING" -> Color.parseColor("#00E5FF") to "#00E5FF"
            obsActive && state.obsPhase == "COOLDOWN" -> Color.parseColor("#94A3B8") to "#64748B"
            state.signal == SignalType.WAIT -> Color.parseColor("#F59E0B") to "#F59E0B"
            else -> Color.parseColor("#F59E0B") to "#EF4444"
        }

        bubbleContainer?.background = createCircleBackground(
            Color.parseColor("#E60B1117"),
            Color.parseColor(borderHex),
            dp(2)
        )
        bubbleSignalText?.apply {
            text = when {
                notOnChart -> "OFF"
                state.signal == SignalType.UP -> if (obsActive) "BUY" else state.signal.asciiLabel
                state.signal == SignalType.DOWN -> if (obsActive) "SELL" else state.signal.asciiLabel
                obsActive -> when (state.obsPhase) {
                    "OBSERVING" -> "OBS"
                    "COOLDOWN" -> "CD"
                    else -> "IDLE"
                }
                else -> state.signal.asciiLabel
            }
            setTextColor(sigColor)
        }
        bubbleTimerText?.text = when {
            notOnChart -> "CHART"
            obsActive && (state.obsPhase == "OBSERVING" || state.obsPhase == "COOLDOWN" || state.obsPhase == "DECISION") ->
                "${state.obsRemainingSeconds}s"
            else -> "${state.candleSecondsRemaining}s"
        }
        bubblePayoutText?.text = when {
            notOnChart -> "WAIT"
            obsActive && (state.obsPhase == "OBSERVING" || state.obsPhase == "COOLDOWN") ->
                "Chop ${state.obsChopCount}/3"
            else -> state.payoutPercent?.let { "$it%" } ?: "--%"
        }

        menuContainer?.visibility = if (state.isMenuExpanded) View.VISIBLE else View.GONE

        // Strictly never show "এখনই এন্ট্রি!" when NOT_ON_CHART, WAIT, STALE, or risk-blocked
        val riskBlocked = state.riskStatus == RiskStatus.BLOCK_LOW_PAYOUT ||
            state.riskStatus == RiskStatus.BLOCK_LOSS_LIMIT
        menuEntryBanner?.apply {
            if (!riskBlocked && state.isOnChart && state.hasEntryCall &&
                (state.signal == SignalType.UP || state.signal == SignalType.DOWN)
            ) {
                visibility = View.VISIBLE
                val tierSuffix = state.signalStrengthTier
                    .takeIf { it.isNotBlank() && it != "--" }
                    ?.let { " [$it]" }
                    .orEmpty()
                text = "এখনই এন্ট্রি! (${state.signal.asciiLabel})$tierSuffix"
                setTextColor(Color.parseColor("#041016"))
                background = createRoundedBackground(sigColor, sigColor, dp(10), 0)
            } else {
                visibility = View.GONE
            }
        }

        menuLatencyText?.apply {
            text = if (notOnChart) {
                "Anchor: NOT_ON_CHART"
            } else {
                "Lag: ${state.lastLatencyMs}ms • Scan ${state.activeScanIntervalMs}ms • V${state.consensusVotes}/3"
            }
            setTextColor(
                if (notOnChart || state.signal == SignalType.STALE || state.lastLatencyMs > 1500L) {
                    Color.parseColor("#F59E0B")
                } else {
                    Color.parseColor("#94A3B8")
                }
            )
        }

        menuRiskText?.apply {
            when (state.riskStatus) {
                RiskStatus.OK -> {
                    text = "Risk: OK • Mask: ${state.priceMaskMode}"
                    setTextColor(Color.parseColor("#10B981"))
                }
                RiskStatus.WARN_LOW_PAYOUT -> {
                    text = "Risk: LOW PAYOUT (${state.payoutPercent ?: 0}%)"
                    setTextColor(Color.parseColor("#F59E0B"))
                }
                RiskStatus.BLOCK_LOW_PAYOUT -> {
                    text = "BLOCKED: PAYOUT ${state.payoutPercent ?: 0}%"
                    setTextColor(Color.parseColor("#EF4444"))
                }
                RiskStatus.BLOCK_LOSS_LIMIT -> {
                    text = "BLOCKED: LOSS STREAK (${state.consecutiveLosses})"
                    setTextColor(Color.parseColor("#EF4444"))
                }
            }
        }

        menuFilterText?.apply {
            if (state.obsEnabled) {
                val failNote = if (state.obsFailureReason.isNotBlank() && state.obsPhase == "COOLDOWN") {
                    " • ${state.obsFailureReason.take(22)}"
                } else ""
                text = "OBS: ${state.obsPhase} ${state.obsRemainingSeconds}s • Chop ${state.obsChopCount}/3$failNote"
                setTextColor(
                    when (state.obsPhase) {
                        "OBSERVING" -> Color.parseColor("#00E5FF")
                        "DECISION" -> Color.parseColor("#10B981")
                        "COOLDOWN" -> Color.parseColor("#F59E0B")
                        else -> Color.parseColor("#94A3B8")
                    }
                )
            } else if (state.lastFilterCode == "PASSED") {
                text = "Filter: PASSED (${state.marketRegime})"
                setTextColor(Color.parseColor("#10B981"))
            } else {
                text = "Filter: ${state.lastFilterCode}"
                setTextColor(Color.parseColor("#F59E0B"))
            }
        }

        menuTickBtn?.apply {
            if (state.tickRecorderEnabled) {
                text = "Tick Recorder: ON"
                setTextColor(Color.parseColor("#10B981"))
                background = createRoundedBackground(Color.parseColor("#063727"), Color.parseColor("#10B981"), dp(10), dp(1))
            } else {
                text = "Tick Recorder: OFF"
                setTextColor(Color.parseColor("#94A3B8"))
                background = createRoundedBackground(Color.parseColor("#111B24"), Color.parseColor("#1E2C3A"), dp(10), dp(1))
            }
        }

        menuPauseBtn?.text = if (state.isPaused) "চালু" else "বিরতি"

        updateStageChip(stageHtfBtn, state.activeWorkflowStage == WorkflowStage.HTF_15M_1H)
        updateStageChip(stageM5Btn, state.activeWorkflowStage == WorkflowStage.M5)
        updateStageChip(stageM1Btn, state.activeWorkflowStage == WorkflowStage.M1)

        updateStageChip(tf1mBtn, state.activeAnalysisTimeframe == com.example.strategy.model.Timeframe.M1)
        updateStageChip(tf2mBtn, state.activeAnalysisTimeframe == com.example.strategy.model.Timeframe.M2)
        updateStageChip(tf3mBtn, state.activeAnalysisTimeframe == com.example.strategy.model.Timeframe.M3)
        updateStageChip(tf5mBtn, state.activeAnalysisTimeframe == com.example.strategy.model.Timeframe.M5)

        updateModeChip(modeAutoBtn, state.marketMode == MarketMode.AUTO, "#003844", "#00E5FF")
        updateModeChip(modeOtcBtn, state.marketMode == MarketMode.OTC, "#3B2705", "#F59E0B")
        updateModeChip(modeRealBtn, state.marketMode == MarketMode.REAL, "#063727", "#10B981")
    }

    private fun updateModeChip(view: TextView?, active: Boolean, activeBgHex: String, activeFgHex: String) {
        view ?: return
        if (active) {
            view.setTextColor(Color.parseColor(activeFgHex))
            view.background = createRoundedBackground(
                Color.parseColor(activeBgHex),
                Color.parseColor(activeFgHex),
                dp(10),
                dp(1)
            )
        } else {
            view.setTextColor(Color.parseColor("#94A3B8"))
            view.background = createRoundedBackground(
                Color.parseColor("#111B24"),
                Color.parseColor("#1E2C3A"),
                dp(10),
                dp(1)
            )
        }
    }

    private fun updateStageChip(view: TextView?, active: Boolean) {
        view ?: return
        if (active) {
            view.setTextColor(Color.parseColor("#00E5FF"))
            view.background = createRoundedBackground(
                Color.parseColor("#003844"),
                Color.parseColor("#00E5FF"),
                dp(10),
                dp(1)
            )
        } else {
            view.setTextColor(Color.parseColor("#94A3B8"))
            view.background = createRoundedBackground(
                Color.parseColor("#111B24"),
                Color.parseColor("#1E2C3A"),
                dp(10),
                dp(1)
            )
        }
    }

    fun hide() {
        if (!isShown) return
        rootView?.let { runCatching { windowManager.removeView(it) } }
        rootView = null
        isShown = false
    }

    private fun createCircleBackground(fillColor: Int, strokeColor: Int, strokeWidth: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            setStroke(strokeWidth, strokeColor)
        }
    }

    private fun createRoundedBackground(
        fillColor: Int,
        strokeColor: Int,
        radiusPx: Int,
        strokeWidth: Int
    ): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(fillColor)
            if (strokeWidth > 0) setStroke(strokeWidth, strokeColor)
        }
    }
}
