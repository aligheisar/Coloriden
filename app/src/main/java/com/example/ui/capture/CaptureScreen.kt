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
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.example.R
import com.example.analysis.ColorNamingEngine
import com.example.analysis.ImageCropper
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.ColorSwatchItem
import com.example.ui.components.ColorReadoutFormat
import com.example.ui.components.ProportionalColorBar
import com.example.ui.components.RenameLabelDialog
import com.example.ui.components.SwatchDetailCard
import com.example.ui.theme.MonoFontFamily
import java.io.File
import java.util.concurrent.Executors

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
                    viewModel.onLiveCenterFrame(bitmap, previewWidth, previewHeight)
                },
                modifier = Modifier.fillMaxSize()
            )

            // Center Target Rectangle Overlay
            CenterReticleOverlay(
                reticleSize = uiState.reticleSize,
                accentColor = uiState.liveSwatches.firstOrNull()?.let { Color(it.argb) }
                    ?: MaterialTheme.colorScheme.primary,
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
                                        uiState.liveSwatches.firstOrNull()?.let { Color(it.argb) }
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

                // Live Center Palette Strip
                LiveSwatchBanner(
                    swatches = uiState.liveSwatches,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
            }

            // Bottom Camera Action Controls (above floating nav bar)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(bottom = 94.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                ReticleSizeSelector(
                    selected = uiState.reticleSize,
                    onSelect = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.setReticleSize(it)
                    }
                )

                Text(
                    text = stringResource(R.string.capture_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.84f)
                )

                ExpressiveShutterButton(
                    isAnalyzing = uiState.isAnalyzing,
                    accentColor = uiState.liveSwatches.firstOrNull()?.let { Color(it.argb) }
                        ?: MaterialTheme.colorScheme.primary,
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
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

    // Captured Result Expressive Bottom Sheet
    val captured = uiState.capturedResult
    if (captured != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var showRenameDialog by remember(captured.id) { mutableStateOf(false) }

        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissResult() },
            sheetState = sheetState,
            shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            CapturedResultSheetContent(
                item = captured,
                onCopyColor = { value ->
                    copyToClipboard(context, value)
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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

        if (showRenameDialog) {
            RenameLabelDialog(
                initialLabel = captured.objectLabel,
                onDismiss = { showRenameDialog = false },
                onSave = { newLabel ->
                    viewModel.renameCapturedResult(captured.id, newLabel)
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
private fun CenterReticleOverlay(
    reticleSize: ReticleSize,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val widthFrac by animateFloatAsState(
        targetValue = reticleSize.widthFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "reticleW"
    )
    val heightFrac by animateFloatAsState(
        targetValue = reticleSize.heightFraction,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "reticleH"
    )

    Canvas(modifier = modifier) {
        val rectW = size.width * widthFrac
        val rectH = size.height * heightFrac
        val left = (size.width - rectW) / 2f
        val top = (size.height - rectH) / 2f
        val cornerPx = 30.dp.toPx()

        val cutoutPath = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(left, top, left + rectW, top + rectH),
                    cornerRadius = CornerRadius(cornerPx, cornerPx)
                )
            )
        }

        clipPath(cutoutPath, clipOp = ClipOp.Difference) {
            drawRect(color = Color(0x76100E18))
        }

        // Subtle crisp outline around the target rectangle
        drawRoundRect(
            color = Color.White.copy(alpha = 0.52f),
            topLeft = Offset(left, top),
            size = Size(rectW, rectH),
            cornerRadius = CornerRadius(cornerPx, cornerPx),
            style = Stroke(width = 1.5.dp.toPx())
        )

        // Expressive bold corner accents tinted with live dominant color
        val bracketLen = 28.dp.toPx()
        val strokeW = 4.dp.toPx()
        val inset = 2.dp.toPx()

        // Top-Left
        drawLine(
            color = accentColor,
            start = Offset(left + cornerPx * 0.55f, top + inset),
            end = Offset(left + cornerPx * 0.55f + bracketLen, top + inset),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = accentColor,
            start = Offset(left + inset, top + cornerPx * 0.55f),
            end = Offset(left + inset, top + cornerPx * 0.55f + bracketLen),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Top-Right
        drawLine(
            color = accentColor,
            start = Offset(left + rectW - cornerPx * 0.55f, top + inset),
            end = Offset(left + rectW - cornerPx * 0.55f - bracketLen, top + inset),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = accentColor,
            start = Offset(left + rectW - inset, top + cornerPx * 0.55f),
            end = Offset(left + rectW - inset, top + cornerPx * 0.55f + bracketLen),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Bottom-Left
        drawLine(
            color = accentColor,
            start = Offset(left + cornerPx * 0.55f, top + rectH - inset),
            end = Offset(left + cornerPx * 0.55f + bracketLen, top + rectH - inset),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = accentColor,
            start = Offset(left + inset, top + rectH - cornerPx * 0.55f),
            end = Offset(left + inset, top + rectH - cornerPx * 0.55f - bracketLen),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Bottom-Right
        drawLine(
            color = accentColor,
            start = Offset(left + rectW - cornerPx * 0.55f, top + rectH - inset),
            end = Offset(left + rectW - cornerPx * 0.55f - bracketLen, top + rectH - inset),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )
        drawLine(
            color = accentColor,
            start = Offset(left + rectW - inset, top + rectH - cornerPx * 0.55f),
            end = Offset(left + rectW - inset, top + rectH - cornerPx * 0.55f - bracketLen),
            strokeWidth = strokeW,
            cap = StrokeCap.Round
        )

        // Center point indicator
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = 3.5.dp.toPx(),
            center = Offset(size.width / 2f, size.height / 2f)
        )
    }
}

@Composable
private fun LiveSwatchBanner(
    swatches: List<ColorSwatchItem>,
    modifier: Modifier = Modifier
) {
    val primary = swatches.firstOrNull()
    AnimatedVisibility(
        visible = swatches.isNotEmpty(),
        enter = fadeIn(),
        exit = fadeOut(),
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
                    swatches.forEach { swatch ->
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(Color(swatch.argb))
                                .border(1.5.dp, Color(0xFF171520), CircleShape)
                        )
                    }
                }
                if (primary != null) {
                    Text(
                        text = primary.name,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = primary.hex,
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ReticleSizeSelector(
    selected: ReticleSize,
    onSelect: (ReticleSize) -> Unit
) {
    Surface(
        shape = CircleShape,
        color = Color(0xFF171520).copy(alpha = 0.76f),
        modifier = Modifier.border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ReticleSize.entries.forEach { size ->
                val isSelected = size == selected
                val label = when (size) {
                    ReticleSize.COMPACT -> stringResource(R.string.reticle_small)
                    ReticleSize.STANDARD -> stringResource(R.string.reticle_medium)
                    ReticleSize.WIDE -> stringResource(R.string.reticle_large)
                }
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary
                            else Color.Transparent
                        )
                        .clickable { onSelect(size) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("reticle_size_${size.name.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) MaterialTheme.colorScheme.onPrimary else Color.White.copy(alpha = 0.85f),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpressiveShutterButton(
    isAnalyzing: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "shutterScale"
    )

    Box(
        modifier = Modifier
            .scale(scale)
            .size(84.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(Color.White.copy(alpha = 0.18f))
            .border(3.dp, Color.White, RoundedCornerShape(30.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !isAnalyzing,
                onClick = onClick
            )
            .padding(8.dp)
            .testTag("shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(22.dp))
                .background(Color.White),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.CameraAlt,
                contentDescription = stringResource(R.string.capture_button_cd),
                tint = Color(0xFF171520),
                modifier = Modifier.size(30.dp)
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(accentColor)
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
    onCopyColor: (String) -> Unit,
    onRequestRename: () -> Unit,
    onDelete: () -> Unit,
    onOpenDetail: () -> Unit,
    onDone: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AsyncImage(
                model = File(item.imagePath),
                contentDescription = stringResource(R.string.cropped_object_cd, item.objectLabel),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(96.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .border(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                        RoundedCornerShape(24.dp)
                    )
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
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
                            text = stringResource(R.string.saved_to_history_badge),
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
                        text = item.objectLabel,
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

                if (item.confidencePercent > 0) {
                    Text(
                        text = stringResource(R.string.confidence_label, item.confidencePercent),
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (item.secondaryLabels.isNotEmpty()) {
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
                item.secondaryLabels.forEach { tag ->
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

        ProportionalColorBar(swatches = item.swatches, heightDp = 28)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item.swatches.forEachIndexed { idx, swatch ->
                SwatchDetailCard(
                    swatch = swatch,
                    format = ColorReadoutFormat.HEX,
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
