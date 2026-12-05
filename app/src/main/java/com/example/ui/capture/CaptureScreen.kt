package com.example.ui.capture

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.example.ui.components.HapticHelper
import com.example.ui.components.ObjectBoxesOverlay
import com.example.ui.components.ObjectSelectorChipRow
import com.example.ui.components.ProportionalColorBar
import com.example.ui.components.RenameLabelDialog
import com.example.ui.components.SwatchDetailCard
import com.example.ui.components.rememberImageAspectRatio
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.delay
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private const val TAG = "CaptureScreen"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureScreen(
    viewModel: CaptureViewModel,
    isTabActive: Boolean,
    onOpenDetail: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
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
            HapticHelper.performClick(context, view, settings.hapticsEnabled)
            viewModel.analyzeAndSavePickedPhoto(context, uri)
        }
    }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { msg ->
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }

    LaunchedEffect(uiState.savedObjectCountNotice) {
        uiState.savedObjectCountNotice?.let { count ->
            HapticHelper.performSuccess(context, view, settings.hapticsEnabled)
            val msg = if (count <= 1) {
                context.getString(R.string.saved_scene_toast_single)
            } else {
                context.getString(R.string.saved_scene_toast_multi, count)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            viewModel.clearSavedNotice()
        }
    }

    LaunchedEffect(uiState.capturedResult?.id) {
        if (uiState.capturedResult != null) {
            HapticHelper.performSuccess(context, view, settings.hapticsEnabled)
        }
    }

    LaunchedEffect(settings.liveDetectionEnabled) {
        viewModel.onLiveDetectionSettingChanged(settings.liveDetectionEnabled)
    }

    var previewWidth by remember { mutableIntStateOf(0) }
    var previewHeight by remember { mutableIntStateOf(0) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val captureExecutor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { captureExecutor.shutdownNow() }
        }
    }

    var showShutterFlash by remember { mutableStateOf(false) }
    LaunchedEffect(showShutterFlash) {
        if (showShutterFlash) {
            delay(150L)
            showShutterFlash = false
        }
    }

    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var lastFocusTriggerMs by remember { mutableLongStateOf(0L) }
    val focusInFlight = remember { AtomicBoolean(false) }

    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(850L)
            focusTapOffset = null
        }
    }

    LaunchedEffect(uiState.isFlashOn, camera, isTabActive) {
        runCatching {
            camera?.let { cam ->
                if (cam.cameraInfo.hasFlashUnit()) {
                    cam.cameraControl.enableTorch(isTabActive && uiState.isFlashOn)
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF100F16))
    ) {
        if (hasCameraPermission) {
            Box(modifier = Modifier.fillMaxSize()) {
                CameraPreviewView(
                    isTabActive = isTabActive,
                    liveDetectionEnabled = settings.liveDetectionEnabled,
                    onPreviewViewReady = { previewViewRef = it },
                    onPreviewSizeChanged = { w, h ->
                        previewWidth = w
                        previewHeight = h
                    },
                    onImageCaptureReady = { imageCapture = it },
                    onCameraReady = { camera = it },
                    canAcceptFrame = { isTabActive && viewModel.canAcceptLiveFrame() },
                    onLiveImageProxy = { imageProxy, isFrontCamera ->
                        viewModel.onLiveImageProxy(
                            context = context.applicationContext,
                            imageProxy = imageProxy,
                            previewWidth = previewWidth,
                            previewHeight = previewHeight,
                            isFrontCamera = isFrontCamera
                        )
                    },
                    modifier = Modifier.fillMaxSize()
                )

                // Live Multi-Object Bounding Rectangles with smooth temporal animation & confidence
                if (settings.liveDetectionEnabled) {
                    LiveObjectBoxesOverlay(
                        detections = uiState.liveDetections,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Dedicated tap-to-focus overlay above PreviewView (throttled & bounds-checked)
                if (isTabActive) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(camera, previewViewRef) {
                                detectTapGestures { offset ->
                                    if (!offset.x.isFinite() || !offset.y.isFinite()) return@detectTapGestures
                                    focusTapOffset = offset
                                    HapticHelper.performTap(context, view, settings.hapticsEnabled)

                                    val now = android.os.SystemClock.elapsedRealtime()
                                    if (now - lastFocusTriggerMs < 420L) return@detectTapGestures
                                    if (!focusInFlight.compareAndSet(false, true)) {
                                        if (now - lastFocusTriggerMs < 2500L) return@detectTapGestures
                                        focusInFlight.set(true)
                                    }
                                    lastFocusTriggerMs = now

                                    val started = runCatching {
                                        val pv = previewViewRef ?: return@runCatching false
                                        val cam = camera ?: return@runCatching false
                                        if (!pv.isAttachedToWindow || pv.width <= 16 || pv.height <= 16) {
                                            return@runCatching false
                                        }
                                        val safeX = offset.x.coerceIn(8f, (pv.width - 8).toFloat())
                                        val safeY = offset.y.coerceIn(8f, (pv.height - 8).toFloat())
                                        val point = pv.meteringPointFactory.createPoint(safeX, safeY)
                                        if (!point.x.isFinite() || !point.y.isFinite()) {
                                            return@runCatching false
                                        }
                                        val action = FocusMeteringAction.Builder(
                                            point,
                                            FocusMeteringAction.FLAG_AF
                                        )
                                            .setAutoCancelDuration(3, TimeUnit.SECONDS)
                                            .build()
                                        if (!cam.cameraInfo.isFocusMeteringSupported(action)) {
                                            return@runCatching false
                                        }
                                        val future = cam.cameraControl.startFocusAndMetering(action)
                                        future.addListener(
                                            {
                                                focusInFlight.set(false)
                                                runCatching { future.get() }
                                            },
                                            ContextCompat.getMainExecutor(context)
                                        )
                                        true
                                    }.getOrDefault(false)

                                    if (!started) {
                                        focusInFlight.set(false)
                                    }
                                }
                            }
                    )
                }

                // Tap-to-focus ring feedback
                val tapPos = focusTapOffset
                if (tapPos != null) {
                    FocusRingIndicator(offset = tapPos)
                }

                // Instant visual shutter flash when Capture is pressed
                AnimatedVisibility(
                    visible = showShutterFlash,
                    enter = fadeIn(animationSpec = tween(40)),
                    exit = fadeOut(animationSpec = tween(140)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.White.copy(alpha = 0.42f))
                    )
                }
            }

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
                                    HapticHelper.performTap(context, view, settings.hapticsEnabled)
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
                                    .clickable {
                                        HapticHelper.performTap(context, view, settings.hapticsEnabled)
                                        viewModel.toggleFlash()
                                    }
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

                // Live Object Count, Live-Off Badge, or Slow-Hardware Advisory
                if (!settings.liveDetectionEnabled) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF171520).copy(alpha = 0.78f),
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .border(1.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                            .testTag("live_off_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.capture_live_off_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    LiveSceneStatusBanner(
                        detections = uiState.liveDetections,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )

                    AnimatedVisibility(
                        visible = uiState.showSlowLiveHint,
                        enter = fadeIn() + scaleIn(initialScale = 0.94f),
                        exit = fadeOut() + scaleOut(targetScale = 0.94f),
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = Color(0xFF281D1A).copy(alpha = 0.9f),
                            modifier = Modifier
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                                    CircleShape
                                )
                                .testTag("slow_live_hint_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.capture_live_slow_tip),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier
                                        .clickable {
                                            HapticHelper.performTap(context, view, settings.hapticsEnabled)
                                            viewModel.disableLiveDetectionFromBanner()
                                        }
                                        .padding(vertical = 4.dp)
                                )
                                IconButton(
                                    onClick = { viewModel.dismissSlowLiveHint() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        tint = Color.White.copy(alpha = 0.8f),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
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
                val hintText = if (!settings.liveDetectionEnabled) {
                    stringResource(R.string.capture_hint_live_disabled)
                } else {
                    when (uiState.liveDetections.size) {
                        0 -> stringResource(R.string.capture_hint_scanning)
                        1 -> stringResource(R.string.capture_hint_detected_single)
                        else -> stringResource(R.string.capture_hint_detected_multi, uiState.liveDetections.size)
                    }
                }
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.88f)
                )

                ExpressiveShutterButton(
                    isAnalyzing = uiState.isAnalyzing,
                    onClick = {
                        val captureUseCase = imageCapture
                        if (captureUseCase == null) {
                            Toast.makeText(
                                context,
                                "Camera is still starting…",
                                Toast.LENGTH_SHORT
                            ).show()
                            return@ExpressiveShutterButton
                        }
                        if (!viewModel.beginCapturePending()) {
                            return@ExpressiveShutterButton
                        }
                        HapticHelper.performShutter(context, view, settings.hapticsEnabled)
                        showShutterFlash = true

                        try {
                            captureUseCase.takePicture(
                                captureExecutor,
                                object : ImageCapture.OnImageCapturedCallback() {
                                    override fun onCaptureSuccess(image: ImageProxy) {
                                        try {
                                            val bitmap = ImageCropper.imageProxyToUprightBitmap(
                                                imageProxy = image,
                                                maxDimension = 1280
                                            )
                                            viewModel.analyzeAndSaveCameraCapture(
                                                context = context,
                                                uprightBitmap = bitmap,
                                                previewWidth = previewWidth,
                                                previewHeight = previewHeight
                                            )
                                        } catch (t: Throwable) {
                                            Log.e(TAG, "Failed to process captured frame", t)
                                            viewModel.cancelCapturePending(
                                                t.localizedMessage ?: "Capture failed"
                                            )
                                        } finally {
                                            runCatching { image.close() }
                                        }
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        Log.e(TAG, "Image capture failed", exception)
                                        viewModel.cancelCapturePending(
                                            exception.localizedMessage ?: "Capture failed"
                                        )
                                    }
                                }
                            )
                        } catch (t: Throwable) {
                            Log.e(TAG, "takePicture threw synchronously", t)
                            viewModel.cancelCapturePending(
                                t.localizedMessage ?: "Camera busy, please try again"
                            )
                        }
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
                    HapticHelper.performClick(context, view, settings.hapticsEnabled)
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
private fun FocusRingIndicator(offset: Offset) {
    val ringSizeDp = 64.dp
    val halfPx = with(LocalDensity.current) { (ringSizeDp / 2).toPx() }
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "focusRingScale"
    )
    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (offset.x - halfPx).roundToInt(),
                    (offset.y - halfPx).roundToInt()
                )
            }
            .size(ringSizeDp)
            .scale(scale)
            .border(2.dp, Color.White.copy(alpha = 0.92f), CircleShape)
            .padding(10.dp)
            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), CircleShape)
    )
}

@Composable
private fun CameraPreviewView(
    isTabActive: Boolean,
    liveDetectionEnabled: Boolean,
    onPreviewViewReady: (PreviewView?) -> Unit,
    onPreviewSizeChanged: (Int, Int) -> Unit,
    onImageCaptureReady: (ImageCapture?) -> Unit,
    onCameraReady: (Camera?) -> Unit,
    canAcceptFrame: () -> Boolean,
    onLiveImageProxy: (ImageProxy, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val isDisposed = remember { AtomicBoolean(false) }
    var boundCameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var isFrontCamera by remember { mutableStateOf(false) }

    val latestCanAcceptFrame by rememberUpdatedState(canAcceptFrame)
    val latestIsTabActive by rememberUpdatedState(isTabActive)
    val latestLiveEnabled by rememberUpdatedState(liveDetectionEnabled)
    val latestOnLiveImageProxy by rememberUpdatedState(onLiveImageProxy)
    val latestIsFrontCamera by rememberUpdatedState(isFrontCamera)

    DisposableEffect(Unit) {
        isDisposed.set(false)
        onDispose {
            isDisposed.set(true)
            onImageCaptureReady(null)
            onCameraReady(null)
            onPreviewViewReady(null)
            runCatching { boundCameraProvider?.unbindAll() }
            runCatching { analysisExecutor.shutdownNow() }
        }
    }

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            onPreviewViewReady(previewView)

            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener({
                if (isDisposed.get()) return@addListener
                runCatching {
                    val cameraProvider = cameraProviderFuture.get()
                    boundCameraProvider = cameraProvider

                    // Keep native sensor 4:3 aspect ratio aligned across Preview, Capture, and Analysis
                    val previewResolution = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .build()
                    val preview = Preview.Builder()
                        .setResolutionSelector(previewResolution)
                        .build()
                        .also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }

                    val captureResolution = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                android.util.Size(1280, 960),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .setResolutionSelector(captureResolution)
                        .build()

                    val analysisResolution = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                android.util.Size(640, 480),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                            )
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(analysisResolution)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { analyzerUseCase ->
                            analyzerUseCase.setAnalyzer(analysisExecutor) { imageProxy ->
                                try {
                                    if (!isDisposed.get() &&
                                        latestIsTabActive &&
                                        latestLiveEnabled &&
                                        latestCanAcceptFrame()
                                    ) {
                                        latestOnLiveImageProxy(imageProxy, latestIsFrontCamera)
                                    }
                                } catch (_: Throwable) {
                                    // Skip frame cleanly
                                } finally {
                                    runCatching { imageProxy.close() }
                                }
                            }
                        }

                    cameraProvider.unbindAll()
                    if (!isDisposed.get()) {
                        val cam = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            capture,
                            analysis
                        )
                        isFrontCamera = cam.cameraInfo.lensFacing == CameraSelector.LENS_FACING_FRONT
                        onImageCaptureReady(capture)
                        onCameraReady(cam)
                    }
                }.onFailure { err ->
                    Log.e(TAG, "Failed to bind CameraX use cases", err)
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
        val boxAnimSpec = remember { tween<Float>(durationMillis = 110, easing = FastOutSlowInEasing) }

        detections.forEach { box ->
            key(box.trackingId) {
                val animLeft by animateFloatAsState(
                    targetValue = box.left,
                    animationSpec = boxAnimSpec,
                    label = "liveL"
                )
                val animTop by animateFloatAsState(
                    targetValue = box.top,
                    animationSpec = boxAnimSpec,
                    label = "liveT"
                )
                val animRight by animateFloatAsState(
                    targetValue = box.right,
                    animationSpec = boxAnimSpec,
                    label = "liveR"
                )
                val animBottom by animateFloatAsState(
                    targetValue = box.bottom,
                    animationSpec = boxAnimSpec,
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
                val badgeText = if (box.confidence > 0f) {
                    "${box.label} ${(box.confidence * 100f).roundToInt()}%"
                } else {
                    box.label
                }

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
                                text = badgeText,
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
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed || isAnalyzing) 0.86f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "shutterScale"
    )
    val shutterCd = stringResource(R.string.capture_button_cd)

    Box(
        modifier = Modifier
            .size(80.dp)
            .clip(CircleShape)
            .background(Color(0xFF171520).copy(alpha = 0.28f))
            .border(width = 2.5.dp, color = Color.White.copy(alpha = 0.92f), shape = CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = !isAnalyzing,
                onClick = onClick
            )
            .semantics { contentDescription = shutterCd }
            .padding(7.dp)
            .testTag("shutter_button"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .scale(scale)
                .clip(CircleShape)
                .background(if (isAnalyzing) Color.White.copy(alpha = 0.65f) else Color.White)
        )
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

        // Object Switcher Chips (balanced symmetric pill padding)
        if (item.regions.size > 1) {
            Text(
                text = stringResource(R.string.scene_objects_label),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ObjectSelectorChipRow(
                regions = item.regions,
                selectedIndex = selectedRegionIndex,
                tagPrefix = "result_region_chip",
                onSelectRegion = onSelectRegion
            )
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
