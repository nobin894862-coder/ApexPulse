package com.example.service

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.domain.CropZone
import com.example.domain.NormalizedRect
import com.example.engine.ScreenCoordinateMapper
import kotlin.math.roundToInt

/**
 * Manages two strictly separated SYSTEM_ALERT_WINDOW overlay modes over the live Quotex screen:
 * 1) Live Calibration Editor: 5 draggable/resizable crop boxes + compact top toolbar
 *    ("টেস্ট OCR", "সেভ ও হাইড", "বাতিল"). Always uses getLocationOnScreen() divided by full
 *    physical WindowMetrics.bounds for exact MediaProjection alignment.
 * 2) 3-Second Quick Peek: 5 read-only FLAG_NOT_TOUCHABLE outlines (pure touch-through),
 *    automatically removed via WindowManager.removeView() after 3,000 ms.
 *
 * Guarantees True Hidden Active Mode: on "সেভ ও হাইড" or "বাতিল", every overlay view is
 * completely removed via WindowManager.removeView() — NEVER left at alpha = 0 intercepting touches.
 */
class LiveCalibrationOverlayController(
    private val context: Context,
    private val onTestOcrRequested: (isLandscape: Boolean, draftCrops: Map<CropZone, NormalizedRect>) -> Unit,
    private val onSaveAndHide: (isLandscape: Boolean, crops: Map<CropZone, NormalizedRect>) -> Unit,
    private val onCancel: () -> Unit,
    private val onQuickPeekFinished: () -> Unit
) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val monoTypeface: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.jetbrains_mono)
    }.getOrNull()
    private val bnTypeface: Typeface? = runCatching {
        ResourcesCompat.getFont(context, R.font.hind_siliguri)
    }.getOrNull()

    private data class EditableBox(
        val zone: CropZone,
        val view: View,
        val params: WindowManager.LayoutParams
    )

    private val editorBoxes = mutableListOf<EditableBox>()
    private var toolbarView: View? = null
    private var toolbarParams: WindowManager.LayoutParams? = null
    private var toolbarResultText: TextView? = null
    private var toolbarTestBtn: TextView? = null
    private var toolbarModeBadge: TextView? = null

    private val quickPeekViews = mutableListOf<View>()
    private var quickPeekDismissRunnable: Runnable? = null

    var isEditorShowing: Boolean = false
        private set

    var isQuickPeekShowing: Boolean = false
        private set

    var editorIsLandscape: Boolean = false
        private set

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        context.resources.displayMetrics
    ).roundToInt()

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun applyCutoutMode(params: WindowManager.LayoutParams) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun zoneColorHex(zone: CropZone): String = when (zone) {
        CropZone.PAIR -> "#00E5FF"
        CropZone.PAYOUT -> "#10B981"
        CropZone.TIMER -> "#F59E0B"
        CropZone.PRICE -> "#38BDF8"
        CropZone.CHART -> "#A78BFA"
    }

    private fun zoneShortLabel(zone: CropZone): String = when (zone) {
        CropZone.PAIR -> "পেয়ার • PAIR"
        CropZone.PAYOUT -> "পেআউট • PAYOUT"
        CropZone.TIMER -> "টাইমার • TIMER"
        CropZone.PRICE -> "প্রাইস • PRICE"
        CropZone.CHART -> "চার্ট • CHART"
    }

    /**
     * Opens the Live Overlay Calibration Editor over the live Quotex screen.
     */
    fun showEditor(isLandscape: Boolean, initialCrops: Map<CropZone, NormalizedRect>) {
        // Ensure zero stale overlays or peek views exist before adding editor windows
        hideAllInternal(notifyQuickPeekEnd = false)

        editorIsLandscape = isLandscape
        val (displayW, displayH) = ScreenCoordinateMapper.getFullDisplayBounds(windowManager)

        // Add the 5 draggable & resizable crop boxes
        val orderedZones = listOf(
            CropZone.CHART,
            CropZone.PRICE,
            CropZone.PAIR,
            CropZone.PAYOUT,
            CropZone.TIMER
        )
        for (zone in orderedZones) {
            val rect = initialCrops[zone] ?: NormalizedRect(0.1f, 0.2f, 0.4f, 0.35f)
            val px = ScreenCoordinateMapper.toScreenRectPx(rect, displayW, displayH)
            val minW = dp(56)
            val minH = dp(44)
            val clamped = ScreenCoordinateMapper.clampScreenBox(
                leftPx = px.left,
                topPx = px.top,
                widthPx = px.width,
                heightPx = px.height,
                displayWidthPx = displayW,
                displayHeightPx = displayH,
                minWidthPx = minW,
                minHeightPx = minH
            )

            val lp = WindowManager.LayoutParams(
                clamped.width,
                clamped.height,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = clamped.left
                y = clamped.top
                applyCutoutMode(this)
            }

            val boxView = buildEditableBoxView(zone, lp, minW, minH)
            runCatching {
                windowManager.addView(boxView, lp)
                editorBoxes.add(EditableBox(zone, boxView, lp))
            }
        }

        // Add compact draggable top toolbar ABOVE the 5 boxes
        val toolbar = buildToolbarView(isLandscape)
        val tbWidth = (displayW - dp(24)).coerceIn(dp(280), dp(520))
        val tbParams = WindowManager.LayoutParams(
            tbWidth,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = dp(40)
            applyCutoutMode(this)
        }
        attachToolbarDrag(toolbar, tbParams)

        runCatching {
            windowManager.addView(toolbar, tbParams)
            toolbarView = toolbar
            toolbarParams = tbParams
        }
        isEditorShowing = true
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildEditableBoxView(
        zone: CropZone,
        lp: WindowManager.LayoutParams,
        minW: Int,
        minH: Int
    ): View {
        val accentHex = zoneColorHex(zone)
        val accentColor = Color.parseColor(accentHex)
        val fillColor = Color.argb(36, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

        val container = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(fillColor)
                setStroke(dp(2), accentColor)
                cornerRadius = dp(6).toFloat()
            }
            contentDescription = "${zone.label} live calibration crop box"
        }

        // Pill label anchored top-left
        val pill = TextView(context).apply {
            text = zoneShortLabel(zone)
            setTextColor(Color.parseColor("#041016"))
            textSize = 10f
            typeface = bnTypeface ?: Typeface.DEFAULT_BOLD
            setPadding(dp(6), dp(2), dp(6), dp(2))
            includeFontPadding = false
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(accentColor)
                cornerRadius = dp(4).toFloat()
            }
        }
        container.addView(
            pill,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.START
            ).apply {
                setMargins(dp(3), dp(3), 0, 0)
            }
        )

        // Drag entire box smoothly
        var dragStartX = 0
        var dragStartY = 0
        var touchStartX = 0f
        var touchStartY = 0f

        container.setOnTouchListener { _, event ->
            val (displayW, displayH) = ScreenCoordinateMapper.getFullDisplayBounds(windowManager)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = lp.x
                    dragStartY = lp.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).roundToInt()
                    val dy = (event.rawY - touchStartY).roundToInt()
                    val clamped = ScreenCoordinateMapper.clampScreenBox(
                        leftPx = dragStartX + dx,
                        topPx = dragStartY + dy,
                        widthPx = lp.width,
                        heightPx = lp.height,
                        displayWidthPx = displayW,
                        displayHeightPx = displayH,
                        minWidthPx = minW,
                        minHeightPx = minH
                    )
                    lp.x = clamped.left
                    lp.y = clamped.top
                    runCatching { windowManager.updateViewLayout(container, lp) }
                    true
                }
                else -> true
            }
        }

        // Dedicated 48dp bottom-right resize handle touch target with crisp L-bracket visual
        val handle = ResizeCornerView(context, accentColor).apply {
            contentDescription = "Resize ${zone.label}"
        }
        var resizeStartW = 0
        var resizeStartH = 0
        var resizeTouchX = 0f
        var resizeTouchY = 0f

        handle.setOnTouchListener { v, event ->
            v.parent?.requestDisallowInterceptTouchEvent(true)
            val (displayW, displayH) = ScreenCoordinateMapper.getFullDisplayBounds(windowManager)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartW = lp.width
                    resizeStartH = lp.height
                    resizeTouchX = event.rawX
                    resizeTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - resizeTouchX).roundToInt()
                    val dy = (event.rawY - resizeTouchY).roundToInt()
                    val maxW = (displayW - lp.x).coerceAtLeast(minW)
                    val maxH = (displayH - lp.y).coerceAtLeast(minH)
                    lp.width = (resizeStartW + dx).coerceIn(minW, maxW)
                    lp.height = (resizeStartH + dy).coerceIn(minH, maxH)
                    runCatching { windowManager.updateViewLayout(container, lp) }
                    true
                }
                else -> true
            }
        }

        container.addView(
            handle,
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM or Gravity.END)
        )

        return container
    }

    private fun buildToolbarView(isLandscape: Boolean): LinearLayout {
        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#F50B1117"))
                setStroke(dp(1), Color.parseColor("#2B3E52"))
            }
            elevation = dp(16).toFloat()

            // Header row (drag handle for toolbar)
            val headerRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(2), 0, dp(2), dp(6))
            }
            val title = TextView(context).apply {
                text = "লাইভ বক্স এডিট (ড্র্যাগ করুন)"
                setTextColor(Color.parseColor("#F1F5F9"))
                textSize = 12f
                typeface = bnTypeface ?: Typeface.DEFAULT_BOLD
            }
            val modeBadge = TextView(context).apply {
                text = if (isLandscape) "LANDSCAPE" else "PORTRAIT"
                setTextColor(Color.parseColor("#00E5FF"))
                textSize = 10f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                setPadding(dp(7), dp(2), dp(7), dp(2))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(6).toFloat()
                    setColor(Color.parseColor("#003844"))
                    setStroke(dp(1), Color.parseColor("#00E5FF"))
                }
            }
            headerRow.addView(
                title,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
            headerRow.addView(modeBadge)
            addView(headerRow)
            toolbarModeBadge = modeBadge

            // 3 compact 48dp action buttons: টেস্ট OCR | সেভ ও হাইড | বাতিল
            val btnRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            }
            val testBtn = createToolbarButton("টেস্ট OCR", "#003844", "#00E5FF", "#00E5FF") {
                val draft = readCurrentNormalizedCrops()
                onTestOcrRequested(editorIsLandscape, draft)
            }
            val saveBtn = createToolbarButton("সেভ ও হাইড", "#063727", "#10B981", "#10B981") {
                val finalCrops = readCurrentNormalizedCrops()
                val landscape = editorIsLandscape
                hideEditor()
                onSaveAndHide(landscape, finalCrops)
            }
            val cancelBtn = createToolbarButton("বাতিল", "#3F1215", "#EF4444", "#EF4444") {
                hideEditor()
                onCancel()
            }

            btnRow.addView(testBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(6) })
            btnRow.addView(saveBtn, LinearLayout.LayoutParams(0, dp(48), 1.1f).apply { marginEnd = dp(6) })
            btnRow.addView(cancelBtn, LinearLayout.LayoutParams(0, dp(48), 0.75f))
            addView(btnRow)
            toolbarTestBtn = testBtn

            // Parsed OCR preview readout strip (hidden until টেস্ট OCR runs)
            val resultStrip = TextView(context).apply {
                text = ""
                setTextColor(Color.parseColor("#F1F5F9"))
                textSize = 11f
                typeface = monoTypeface ?: Typeface.MONOSPACE
                setPadding(dp(8), dp(6), dp(8), dp(6))
                visibility = View.GONE
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(8).toFloat()
                    setColor(Color.parseColor("#111B24"))
                    setStroke(dp(1), Color.parseColor("#1E2C3A"))
                }
            }
            addView(
                resultStrip,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(6) }
            )
            toolbarResultText = resultStrip
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachToolbarDrag(toolbar: View, lp: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        toolbar.setOnTouchListener { _, event ->
            val (displayW, displayH) = ScreenCoordinateMapper.getFullDisplayBounds(windowManager)
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).roundToInt()
                    val dy = (event.rawY - touchY).roundToInt()
                    val maxOffsetX = (displayW / 3).coerceAtLeast(100)
                    lp.x = (startX + dx).coerceIn(-maxOffsetX, maxOffsetX)
                    lp.y = (startY + dy).coerceIn(dp(8), (displayH - dp(120)).coerceAtLeast(dp(8)))
                    runCatching { windowManager.updateViewLayout(toolbar, lp) }
                    true
                }
                else -> true
            }
        }
    }

    private fun createToolbarButton(
        label: String,
        bgHex: String,
        fgHex: String,
        strokeHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            textSize = 11.5f
            typeface = bnTypeface ?: Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor(fgHex))
            maxLines = 1
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor(Color.parseColor(bgHex))
                setStroke(dp(1), Color.parseColor(strokeHex))
            }
            setOnClickListener { onClick() }
        }
    }

    /**
     * Exact screen-space coordinate extraction: reads every box's physical position via
     * View.getLocationOnScreen() divided by full physical WindowMetrics.bounds (0.0f..1.0f).
     */
    fun readCurrentNormalizedCrops(): Map<CropZone, NormalizedRect> {
        val (displayW, displayH) = ScreenCoordinateMapper.getFullDisplayBounds(windowManager)
        val result = mutableMapOf<CropZone, NormalizedRect>()
        val loc = IntArray(2)
        for (box in editorBoxes) {
            box.view.getLocationOnScreen(loc)
            val widthPx = if (box.view.width > 0) box.view.width else box.params.width
            val heightPx = if (box.view.height > 0) box.view.height else box.params.height
            val leftPx = if (box.view.isLaidOut) loc[0] else box.params.x
            val topPx = if (box.view.isLaidOut) loc[1] else box.params.y
            result[box.zone] = ScreenCoordinateMapper.toNormalizedRect(
                screenLeftPx = leftPx,
                screenTopPx = topPx,
                widthPx = widthPx,
                heightPx = heightPx,
                displayWidthPx = displayW,
                displayHeightPx = displayH
            )
        }
        return result
    }

    /**
     * Temporarily hides all 5 box borders and toolbar for 1 MediaProjection capture frame
     * so overlay lines NEVER pollute live Test OCR.
     */
    fun setCaptureHidden(hidden: Boolean) {
        val vis = if (hidden) View.GONE else View.VISIBLE
        for (box in editorBoxes) {
            box.view.visibility = vis
        }
        toolbarView?.visibility = vis
    }

    fun showTestOcrStatus(message: String, isOk: Boolean = true) {
        toolbarResultText?.apply {
            visibility = View.VISIBLE
            text = message
            setTextColor(Color.parseColor(if (isOk) "#10B981" else "#F59E0B"))
        }
        toolbarTestBtn?.isEnabled = true
    }

    fun setTestOcrRunning(running: Boolean) {
        toolbarTestBtn?.apply {
            isEnabled = !running
            text = if (running) "স্ক্যান..." else "টেস্ট OCR"
        }
    }

    /**
     * Flashes the 5 saved crop box outlines read-only using FLAG_NOT_TOUCHABLE (100% touch-through)
     * for [durationMs] (default 3,000 ms), then automatically removes them via WindowManager.removeView().
     */
    fun showQuickPeek(
        crops: Map<CropZone, NormalizedRect>,
        durationMs: Long = 3000L
    ) {
        if (isEditorShowing) return
        hideQuickPeek(notifyFinished = false)

        val (displayW, displayH) = ScreenCoordinateMapper.getFullDisplayBounds(windowManager)
        for ((zone, rect) in crops) {
            val px = ScreenCoordinateMapper.toScreenRectPx(rect, displayW, displayH)
            val accentColor = Color.parseColor(zoneColorHex(zone))
            val fillColor = Color.argb(26, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))

            val outlineView = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    setColor(fillColor)
                    setStroke(dp(2), accentColor)
                    cornerRadius = dp(6).toFloat()
                }
                val tag = TextView(context).apply {
                    text = zone.label
                    setTextColor(Color.parseColor("#041016"))
                    textSize = 9f
                    typeface = monoTypeface ?: Typeface.MONOSPACE
                    setPadding(dp(5), dp(1), dp(5), dp(1))
                    includeFontPadding = false
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        setColor(accentColor)
                        cornerRadius = dp(4).toFloat()
                    }
                }
                addView(
                    tag,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP or Gravity.START
                    ).apply { setMargins(dp(3), dp(3), 0, 0) }
                )
            }

            val lp = WindowManager.LayoutParams(
                px.width,
                px.height,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = px.left
                y = px.top
                applyCutoutMode(this)
            }

            runCatching {
                windowManager.addView(outlineView, lp)
                quickPeekViews.add(outlineView)
            }
        }

        if (quickPeekViews.isNotEmpty()) {
            isQuickPeekShowing = true
            val runnable = Runnable { hideQuickPeek(notifyFinished = true) }
            quickPeekDismissRunnable = runnable
            mainHandler.postDelayed(runnable, durationMs.coerceIn(500L, 10_000L))
        }
    }

    /**
     * Truly removes all 5 edit boxes and the top toolbar via WindowManager.removeView().
     */
    fun hideEditor() {
        for (box in editorBoxes) {
            runCatching { windowManager.removeView(box.view) }
        }
        editorBoxes.clear()
        toolbarView?.let { runCatching { windowManager.removeView(it) } }
        toolbarView = null
        toolbarParams = null
        toolbarResultText = null
        toolbarTestBtn = null
        toolbarModeBadge = null
        isEditorShowing = false
    }

    fun hideQuickPeek(notifyFinished: Boolean = true) {
        quickPeekDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        quickPeekDismissRunnable = null
        val hadViews = quickPeekViews.isNotEmpty() || isQuickPeekShowing
        for (v in quickPeekViews) {
            runCatching { windowManager.removeView(v) }
        }
        quickPeekViews.clear()
        isQuickPeekShowing = false
        if (hadViews && notifyFinished) {
            onQuickPeekFinished()
        }
    }

    fun hideAll() {
        hideAllInternal(notifyQuickPeekEnd = false)
    }

    private fun hideAllInternal(notifyQuickPeekEnd: Boolean) {
        hideQuickPeek(notifyFinished = notifyQuickPeekEnd)
        hideEditor()
    }

    /**
     * Crisp L-bracket corner resize indicator rendered inside a 48dp touch-target handle.
     */
    private class ResizeCornerView(
        context: Context,
        private val accentColor: Int
    ) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentColor
            style = Paint.Style.STROKE
            strokeWidth = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 3f, resources.displayMetrics
            )
            strokeCap = Paint.Cap.ROUND
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 11, 17, 23)
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val pad = width * 0.22f
            val r = width - pad
            val b = height - pad
            val arm = width * 0.38f

            canvas.drawCircle(width * 0.62f, height * 0.62f, width * 0.28f, dotPaint)
            canvas.drawLine(r - arm, b, r, b, paint)
            canvas.drawLine(r, b - arm, r, b, paint)
        }
    }
}
