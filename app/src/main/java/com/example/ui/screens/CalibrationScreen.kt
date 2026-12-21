package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.CropZone
import com.example.domain.DefaultCropPresets
import com.example.domain.NormalizedRect
import com.example.domain.ScannerSettings
import com.example.engine.PriceMaskMode
import com.example.engine.PriceParseResult
import com.example.engine.PriceSanityParser
import com.example.engine.QuotexAnchorDetector
import com.example.ui.CalibrationOcrPreview
import com.example.ui.components.ObsidianCard
import com.example.ui.theme.AmberWarn
import com.example.ui.theme.CrimsonBear
import com.example.ui.theme.CyanPulse
import com.example.ui.theme.CyanPulseDim
import com.example.ui.theme.EmeraldBull
import com.example.ui.theme.EmeraldBullDim
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkOnAccent
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.MonoTextStyles
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.ObsidianOutline
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceHigh
import kotlin.math.roundToInt

private fun zoneColor(zone: CropZone): Color = when (zone) {
    CropZone.PRICE -> CyanPulse
    CropZone.PAYOUT -> AmberWarn
    CropZone.TIMER -> EmeraldBull
    CropZone.PAIR -> Color(0xFF38BDF8)
    CropZone.CHART -> Color(0xFFA78BFA)
}

@Composable
fun CalibrationScreen(
    settings: ScannerSettings,
    portraitSample: Bitmap?,
    landscapeSample: Bitmap?,
    ocrPreview: CalibrationOcrPreview?,
    isOcrRunning: Boolean,
    sampleError: String?,
    onPickSample: (isLandscape: Boolean, Uri) -> Unit,
    onClearSample: (isLandscape: Boolean) -> Unit,
    onRunTestOcr: (
        isLandscape: Boolean,
        Map<CropZone, NormalizedRect>,
        buyAnchor: NormalizedRect,
        sellAnchor: NormalizedRect,
        useCalibratedAnchors: Boolean,
        useHighContrastFallback: Boolean
    ) -> Unit,
    onClearOcrPreview: () -> Unit,
    onToggleHighContrastFallback: (Boolean) -> Unit,
    onToggleUseCalibratedAnchors: (Boolean) -> Unit,
    onSaveAnchors: (isLandscape: Boolean, buyAnchor: NormalizedRect, sellAnchor: NormalizedRect) -> Unit,
    onSave: (isLandscape: Boolean, Map<CropZone, NormalizedRect>) -> Unit,
    onReset: (isLandscape: Boolean) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    var editingLandscape by remember { mutableStateOf(false) }
    var draftCrops by remember { mutableStateOf(settings.portraitCrops) }
    var draftBuyAnchor by remember {
        mutableStateOf(settings.portraitBuyAnchor ?: QuotexAnchorDetector.defaultBuyRegion(false))
    }
    var draftSellAnchor by remember {
        mutableStateOf(settings.portraitSellAnchor ?: QuotexAnchorDetector.defaultSellRegion(false))
    }
    var savedToast by remember { mutableStateOf(false) }

    val activeSample = if (editingLandscape) landscapeSample else portraitSample
    val activeImageBitmap = remember(activeSample) {
        activeSample?.takeIf { !it.isRecycled }?.asImageBitmap()
    }
    val canvasAspectRatio = remember(activeSample, editingLandscape) {
        if (activeSample != null && activeSample.height > 0) {
            (activeSample.width.toFloat() / activeSample.height.toFloat()).coerceIn(0.45f, 2.2f)
        } else {
            if (editingLandscape) 16f / 9f else 9f / 14f
        }
    }

    // Zero-permission Android Photo Picker (ImageOnly)
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            onPickSample(editingLandscape, uri)
            savedToast = false
        }
    }

    // Isolation self-test state
    var testInput by remember { mutableStateOf("1792.84 - 92%") }
    var testLastValidPrice by remember { mutableStateOf("1792.84") }
    val testResult = remember(testInput, testLastValidPrice) {
        PriceSanityParser.parsePrice(
            rawText = testInput,
            previousValidPrice = testLastValidPrice.toDoubleOrNull(),
            lastKnownPayout = 92
        )
    }

    LaunchedEffect(
        editingLandscape,
        settings.portraitCrops,
        settings.landscapeCrops,
        settings.portraitBuyAnchor,
        settings.portraitSellAnchor,
        settings.landscapeBuyAnchor,
        settings.landscapeSellAnchor
    ) {
        draftCrops = if (editingLandscape) settings.landscapeCrops else settings.portraitCrops
        draftBuyAnchor = if (editingLandscape) {
            settings.landscapeBuyAnchor ?: QuotexAnchorDetector.defaultBuyRegion(true)
        } else {
            settings.portraitBuyAnchor ?: QuotexAnchorDetector.defaultBuyRegion(false)
        }
        draftSellAnchor = if (editingLandscape) {
            settings.landscapeSellAnchor ?: QuotexAnchorDetector.defaultSellRegion(true)
        } else {
            settings.portraitSellAnchor ?: QuotexAnchorDetector.defaultSellRegion(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianBg),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("calibration_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Text(
                        text = stringResource(R.string.label_calibration_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                Text(
                    text = if (editingLandscape) "LANDSCAPE" else "PORTRAIT",
                    style = MonoTextStyles.microMetric,
                    color = CyanPulse
                )
            }

            // Tip Banner: Live Overlay Calibration vs Static Photo-Picker Fallback
            ObsidianCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = CyanPulse.copy(alpha = 0.4f)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "লাইভ বক্স এডিট (প্রস্তাবিত) • বাবল মেনু থেকে",
                        style = MaterialTheme.typography.titleSmall,
                        color = CyanPulse
                    )
                    Text(
                        text = "Quotex চালু করে ফ্লোটিং বাবল মেনু থেকে \"লাইভ বক্স এডিট\" ও \"বক্স দেখান (৩ সে.)\" ব্যবহার করুন। এই স্ক্রিনটি অফলাইন স্ক্রিনশট ফলব্যাক হিসেবেও কাজ করবে।",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                }
            }

            // Orientation Selector (separate crops + separate screenshot per orientation)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = !editingLandscape,
                    onClick = {
                        if (editingLandscape) {
                            editingLandscape = false
                            savedToast = false
                            onClearOcrPreview()
                        }
                    },
                    label = { Text("Portrait (লম্বালম্বি)") },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("calibration_portrait_chip"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanPulseDim,
                        selectedLabelColor = CyanPulse,
                        containerColor = ObsidianSurface,
                        labelColor = InkSecondary
                    )
                )
                FilterChip(
                    selected = editingLandscape,
                    onClick = {
                        if (!editingLandscape) {
                            editingLandscape = true
                            savedToast = false
                            onClearOcrPreview()
                        }
                    },
                    label = { Text("Landscape (আড়াআড়ি)") },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("calibration_landscape_chip"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanPulseDim,
                        selectedLabelColor = CyanPulse,
                        containerColor = ObsidianSurface,
                        labelColor = InkSecondary
                    )
                )
            }

            // OCR Hardening toggles: Auto vs Calibrated Buy/Sell anchors + High-Contrast Pill Fallback
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = settings.useCalibratedAnchors,
                    onClick = { onToggleUseCalibratedAnchors(!settings.useCalibratedAnchors) },
                    label = {
                        Text(
                            if (settings.useCalibratedAnchors) "ক্যালিব্রেটেড অ্যানকর" else "অটো অ্যানকর",
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("toggle_calibrated_anchors_chip"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldBullDim,
                        selectedLabelColor = EmeraldBull,
                        containerColor = ObsidianSurface,
                        labelColor = InkSecondary
                    )
                )
                FilterChip(
                    selected = settings.useHighContrastFallback,
                    onClick = { onToggleHighContrastFallback(!settings.useHighContrastFallback) },
                    label = {
                        Text(
                            if (settings.useHighContrastFallback) "ফলব্যাক মাস্ক: ON" else "শুধু ব্লু পিল",
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("toggle_fallback_mask_chip"),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = CyanPulseDim,
                        selectedLabelColor = CyanPulse,
                        containerColor = ObsidianSurface,
                        labelColor = InkSecondary
                    )
                )
            }

            // Gallery Screenshot Picker & Live OCR Test Action Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                        .testTag("pick_screenshot_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddPhotoAlternate,
                        contentDescription = null,
                        tint = CyanPulse,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_pick_screenshot),
                        color = CyanPulse,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                Button(
                    onClick = {
                        onRunTestOcr(
                            editingLandscape,
                            draftCrops,
                            draftBuyAnchor,
                            draftSellAnchor,
                            settings.useCalibratedAnchors,
                            settings.useHighContrastFallback
                        )
                    },
                    enabled = activeImageBitmap != null && !isOcrRunning,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("test_ocr_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = EmeraldBullDim,
                        contentColor = EmeraldBull,
                        disabledContainerColor = ObsidianSurfaceHigh,
                        disabledContentColor = InkMuted
                    ),
                    border = if (activeImageBitmap != null) {
                        BorderStroke(1.dp, EmeraldBull.copy(alpha = 0.6f))
                    } else null,
                    contentPadding = PaddingValues(horizontal = 10.dp)
                ) {
                    if (isOcrRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = EmeraldBull,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.DocumentScanner,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_test_ocr),
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1
                    )
                }

                if (activeImageBitmap != null) {
                    IconButton(
                        onClick = {
                            onClearSample(editingLandscape)
                            savedToast = false
                        },
                        modifier = Modifier.testTag("clear_screenshot_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.action_clear_screenshot),
                            tint = CrimsonBear
                        )
                    }
                }
            }

            if (sampleError != null) {
                Text(
                    text = sampleError,
                    style = MaterialTheme.typography.bodySmall,
                    color = CrimsonBear
                )
            }

            // Interactive Draggable & Resizable Crop Canvas matched to Screenshot Aspect Ratio
            ObsidianCard(
                modifier = Modifier.fillMaxWidth(),
                borderColor = ObsidianOutline
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "ড্র্যাগ করে সরান, কোণার ডট দিয়ে আকার বদলান",
                            style = MaterialTheme.typography.bodySmall,
                            color = InkSecondary
                        )
                        if (activeSample != null) {
                            Text(
                                text = "${activeSample.width}x${activeSample.height}",
                                style = MonoTextStyles.microMetric,
                                color = CyanPulse
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(canvasAspectRatio)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xFF04070B))
                            .border(1.dp, ObsidianOutline, RoundedCornerShape(14.dp))
                    ) {
                        val density = LocalDensity.current
                        val containerW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                        val containerH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

                        // Loaded Quotex screenshot backdrop (exact 0..1 aspect-matched FillBounds)
                        if (activeImageBitmap != null) {
                            Image(
                                bitmap = activeImageBitmap,
                                contentDescription = "Quotex calibration screenshot",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                            // Gentle dark scrim so colored crop borders & labels stay legible over bright charts
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.22f))
                            )
                        } else {
                            // Empty hint badge when no screenshot is selected yet
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ObsidianSurfaceHigh.copy(alpha = 0.4f),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth(0.92f)
                                        .height(34.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Quotex Buy / Sell Zone (NEVER SCAN)",
                                            style = MonoTextStyles.microMetric,
                                            color = CrimsonBear.copy(alpha = 0.7f)
                                        )
                                    }
                                }
                            }
                        }

                        // 5 Draggable & Resizable Crop Zones
                        CropZone.entries.forEach { zone ->
                            val rect = draftCrops[zone] ?: return@forEach
                            val color = zoneColor(zone)
                            val boxX = (rect.left * containerW).roundToInt()
                            val boxY = (rect.top * containerH).roundToInt()
                            val boxW = with(density) { (rect.width * containerW).toDp() }
                            val boxH = with(density) { (rect.height * containerH).toDp() }

                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(boxX, boxY) }
                                    .size(boxW, boxH)
                                    .background(color.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                                    .border(1.75.dp, color, RoundedCornerShape(6.dp))
                                    .pointerInput(zone, editingLandscape, containerW, containerH) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val current = draftCrops[zone] ?: return@detectDragGestures
                                            val dx = dragAmount.x / containerW
                                            val dy = dragAmount.y / containerH
                                            val newLeft = (current.left + dx).coerceIn(0f, 1f - current.width)
                                            val newTop = (current.top + dy).coerceIn(0f, 1f - current.height)
                                            draftCrops = draftCrops + (zone to NormalizedRect(
                                                newLeft,
                                                newTop,
                                                newLeft + current.width,
                                                newTop + current.height
                                            ).clamped())
                                            savedToast = false
                                        }
                                    }
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(bottomEnd = 6.dp),
                                    color = Color(0xCC060A0F),
                                    modifier = Modifier.align(Alignment.TopStart)
                                ) {
                                    Text(
                                        text = zone.label,
                                        style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                                        color = color,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }

                                // Bottom-right resize handle
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .size(22.dp)
                                        .background(color, CircleShape)
                                        .border(1.5.dp, ObsidianBg, CircleShape)
                                        .pointerInput(zone, editingLandscape, containerW, containerH) {
                                            detectDragGestures { change, dragAmount ->
                                                change.consume()
                                                val current = draftCrops[zone] ?: return@detectDragGestures
                                                val dx = dragAmount.x / containerW
                                                val dy = dragAmount.y / containerH
                                                draftCrops = draftCrops + (zone to NormalizedRect(
                                                    current.left,
                                                    current.top,
                                                    current.right + dx,
                                                    current.bottom + dy
                                                ).clamped())
                                                savedToast = false
                                            }
                                        }
                                )
                            }
                        }

                        // Optional draggable Buy/Sell Anchor boxes when Calibrated Anchor mode is ON
                        if (settings.useCalibratedAnchors) {
                            DraggableAnchorBox(
                                label = "BUY ANCHOR",
                                rect = draftBuyAnchor,
                                color = EmeraldBull,
                                containerW = containerW,
                                containerH = containerH,
                                onUpdate = {
                                    draftBuyAnchor = it
                                    savedToast = false
                                }
                            )
                            DraggableAnchorBox(
                                label = "SELL ANCHOR",
                                rect = draftSellAnchor,
                                color = CrimsonBear,
                                containerW = containerW,
                                containerH = containerH,
                                onUpdate = {
                                    draftSellAnchor = it
                                    savedToast = false
                                }
                            )
                        }
                    }
                }
            }

            // Save & Reset actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        draftCrops = if (editingLandscape) DefaultCropPresets.landscape() else DefaultCropPresets.portrait()
                        draftBuyAnchor = QuotexAnchorDetector.defaultBuyRegion(editingLandscape)
                        draftSellAnchor = QuotexAnchorDetector.defaultSellRegion(editingLandscape)
                        onReset(editingLandscape)
                        onSaveAnchors(editingLandscape, draftBuyAnchor, draftSellAnchor)
                        savedToast = false
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("reset_crops_button"),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, ObsidianOutline)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, tint = InkSecondary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_reset_crops), color = InkSecondary)
                }
                Button(
                    onClick = {
                        onSave(editingLandscape, draftCrops)
                        onSaveAnchors(editingLandscape, draftBuyAnchor, draftSellAnchor)
                        savedToast = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("save_crops_button"),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = CyanPulse,
                        contentColor = InkOnAccent
                    )
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_save_crops))
                }
            }

            if (savedToast) {
                Text(
                    text = "ক্রপ কোঅর্ডিনেট সংরক্ষিত হয়েছে (${if (editingLandscape) "Landscape" else "Portrait"})",
                    style = MaterialTheme.typography.bodySmall,
                    color = EmeraldBull
                )
            }

            // Live 5-Box Test OCR Results Card
            ObsidianCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("test_ocr_result_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.label_test_ocr_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (ocrPreview != null && ocrPreview.isLandscape == editingLandscape) {
                            Text(
                                text = "${ocrPreview.latencyMs}ms",
                                style = MonoTextStyles.microMetric,
                                color = if (ocrPreview.latencyMs > 1500L) AmberWarn else EmeraldBull
                            )
                        }
                    }

                    val activePreview = ocrPreview?.takeIf { it.isLandscape == editingLandscape }
                    if (activePreview == null) {
                        Text(
                            text = stringResource(R.string.label_test_ocr_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = InkMuted
                        )
                    } else {
                        val anchor = activePreview.anchorResult
                        OcrPreviewRow(
                            zone = "Quotex Anchors",
                            accent = if (anchor.isOnChart) EmeraldBull else AmberWarn,
                            raw = "Buy ${(anchor.buyCoverage * 100).toInt()}% • Sell ${(anchor.sellCoverage * 100).toInt()}%",
                            parsed = anchor.statusCode,
                            isOk = anchor.isOnChart
                        )
                        OcrPreviewRow(
                            zone = "Pair Name",
                            accent = zoneColor(CropZone.PAIR),
                            raw = activePreview.pairRaw,
                            parsed = activePreview.pairParsed?.let {
                                "$it ${if (activePreview.isOtc == true) "(OTC)" else "(REAL)"}"
                            } ?: "NOT FOUND",
                            isOk = activePreview.pairParsed != null
                        )
                        OcrPreviewRow(
                            zone = "Payout %",
                            accent = zoneColor(CropZone.PAYOUT),
                            raw = activePreview.payoutRaw,
                            parsed = activePreview.payoutParsed?.let { "$it%" } ?: "NOT FOUND",
                            isOk = activePreview.payoutParsed != null
                        )
                        OcrPreviewRow(
                            zone = "Candle Timer",
                            accent = zoneColor(CropZone.TIMER),
                            raw = activePreview.timerRaw,
                            parsed = activePreview.timerSeconds?.let { "${it}s" } ?: "NOT FOUND",
                            isOk = activePreview.timerSeconds != null
                        )
                        val priceOk = activePreview.priceResult is PriceParseResult.Valid
                        val priceParsedText = when (val pr = activePreview.priceResult) {
                            is PriceParseResult.Valid -> "ACCEPTED: ${pr.rawFormatted} (${pr.decimalCount}dp)"
                            is PriceParseResult.Rejected -> "REJECTED [${pr.reason}]"
                        }
                        OcrPreviewRow(
                            zone = "Price Pill • ${activePreview.maskMode.shortLabel}",
                            accent = zoneColor(CropZone.PRICE),
                            raw = activePreview.priceRaw,
                            parsed = priceParsedText,
                            isOk = priceOk
                        )
                        val maskedBmp = activePreview.maskedPriceBitmap
                        val maskedImageBitmap = remember(maskedBmp) {
                            maskedBmp?.takeIf { !it.isRecycled }?.asImageBitmap()
                        }
                        if (maskedImageBitmap != null) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color.White,
                                border = BorderStroke(1.dp, CyanPulse.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("masked_price_pill_preview")
                            ) {
                                Image(
                                    bitmap = maskedImageBitmap,
                                    contentDescription = "Binary masked live price pill preview",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(6.dp)
                                )
                            }
                        }
                        val candle = activePreview.candle
                        OcrPreviewRow(
                            zone = "Candle Area",
                            accent = zoneColor(CropZone.CHART),
                            raw = "px bull:${candle.bullPixelCount} bear:${candle.bearPixelCount}",
                            parsed = "${candle.color.label} • Body ${(candle.bodyRatio * 100).toInt()}% • U ${(candle.upperWickRatio * 100).toInt()}% • L ${(candle.lowerWickRatio * 100).toInt()}%",
                            isOk = candle.bullPixelCount + candle.bearPixelCount >= 12
                        )
                    }
                }
            }

            // Live Price / Payout Isolation Self-Test
            ObsidianCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "প্রাইস / পেআউট আইসোলেশন টেস্টার",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "1792.84 - 92% = 1700.84 ধরনের OCR ত্রুটি ব্লক হচ্ছে কিনা যাচাই করুন।",
                        style = MaterialTheme.typography.bodySmall,
                        color = InkSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = testLastValidPrice,
                            onValueChange = { testLastValidPrice = it },
                            label = { Text("আগের প্রাইস") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = testInput,
                            onValueChange = { testInput = it },
                            label = { Text("OCR টেস্ট স্ট্রিং") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("ocr_tester_input")
                        )
                    }
                    when (testResult) {
                        is PriceParseResult.Valid -> {
                            Text(
                                text = "ACCEPTED: ${testResult.price}",
                                style = MonoTextStyles.compactMetric,
                                color = EmeraldBull
                            )
                        }
                        is PriceParseResult.Rejected -> {
                            Text(
                                text = "REJECTED [${testResult.reason}] — নিরাপদভাবে ব্লক করা হয়েছে",
                                style = MonoTextStyles.compactMetric,
                                color = AmberWarn
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun OcrPreviewRow(
    zone: String,
    accent: Color,
    raw: String,
    parsed: String,
    isOk: Boolean
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = ObsidianSurfaceHigh,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = zone,
                    style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                    color = accent
                )
                Text(
                    text = parsed,
                    style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                    color = if (isOk) EmeraldBull else AmberWarn
                )
            }
            Text(
                text = "Raw: \"${raw.ifEmpty { "(empty)" }}\"",
                style = MonoTextStyles.microMetric,
                color = InkMuted,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DraggableAnchorBox(
    label: String,
    rect: NormalizedRect,
    color: Color,
    containerW: Float,
    containerH: Float,
    onUpdate: (NormalizedRect) -> Unit
) {
    val density = LocalDensity.current
    val boxX = (rect.left * containerW).roundToInt()
    val boxY = (rect.top * containerH).roundToInt()
    val boxW = with(density) { (rect.width * containerW).toDp() }
    val boxH = with(density) { (rect.height * containerH).toDp() }

    Box(
        modifier = Modifier
            .offset { IntOffset(boxX, boxY) }
            .size(boxW, boxH)
            .background(color.copy(alpha = 0.16f), RoundedCornerShape(6.dp))
            .border(1.75.dp, color, RoundedCornerShape(6.dp))
            .pointerInput(label, containerW, containerH) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val dx = dragAmount.x / containerW
                    val dy = dragAmount.y / containerH
                    val newLeft = (rect.left + dx).coerceIn(0f, 1f - rect.width)
                    val newTop = (rect.top + dy).coerceIn(0f, 1f - rect.height)
                    onUpdate(
                        NormalizedRect(
                            newLeft,
                            newTop,
                            newLeft + rect.width,
                            newTop + rect.height
                        ).clamped()
                    )
                }
            }
    ) {
        Surface(
            shape = RoundedCornerShape(bottomEnd = 6.dp),
            color = Color(0xCC060A0F),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            Text(
                text = label,
                style = MonoTextStyles.microMetric.copy(fontWeight = FontWeight.Bold),
                color = color,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}
