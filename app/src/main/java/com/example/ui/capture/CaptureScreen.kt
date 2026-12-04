package com.example.ui.capture

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.util.Log
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.analysis.ImageCropper
import com.example.analysis.LiveDetectionBox
import com.example.data.model.CapturedPaletteItem
import com.example.ui.components.ColorReadoutFormat
import com.example.ui.components.ObjectBoxesOverlay
import com.example.ui.components.ProportionalColorBar
import com.example.ui.components.RenameLabelDialog
import com.example.ui.components.SwatchDetailCard
import com.example.ui.components.rememberImageAspectRatio
import com.example.ui.theme.MonoFontFamily
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.roundToInt

private const val TAG = "CaptureScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(
    viewModel: CaptureViewModel,
    onOpenDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeAndSavePickedPhoto(context, uri)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }

    var previewWidth by remember { mutableIntStateOf(0) }
    var previewHeight by remember { mutableIntStateOf(0) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    LaunchedEffect(uiState.isFlashOn, camera) {
        camera?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(uiState.isFlashOn)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF100F16))
    ) {
        if (hasCameraPermission) {
            CameraPreviewView(
                onPreviewSizeChanged = { w, h ->
                    previewWidth = w
                    previewHeight = h
                },
                onImageCaptureReady = { imageCapture = it },
                onCameraReady = { camera = it },
                onAnalysisFrame = { bitmap ->
                    viewModel.onLiveSceneFrame(bitmap, previewWidth, previewHeight)
                },
                modifier = Modifier.fillMaxSize()
            )

            // Live Multi-Object Bounding Rectangles ONLY (no center rectangle)
            LiveObjectBoxesOverlay(
                detections = uiState.liveDetections,
                modifier = Modifier.fillMaxSize()
            )

            // Top Expressive Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF171520).copy(alpha = 0.72f),
                        modifier = Modifier.border(
                            1.dp,
                            Color.White.copy(alpha = 0.16f),
                            CircleShape
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(
                                        uiState.liveDetections.firstOrNull()?.let { Color(it.dominantArgb) }
                                            ?: MaterialTheme.colorScheme.primary
                                    )
                            )
                            Text(
                                text = stringResource(R.string.capture_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF171520).copy(alpha = 0.72f),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .clip(CircleShape)
                                .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                .clickable {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("pick_photo_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PhotoLibrary,
                                    contentDescription = stringResource(R.string.gallery_pick_cd),
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.gallery_pick_label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                        }

                        if (camera?.cameraInfo?.hasFlashUnit() != false) {
                            Surface(
                                shape = CircleShape,
                                color = if (uiState.isFlashOn) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color(0xFF171520).copy(alpha = 0.72f)
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                    .clickable { viewModel.toggleFlash() }
                                    .testTag("flash_toggle_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (uiState.isFlashOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                        contentDescription = stringResource(R.string.flash_toggle_cd),
                                        tint = if (uiState.isFlashOn) MaterialTheme.colorScheme.onPrimary else Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Live Object Count & Dominant Color Dots Pill
                LiveSceneStatusBanner(
                    detections = uiState.liveDetections,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }

            // Bottom Shutter Controls (above floating 3-tab nav bar)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 96.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val hintText = when (uiState.liveDetections.size) {
                    0 -> stringResource(R.string.capture_hint_scanning)
                    1 -> stringResource(R.string.capture_hint_detected_single)
                    else -> stringResource(R.string.capture_hint_detected_multi, uiState.liveDetections.size)
                }
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f)
                )

                val haloColors = remember(uiState.liveDetections) {
                    uiState.liveDetections.map { Color(it.dominantArgb) }
                }

                ExpressiveShutterButton(
                    isAnalyzing = uiState.isAnalyzing,
                    sceneColors = haloColors,
                    onClick = {
                        if (settings.hapticsEnabled) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        }
                        val captureUseCase = imageCapture ?: return@ExpressiveShutterButton
                        captureUseCase.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    try {
                                        val bitmap = ImageCropper.imageProxyToUprightBitmap(image)
                                        viewModel.analyzeAndSaveCameraCapture(
                                            uprightBitmap = bitmap,
                                            previewWidth = previewWidth,
                                            previewHeight = previewHeight
                                        )
                                    } finally {
                                        image.close()
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    Log.e(TAG, "Image capture failed", exception)
                                    Toast.makeText(
                                        context,
                                        exception.localizedMessage ?: "Capture failed",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )
                    }
                )
            }
        } else {
            CameraPermissionView(
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onPickPhoto = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Analyzing Overlay Pill
        AnimatedVisibility(
            visible = uiState.isAnalyzing,
            enter = fadeIn() + scaleIn(initialScale = 0.9f),
            exit = fadeOut() + scaleOut(targetScale = 0.9f),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                tonalElevation = 8.dp,
                shadowElevation = 12.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(24.dp),
                        strokeWidth = 3.dp
                    )
                    Text(
                        text = stringResource(R.string.analyzing_object),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    // Captured Scene Multi-Object Result Sheet
    val captured = uiState.capturedResult
    if (captured != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val safeRegionIndex = uiState.selectedRegionIndex.coerceIn(
            0,
            (captured.regions.size - 1).coerceAtLeast(0)
        )
        val activeRegion = captured.regions.getOrNull(safeRegionIndex)
        var showRenameDialog by remember(captured.id, safeRegionIndex) { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissResult() },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CapturedResultSheetContent(
                item = captured,
                selectedRegionIndex = safeRegionIndex,
                colorFormat = settings.defaultColorFormat,
                onSelectRegion = { viewModel.selectResultRegion(it) },
                onCopyColor = { value ->
                    copyToClipboard(context, value)
                    if (settings.hapticsEnabled) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    Toast.makeText(
                        context,
                        context.getString(R.string.copied_color_toast, value),
                        Toast.LENGTH_SHORT
                    ).show()
                },
                onRequestRename = { showRenameDialog = true },
                onDelete = { viewModel.deleteCapturedResult(captured.id) },
                onOpenDetail = {
                    val id = captured.id
                    viewModel.dismissResult()
                    onOpenDetail(id)
                },
                onDone = { viewModel.dismissResult() }
            )
        }

        if (showRenameDialog && activeRegion != null) {
            RenameLabelDialog(
                initialLabel = activeRegion.label,
                onDismiss = { showRenameDialog = false },
                onSave = { newLabel ->
                    viewModel.renameResultRegion(captured.id, safeRegionIndex, newLabel)
                    showRenameDialog = false
                }
            )
        }
    }
}

@Composable
private fun CameraPreviewView(
    onPreviewSizeChanged: (Int, Int) -> Unit,
    onImageCaptureReady: (ImageCapture) -> Unit,
    onCameraReady: (Camera) -> Unit,
    onAnalysisFrame: (Bitmap) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdown()
        }
    }

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }

            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener({
                val cameraProvider = cameraProviderFuture.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                val capture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                    .also { analyzerUseCase ->
                        var lastProcessedMs = 0L
                        analyzerUseCase.setAnalyzer(analysisExecutor) { imageProxy ->
                            try {
                                val now = System.currentTimeMillis()
                                if (now - lastProcessedMs >= 240L) {
                                    lastProcessedMs = now
                                    val upright = ImageCropper.imageProxyToUprightBitmap(imageProxy)
                                    onAnalysisFrame(upright)
                                }
                            } catch (_: Exception) {
                                // Skip frame cleanly
                            } finally {
                                imageProxy.close()
                            }
                        }
                    }

                try {
                    cameraProvider.unbindAll()
                    val cam = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        capture,
                        analysis
                    )
                    onImageCaptureReady(capture)
                    onCameraReady(cam)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to bind CameraX use cases", e)
                }
            }, ContextCompat.getMainExecutor(context))

            previewView
        },
        modifier = modifier.onSizeChanged { size ->
            onPreviewSizeChanged(size.width, size.height)
        }
    )
}

@Composable
private fun LiveObjectBoxesOverlay(
    detections: List<LiveDetectionBox>,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        detections.forEach { box ->
            key(box.trackingId) {
                val animLeft by animateFloatAsState(
                    targetValue = box.left,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "liveL"
                )
                val animTop by animateFloatAsState(
                    targetValue = box.top,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "liveT"
                )
                val animRight by animateFloatAsState(
                    targetValue = box.right,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "liveR"
                )
                val animBottom by animateFloatAsState(
                    targetValue = box.bottom,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    ),
                    label = "liveB"
                )

                val leftPx = animLeft.coerceIn(0f, 1f) * widthPx
                val topPx = animTop.coerceIn(0f, 1f) * heightPx
                val rectWidthDp = with(density) {
                    ((animRight - animLeft).coerceAtLeast(0.06f) * widthPx).toDp()
                }
                val rectHeightDp = with(density) {
                    ((animBottom - animTop).coerceAtLeast(0.06f) * heightPx).toDp()
                }
                val boxColor = Color(box.dominantArgb)

                Box(
                    modifier = Modifier
                        .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                        .width(rectWidthDp)
                        .height(rectHeightDp)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val corner = 18.dp.toPx()
                        drawRoundRect(
                            color = boxColor.copy(alpha = 0.09f),
                            cornerRadius = CornerRadius(corner, corner)
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.65f),
                            cornerRadius = CornerRadius(corner, corner),
                            style = Stroke(width = 1.5.dp.toPx())
                        )

                        val tick = 18.dp.toPx().coerceAtMost(size.minDimension * 0.28f)
                        val strokeW = 3.5.dp.toPx()
                        // Top-left corner accent
                        drawLine(boxColor, Offset(corner * 0.4f, 0f), Offset(corner * 0.4f + tick, 0f), strokeW, StrokeCap.Round)
                        drawLine(boxColor, Offset(0f, corner * 0.4f), Offset(0f, corner * 0.4f + tick), strokeW, StrokeCap.Round)
                        // Top-right corner accent
                        drawLine(boxColor, Offset(size.width - corner * 0.4f, 0f), Offset(size.width - corner * 0.4f - tick, 0f), strokeW, StrokeCap.Round)
                        drawLine(boxColor, Offset(size.width, corner * 0.4f), Offset(size.width, corner * 0.4f + tick), strokeW, StrokeCap.Round)
                        // Bottom-left corner accent
                        drawLine(boxColor, Offset(corner * 0.4f, size.height), Offset(corner * 0.4f + tick, size.height), strokeW, StrokeCap.Round)
                        drawLine(boxColor, Offset(0f, size.height - corner * 0.4f), Offset(0f, size.height - corner * 0.4f - tick), strokeW, StrokeCap.Round)
                        // Bottom-right corner accent
                        drawLine(boxColor, Offset(size.width - corner * 0.4f, size.height), Offset(size.width - corner * 0.4f - tick, size.height), strokeW, StrokeCap.Round)
                        drawLine(boxColor, Offset(size.width, size.height - corner * 0.4f), Offset(size.width, size.height - corner * 0.4f - tick), strokeW, StrokeCap.Round)
                    }

                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF171520).copy(alpha = 0.82f),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .border(1.dp, boxColor.copy(alpha = 0.9f), CircleShape)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(boxColor)
                            )
                            Text(
                                text = box.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiveSceneStatusBanner(
    detections: List<LiveDetectionBox>,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(
        visible = detections.isNotEmpty(),
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
        modifier = modifier
    ) {
        Surface(
            shape = CircleShape,
            color = Color(0xFF171520).copy(alpha = 0.78f),
            modifier = Modifier.border(
                1.dp,
                Color.White.copy(alpha = 0.16f),
                CircleShape
            )
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy((-4).dp)) {
                    detections.forEach { box ->
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .clip(CircleShape)
                                .background(Color(box.dominantArgb))
                                .border(1.5.dp, Color(0xFF171520), CircleShape)
                        )
                    }
                }
                Text(
                    text = if (detections.size == 1) {
                        stringResource(R.string.objects_badge_single)
                    } else {
                        stringResource(R.string.objects_badge_multi, detections.size)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ExpressiveShutterButton(
    isAnalyzing: Boolean,
    sceneColors: List<Color>,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.88f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "shutterScale"
    )
    val outerCorner by animateDpAsState(
        targetValue = if (isPressed) 26.dp else 34.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "shutterCorner"
    )
    val infiniteTransition = rememberInfiniteTransition(label = "shutterHaloSpin")
    val ringRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 7000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringRotation"
    )

    val ringColors = remember(sceneColors) {
        when {
            sceneColors.size >= 2 -> sceneColors + sceneColors.first()
            sceneColors.size == 1 -> listOf(
                sceneColors.first(),
                Color(0xFF2B59FF),
                Color(0xFFFF6D42),
                sceneColors.first()
            )
            else -> listOf(
                Color(0xFF2B59FF),
                Color(0xFF19B58C),
                Color(0xFFFFB52E),
                Color(0xFFFF6D42),
                Color(0xFF2B59FF)
            )
        }
    }

    Box(
        modifier = Modifier
            .scale(scale)
            .size(94.dp)
            .clip(RoundedCornerShape(outerCorner))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !isAnalyzing,
                onClick = onClick
            )
            .testTag("shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        // Rotating Multi-Color Expressive Iris Halo
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = 4.dp.toPx()
            val inset = strokePx / 2f
            val cornerPx = outerCorner.toPx()

            drawRoundRect(
                color = Color(0xFF171520).copy(alpha = 0.55f),
                cornerRadius = CornerRadius(cornerPx, cornerPx)
            )

            rotate(ringRotation) {
                drawRoundRect(
                    brush = Brush.sweepGradient(ringColors),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = strokePx)
                )
            }
        }

        // Tactile Inner Ceramic Lens Core
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color.White, Color(0xFFF0EDE6))
                    )
                )
                .border(
                    width = 1.5.dp,
                    color = Color.Black.copy(alpha = 0.08f),
                    shape = RoundedCornerShape(24.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF171520).copy(alpha = 0.07f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.CameraAlt,
                    contentDescription = stringResource(R.string.capture_button_cd),
                    tint = Color(0xFF171520),
                    modifier = Modifier.size(26.dp)
                )
            }

            // Active color aperture indicator
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(ringColors.first())
                    .border(1.5.dp, Color.White, CircleShape)
            )
        }
    }
}

@Composable
private fun CameraPermissionView(
    onRequestPermission: () -> Unit,
    onPickPhoto: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 3.dp,
            modifier = Modifier.widthIn(max = 460.dp)
        ) {
            Column(
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.permission_camera_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.permission_camera_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(4.dp))

                Button(
                    onClick = onRequestPermission,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("grant_camera_permission_button")
                ) {
                    Text(
                        text = stringResource(R.string.permission_camera_cta),
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = onPickPhoto,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("permission_pick_photo_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.permission_or_pick_photo),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun CapturedResultSheetContent(
    item: CapturedPaletteItem,
    selectedRegionIndex: Int,
    colorFormat: ColorReadoutFormat,
    onSelectRegion: (Int) -> Unit,
    onCopyColor: (String) -> Unit,
    onRequestRename: () -> Unit,
    onDelete: () -> Unit,
    onOpenDetail: () -> Unit,
    onDone: () -> Unit
) {
    val activeRegion = item.regions.getOrNull(selectedRegionIndex)
    val displayLabel = activeRegion?.label ?: item.objectLabel
    val displayConfidence = activeRegion?.confidencePercent ?: item.confidencePercent
    val displaySecondary = activeRegion?.secondaryLabels ?: item.secondaryLabels
    val displaySwatches = activeRegion?.swatches ?: item.swatches
    val sceneAspectRatio = rememberImageAspectRatio(item.imagePath, fallback = 4f / 3f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Scene Preview with Object Rectangles Overlaid (tappable)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(sceneAspectRatio)
                .clip(RoundedCornerShape(26.dp))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(26.dp)
                )
        ) {
            AsyncImage(
                model = File(item.imagePath),
                contentDescription = stringResource(R.string.cropped_object_cd, displayLabel),
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
            ObjectBoxesOverlay(
                regions = item.regions,
                selectedIndex = selectedRegionIndex,
                onSelectRegion = onSelectRegion
            )
        }

        // Object Switcher Chips
        if (item.regions.size > 1) {
            Text(
                text = stringResource(R.string.scene_objects_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(item.regions) { idx, region ->
                    val isSelected = idx == selectedRegionIndex
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectRegion(idx) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(Color(region.dominantArgb))
                            )
                        },
                        label = {
                            Text(
                                text = region.label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        shape = CircleShape,
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        ),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("result_region_chip_$idx")
                    )
                }
            }
        }

        // Selected Object Header + Rename
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (item.regions.size == 1) {
                                "${stringResource(R.string.saved_to_history_badge)} · ${stringResource(R.string.objects_badge_single)}"
                            } else {
                                "${stringResource(R.string.saved_to_history_badge)} · ${stringResource(R.string.objects_badge_multi, item.regions.size)}"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = displayLabel,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    IconButton(
                        onClick = onRequestRename,
                        modifier = Modifier.testTag("result_rename_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.rename_object_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (displayConfidence > 0) {
                    Text(
                        text = stringResource(R.string.confidence_label, displayConfidence),
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (displaySecondary.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(16.dp)
                )
                displaySecondary.forEach { tag ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        ProportionalColorBar(swatches = displaySwatches, heightDp = 28)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            displaySwatches.forEachIndexed { idx, swatch ->
                SwatchDetailCard(
                    swatch = swatch,
                    format = colorFormat,
                    onCopy = onCopyColor,
                    modifier = Modifier.testTag("result_swatch_$idx")
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f))
                    .testTag("result_delete_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = stringResource(R.string.delete_cd),
                    tint = MaterialTheme.colorScheme.error
                )
            }

            FilledTonalButton(
                onClick = onOpenDetail,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("result_open_detail_button")
            ) {
                Text(stringResource(R.string.action_view_detail))
            }

            Button(
                onClick = onDone,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .testTag("result_done_button")
            ) {
                Text(stringResource(R.string.action_done))
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Color code", text))
}
