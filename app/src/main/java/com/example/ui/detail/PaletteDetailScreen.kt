package com.example.ui.detail

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.analysis.ColorNamingEngine
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.DetectedRegionItem
import com.example.ui.components.ColorReadoutFormat
import com.example.ui.components.HapticHelper
import com.example.ui.components.ObjectBoxesOverlay
import com.example.ui.components.ProportionalColorBar
import com.example.ui.components.RenameLabelDialog
import com.example.ui.components.SwatchDetailCard
import com.example.ui.components.rememberImageAspectRatio
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class CornerHandle {
    TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
}

@Composable
fun PaletteDetailScreen(
    item: CapturedPaletteItem?,
    defaultColorFormat: ColorReadoutFormat,
    hapticsEnabled: Boolean,
    showSegmentationMask: Boolean = true,
    onBack: () -> Unit,
    onRenameRegion: (regionIndex: Int, newLabel: String) -> Unit,
    onReanalyzeRegion: suspend (
        regionId: String,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        fallbackLabel: String
    ) -> DetectedRegionItem?,
    onSaveRegions: (List<DetectedRegionItem>) -> Unit,
    onDelete: () -> Unit,
    onEnsureSegmentationMasks: (Long, String, List<DetectedRegionItem>) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    var format by remember(defaultColorFormat) { mutableStateOf(defaultColorFormat) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    var selectedRegionIndex by remember(item?.id) { mutableIntStateOf(0) }
    var isEditingBoxes by remember(item?.id) { mutableStateOf(false) }
    var draftRegions by remember(item?.id) { mutableStateOf(item?.regions.orEmpty()) }
    var isReanalyzing by remember { mutableStateOf(false) }

    LaunchedEffect(item?.regions, isEditingBoxes) {
        if (!isEditingBoxes && item != null) {
            draftRegions = item.regions
            if (selectedRegionIndex >= item.regions.size) {
                selectedRegionIndex = (item.regions.size - 1).coerceAtLeast(0)
            }
        }
    }

    if (item == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stringResource(R.string.empty_filter_title),
                style = MaterialTheme.typography.titleMedium
            )
        }
        return
    }

    LaunchedEffect(item.id, showSegmentationMask) {
        if (showSegmentationMask && item.regions.any {
                it.segmentationMaskPath?.let(::File)?.let { maskFile ->
                    val inversePath = it.inverseSegmentationMaskPath?.let(::File)
                    val edgePath = it.segmentationEdgeMaskPath?.let(::File)
                    maskFile.isFile && maskFile.name.contains("_mask_v5_") &&
                        inversePath?.isFile == true && inversePath.name.contains("_inverse_mask_v5_") &&
                        edgePath?.isFile == true && edgePath.name.contains("_edge_mask_v5_")
                } != true
            }
        ) {
            onEnsureSegmentationMasks(item.id, item.imagePath, item.regions)
        }
    }

    val displayedRegions = if (isEditingBoxes) draftRegions else item.regions
    val safeIndex = selectedRegionIndex.coerceIn(0, (displayedRegions.size - 1).coerceAtLeast(0))
    val activeRegion = displayedRegions.getOrNull(safeIndex)

    val dominantColor = Color(activeRegion?.dominantArgb ?: item.dominantArgb)
    val formattedDate = remember(item.createdAtMillis) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            .format(Date(item.createdAtMillis))
    }

    fun triggerReanalysis(index: Int, region: DetectedRegionItem) {
        scope.launch {
            isReanalyzing = true
            try {
                val analyzed = onReanalyzeRegion(
                    region.regionId,
                    region.left,
                    region.top,
                    region.right,
                    region.bottom,
                    region.label
                )
                if (analyzed != null) {
                    draftRegions = draftRegions.mapIndexed { idx, existing ->
                        if (idx == index || existing.regionId == analyzed.regionId) analyzed else existing
                    }
                }
            } finally {
                isReanalyzing = false
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        dominantColor.copy(alpha = 0.18f),
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            // Top Expressive Action Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    tonalElevation = 2.dp
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back_cd),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            if (!isEditingBoxes) {
                                draftRegions = item.regions
                                isEditingBoxes = true
                            } else {
                                onSaveRegions(draftRegions)
                                isEditingBoxes = false
                                HapticHelper.performSuccess(context, view, hapticsEnabled)
                            }
                        },
                        shape = CircleShape,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("toggle_edit_boxes_button")
                    ) {
                        Icon(
                            imageVector = if (isEditingBoxes) Icons.Default.Check else Icons.Default.CropFree,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isEditingBoxes) {
                                stringResource(R.string.done_editing_boxes)
                            } else {
                                stringResource(R.string.edit_boxes_action)
                            }
                        )
                    }

                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                        contentColor = MaterialTheme.colorScheme.error,
                        tonalElevation = 2.dp
                    ) {
                        IconButton(
                            onClick = { showDeleteDialog = true },
                            modifier = Modifier.testTag("detail_delete_button")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Delete,
                                contentDescription = stringResource(R.string.delete_cd),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWide = maxWidth >= 720.dp

                if (isWide) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(24.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.95f)
                                .imePadding()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            HeroSceneAndEditorSection(
                                item = item,
                                regions = displayedRegions,
                                selectedIndex = safeIndex,
                                isEditingBoxes = isEditingBoxes,
                                isReanalyzing = isReanalyzing,
                                showSegmentationMask = showSegmentationMask,
                                formattedDate = formattedDate,
                                onSelectRegion = { selectedRegionIndex = it },
                                onDraftRegionsChange = { draftRegions = it },
                                onBoxDragFinished = { idx ->
                                    draftRegions.getOrNull(idx)?.let { triggerReanalysis(idx, it) }
                                },
                                onAddBox = {
                                    val offset = ((draftRegions.size % 4) - 1.5f) * 0.06f
                                    val newL = (0.28f + offset).coerceIn(0.08f, 0.52f)
                                    val newT = (0.28f + offset).coerceIn(0.08f, 0.52f)
                                    val newBox = DetectedRegionItem(
                                        regionId = UUID.randomUUID().toString().take(8),
                                        left = newL,
                                        top = newT,
                                        right = newL + 0.36f,
                                        bottom = newT + 0.36f,
                                        label = "Custom Object"
                                    )
                                    val nextList = draftRegions + newBox
                                    val newIndex = nextList.lastIndex
                                    draftRegions = nextList
                                    selectedRegionIndex = newIndex
                                    triggerReanalysis(newIndex, newBox)
                                },
                                onRemoveSelectedBox = {
                                    if (draftRegions.size > 1) {
                                        val nextList = draftRegions.filterIndexed { i, _ -> i != safeIndex }
                                        draftRegions = nextList
                                        selectedRegionIndex = safeIndex.coerceAtMost(nextList.lastIndex)
                                    }
                                },
                                onCancelBoxEdits = {
                                    draftRegions = item.regions
                                    isEditingBoxes = false
                                    selectedRegionIndex = safeIndex.coerceAtMost((item.regions.size - 1).coerceAtLeast(0))
                                },
                                onRequestRename = { showRenameDialog = true }
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1.05f)
                                .imePadding()
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            RegionPaletteSection(
                                region = activeRegion,
                                fallbackSwatches = item.swatches,
                                format = format,
                                onFormatChange = { format = it },
                                onCopy = { value ->
                                    copyToClipboard(context, value)
                                    HapticHelper.performClick(context, view, hapticsEnabled)
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.copied_color_toast, value),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        HeroSceneAndEditorSection(
                            item = item,
                            regions = displayedRegions,
                            selectedIndex = safeIndex,
                            isEditingBoxes = isEditingBoxes,
                            isReanalyzing = isReanalyzing,
                            showSegmentationMask = showSegmentationMask,
                            formattedDate = formattedDate,
                            onSelectRegion = { selectedRegionIndex = it },
                            onDraftRegionsChange = { draftRegions = it },
                            onBoxDragFinished = { idx ->
                                draftRegions.getOrNull(idx)?.let { triggerReanalysis(idx, it) }
                            },
                            onAddBox = {
                                val offset = ((draftRegions.size % 4) - 1.5f) * 0.06f
                                val newL = (0.28f + offset).coerceIn(0.08f, 0.52f)
                                val newT = (0.28f + offset).coerceIn(0.08f, 0.52f)
                                val newBox = DetectedRegionItem(
                                    regionId = UUID.randomUUID().toString().take(8),
                                    left = newL,
                                    top = newT,
                                    right = newL + 0.36f,
                                    bottom = newT + 0.36f,
                                    label = "Custom Object"
                                )
                                val nextList = draftRegions + newBox
                                val newIndex = nextList.lastIndex
                                draftRegions = nextList
                                selectedRegionIndex = newIndex
                                triggerReanalysis(newIndex, newBox)
                            },
                            onRemoveSelectedBox = {
                                if (draftRegions.size > 1) {
                                    val nextList = draftRegions.filterIndexed { i, _ -> i != safeIndex }
                                    draftRegions = nextList
                                    selectedRegionIndex = safeIndex.coerceAtMost(nextList.lastIndex)
                                }
                            },
                            onCancelBoxEdits = {
                                draftRegions = item.regions
                                isEditingBoxes = false
                                selectedRegionIndex = safeIndex.coerceAtMost((item.regions.size - 1).coerceAtLeast(0))
                            },
                            onRequestRename = { showRenameDialog = true }
                        )
                        RegionPaletteSection(
                            region = activeRegion,
                            fallbackSwatches = item.swatches,
                            format = format,
                            onFormatChange = { format = it },
                            onCopy = { value ->
                                copyToClipboard(context, value)
                                HapticHelper.performClick(context, view, hapticsEnabled)
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.copied_color_toast, value),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }
                }
            }
        }
    }

    if (showRenameDialog && activeRegion != null) {
        RenameLabelDialog(
            initialLabel = activeRegion.label,
            onDismiss = { showRenameDialog = false },
            onSave = { newLabel ->
                if (isEditingBoxes) {
                    draftRegions = draftRegions.mapIndexed { idx, reg ->
                        if (idx == safeIndex) reg.copy(label = newLabel.trim()) else reg
                    }
                } else {
                    onRenameRegion(safeIndex, newLabel)
                }
                showRenameDialog = false
            }
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            shape = RoundedCornerShape(28.dp),
            title = {
                Text(
                    text = stringResource(R.string.delete_confirm_title),
                    style = MaterialTheme.typography.headlineSmall
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.delete_confirm_body),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteDialog = false
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = CircleShape,
                    modifier = Modifier.testTag("confirm_delete_button")
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroSceneAndEditorSection(
    item: CapturedPaletteItem,
    regions: List<DetectedRegionItem>,
    selectedIndex: Int,
    isEditingBoxes: Boolean,
    isReanalyzing: Boolean,
    showSegmentationMask: Boolean,
    formattedDate: String,
    onSelectRegion: (Int) -> Unit,
    onDraftRegionsChange: (List<DetectedRegionItem>) -> Unit,
    onBoxDragFinished: (Int) -> Unit,
    onAddBox: () -> Unit,
    onRemoveSelectedBox: () -> Unit,
    onCancelBoxEdits: () -> Unit,
    onRequestRename: () -> Unit
) {
    val activeRegion = regions.getOrNull(selectedIndex)
    val dominant = activeRegion?.swatches?.firstOrNull() ?: item.swatches.firstOrNull()
    val sceneAspectRatio = rememberImageAspectRatio(item.imagePath, fallback = 4f / 3f)
    val maskPulse by rememberInfiniteTransition(label = "detailMaskPulse").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "activeMaskPulseAlpha"
    )
    val shimmerProgress by rememberInfiniteTransition(label = "inactiveMaskShimmer").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400),
            repeatMode = RepeatMode.Restart
        ),
        label = "inactiveMaskShimmerProgress"
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 540.dp)
                .aspectRatio(sceneAspectRatio)
                .clip(RoundedCornerShape(30.dp))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                    RoundedCornerShape(30.dp)
                )
        ) {
            AsyncImage(
                model = File(item.imagePath),
                contentDescription = stringResource(
                    R.string.cropped_object_cd,
                    activeRegion?.label ?: item.objectLabel
                ),
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )

            if (isEditingBoxes) {
                InteractiveRegionEditorOverlay(
                    regions = regions,
                    selectedIndex = selectedIndex,
                    onSelectRegion = onSelectRegion,
                    onUpdateRegions = onDraftRegionsChange,
                    onDragFinished = onBoxDragFinished
                )
                } else if (showSegmentationMask && regions.isNotEmpty() && regions.all { region ->
                    region.segmentationMaskPath?.let(::File)?.let { maskFile ->
                        val inversePath = region.inverseSegmentationMaskPath?.let(::File)
                        val edgePath = region.segmentationEdgeMaskPath?.let(::File)
                        maskFile.isFile && maskFile.name.contains("_mask_v5_") &&
                            inversePath?.isFile == true && inversePath.name.contains("_inverse_mask_v5_") &&
                            edgePath?.isFile == true && edgePath.name.contains("_edge_mask_v5_")
                    } == true
                }
            ) {
                Crossfade(
                    targetState = selectedIndex,
                    animationSpec = tween(durationMillis = 260),
                    label = "detailObjectSelection"
                ) { animatedSelectedIndex ->
                    regions.forEachIndexed { index, region ->
                        if (index != animatedSelectedIndex) {
                            val maskPath = region.segmentationMaskPath ?: return@forEachIndexed
                            AsyncImage(
                                model = File(maskPath),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                alpha = 0.21f + maskPulse * 0.12f,
                                modifier = Modifier.fillMaxSize().blur(6.dp)
                            )
                            val edgePath = region.segmentationEdgeMaskPath ?: return@forEachIndexed
                            val edgeBitmap = remember(edgePath) {
                                BitmapFactory.decodeFile(edgePath)?.asImageBitmap()
                            }
                            if (edgeBitmap != null) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .blur(7.dp)
                                        .graphicsLayer { alpha = 0.28f + maskPulse * 0.16f }
                                ) {
                                    val shimmerColors = List(48) { stop ->
                                        val position = stop.toFloat() / 48
                                        val distance = kotlin.math.abs(
                                            ((position - shimmerProgress + 1f) % 1f) - 0.5f
                                        ) * 2f
                                        Color.White.copy(
                                            alpha = 0.06f + (1f - distance).coerceIn(0f, 1f) * 0.56f
                                        )
                                    }
                                    drawContext.canvas.saveLayer(Rect(Offset.Zero, size), Paint())
                                    drawRect(
                                        brush = Brush.sweepGradient(
                                            shimmerColors,
                                            Offset(size.width / 2f, size.height / 2f)
                                        )
                                    )
                                    drawImage(
                                        image = edgeBitmap,
                                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                                        blendMode = BlendMode.DstIn
                                    )
                                    drawContext.canvas.restore()
                                }
                            }
                        }
                    }
                    val inverseMaskPath = regions[animatedSelectedIndex].inverseSegmentationMaskPath
                    if (inverseMaskPath != null) {
                        AsyncImage(
                            model = File(inverseMaskPath),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            alpha = 0.24f + maskPulse * 0.24f,
                            modifier = Modifier.fillMaxSize().blur(5.dp)
                        )
                    }
                    regions[animatedSelectedIndex].segmentationEdgeMaskPath?.let { edgePath ->
                        AsyncImage(
                            model = File(edgePath),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            alpha = 0.12f,
                            modifier = Modifier.fillMaxSize().blur(10.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(regions) {
                            detectTapGestures { tap ->
                                val normalizedX = tap.x / size.width
                                val normalizedY = tap.y / size.height
                                val tappedRegion = regions.indices.reversed().firstOrNull { index ->
                                    val region = regions[index]
                                    normalizedX in region.left..region.right &&
                                        normalizedY in region.top..region.bottom
                                }
                                if (tappedRegion != null) onSelectRegion(tappedRegion)
                            }
                        }
                        .testTag("segmentation_mask_selection_overlay")
                )
            } else {
                ObjectBoxesOverlay(
                    regions = regions,
                    selectedIndex = selectedIndex,
                    onSelectRegion = onSelectRegion
                )
            }

            if (isReanalyzing) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF171520).copy(alpha = 0.88f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                        Text(
                            text = stringResource(R.string.reanalyzing_region),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            } else if (dominant != null && !isEditingBoxes) {
                val isLight = ColorNamingEngine.isLightColor(dominant.argb)
                Surface(
                    shape = CircleShape,
                    color = Color(dominant.argb),
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                ) {
                    Text(
                        text = "${dominant.name} · ${dominant.hex}",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isLight) Color(0xFF171520) else Color(0xFFFAF7F2),
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Box Editing Controls when in Edit Mode
        AnimatedVisibility(visible = isEditingBoxes) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.edit_boxes_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = onAddBox,
                            enabled = regions.size < 6,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("add_box_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.add_box_action))
                        }

                        OutlinedButton(
                            onClick = onRemoveSelectedBox,
                            enabled = regions.size > 1,
                            shape = CircleShape,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("remove_box_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.remove_box_action))
                        }

                        TextButton(
                            onClick = onCancelBoxEdits,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cancel_edit_boxes_button")
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }

        // Object Selector Chips (symmetric padding & clean spacing)
        if (regions.size > 1 || isEditingBoxes) {
            com.example.ui.components.ObjectSelectorChipRow(
                regions = regions,
                selectedIndex = selectedIndex,
                tagPrefix = "detail_region_chip",
                onSelectRegion = onSelectRegion
            )
        }

        // Active Object Headline + Rename
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = activeRegion?.label ?: item.objectLabel,
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                val confidence = activeRegion?.confidencePercent ?: item.confidencePercent
                Text(
                    text = if (confidence > 0) {
                        "$formattedDate · ${stringResource(R.string.confidence_label, confidence)}"
                    } else {
                        formattedDate
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRequestRename)
                    .testTag("detail_rename_button")
            ) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.rename_object_cd),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }

        val secondary = activeRegion?.secondaryLabels ?: item.secondaryLabels
        if (secondary.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                secondary.forEach { tag ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = tag,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InteractiveRegionEditorOverlay(
    regions: List<DetectedRegionItem>,
    selectedIndex: Int,
    onSelectRegion: (Int) -> Unit,
    onUpdateRegions: (List<DetectedRegionItem>) -> Unit,
    onDragFinished: (Int) -> Unit
) {
    val latestRegions by rememberUpdatedState(regions)
    val latestOnUpdate by rememberUpdatedState(onUpdateRegions)
    val latestOnFinished by rememberUpdatedState(onDragFinished)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val containerW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val containerH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        regions.forEachIndexed { idx, region ->
            val isSelected = idx == selectedIndex
            val accentColor = Color(region.dominantArgb)
            val leftPx = region.left.coerceIn(0f, 1f) * containerW
            val topPx = region.top.coerceIn(0f, 1f) * containerH
            val rightPx = region.right.coerceIn(0f, 1f) * containerW
            val bottomPx = region.bottom.coerceIn(0f, 1f) * containerH
            val widthDp = with(density) { (rightPx - leftPx).coerceAtLeast(40f).toDp() }
            val heightDp = with(density) { (bottomPx - topPx).coerceAtLeast(40f).toDp() }

            Box(
                modifier = Modifier
                    .offset { IntOffset(leftPx.roundToInt(), topPx.roundToInt()) }
                    .size(width = widthDp, height = heightDp)
                    .then(
                        if (isSelected) {
                            Modifier.pointerInput(selectedIndex) {
                                detectDragGestures(
                                    onDragEnd = { latestOnFinished(selectedIndex) },
                                    onDragCancel = { latestOnFinished(selectedIndex) }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val list = latestRegions
                                    val current = list.getOrNull(selectedIndex) ?: return@detectDragGestures
                                    val dx = dragAmount.x / containerW
                                    val dy = dragAmount.y / containerH
                                    val boxW = current.right - current.left
                                    val boxH = current.bottom - current.top
                                    val newL = (current.left + dx).coerceIn(0f, (1f - boxW).coerceAtLeast(0f))
                                    val newT = (current.top + dy).coerceIn(0f, (1f - boxH).coerceAtLeast(0f))
                                    val updated = current.copy(
                                        left = newL,
                                        top = newT,
                                        right = newL + boxW,
                                        bottom = newT + boxH
                                    )
                                    latestOnUpdate(
                                        list.mapIndexed { i, r -> if (i == selectedIndex) updated else r }
                                    )
                                }
                            }
                        } else {
                            Modifier.clickable { onSelectRegion(idx) }
                        }
                    )
                    .testTag("editable_box_$idx")
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val corner = 12.dp.toPx()
                    drawRoundRect(
                        color = accentColor.copy(alpha = if (isSelected) 0.16f else 0.06f),
                        cornerRadius = CornerRadius(corner, corner)
                    )
                    if (isSelected) {
                        drawRoundRect(
                            color = Color.White,
                            cornerRadius = CornerRadius(corner, corner),
                            style = Stroke(width = 4.dp.toPx())
                        )
                    }
                    drawRoundRect(
                        color = if (isSelected) accentColor else Color.White.copy(alpha = 0.65f),
                        cornerRadius = CornerRadius(corner, corner),
                        style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.5.dp.toPx())
                    )
                }

                // Region Label Tag
                Surface(
                    shape = CircleShape,
                    color = Color(0xFF171520).copy(alpha = 0.86f),
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp)
                ) {
                    Text(
                        text = region.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }

                // 4 Corner Resize Handles for selected box
                if (isSelected) {
                    CornerHandle.entries.forEach { corner ->
                        val align = when (corner) {
                            CornerHandle.TOP_LEFT -> Alignment.TopStart
                            CornerHandle.TOP_RIGHT -> Alignment.TopEnd
                            CornerHandle.BOTTOM_LEFT -> Alignment.BottomStart
                            CornerHandle.BOTTOM_RIGHT -> Alignment.BottomEnd
                        }
                        val offsetPx = when (corner) {
                            CornerHandle.TOP_LEFT -> IntOffset(-16, -16)
                            CornerHandle.TOP_RIGHT -> IntOffset(16, -16)
                            CornerHandle.BOTTOM_LEFT -> IntOffset(-16, 16)
                            CornerHandle.BOTTOM_RIGHT -> IntOffset(16, 16)
                        }

                        Box(
                            modifier = Modifier
                                .align(align)
                                .offset { offsetPx }
                                .size(34.dp)
                                .pointerInput(selectedIndex, corner) {
                                    detectDragGestures(
                                        onDragEnd = { latestOnFinished(selectedIndex) },
                                        onDragCancel = { latestOnFinished(selectedIndex) }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        val list = latestRegions
                                        val cur = list.getOrNull(selectedIndex) ?: return@detectDragGestures
                                        val dx = dragAmount.x / containerW
                                        val dy = dragAmount.y / containerH
                                        val minSize = 0.10f

                                        var l = cur.left
                                        var t = cur.top
                                        var r = cur.right
                                        var b = cur.bottom

                                        when (corner) {
                                            CornerHandle.TOP_LEFT -> {
                                                l = (l + dx).coerceIn(0f, r - minSize)
                                                t = (t + dy).coerceIn(0f, b - minSize)
                                            }
                                            CornerHandle.TOP_RIGHT -> {
                                                r = (r + dx).coerceIn(l + minSize, 1f)
                                                t = (t + dy).coerceIn(0f, b - minSize)
                                            }
                                            CornerHandle.BOTTOM_LEFT -> {
                                                l = (l + dx).coerceIn(0f, r - minSize)
                                                b = (b + dy).coerceIn(t + minSize, 1f)
                                            }
                                            CornerHandle.BOTTOM_RIGHT -> {
                                                r = (r + dx).coerceIn(l + minSize, 1f)
                                                b = (b + dy).coerceIn(t + minSize, 1f)
                                            }
                                        }

                                        val updated = cur.copy(left = l, top = t, right = r, bottom = b)
                                        latestOnUpdate(
                                            list.mapIndexed { i, reg -> if (i == selectedIndex) updated else reg }
                                        )
                                    }
                                }
                                .testTag("resize_handle_${corner.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .border(3.dp, accentColor, CircleShape)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegionPaletteSection(
    region: DetectedRegionItem?,
    fallbackSwatches: List<com.example.data.model.ColorSwatchItem>,
    format: ColorReadoutFormat,
    onFormatChange: (ColorReadoutFormat) -> Unit,
    onCopy: (String) -> Unit
) {
    val swatches = region?.swatches ?: fallbackSwatches
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = stringResource(R.string.palette_distribution),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )

        ProportionalColorBar(swatches = swatches, heightDp = 32)

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.extracted_swatches),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(modifier = Modifier.padding(4.dp)) {
                    ColorReadoutFormat.entries.forEach { option ->
                        val selected = option == format
                        val label = when (option) {
                            ColorReadoutFormat.HEX -> stringResource(R.string.color_format_hex)
                            ColorReadoutFormat.RGB -> stringResource(R.string.color_format_rgb)
                            ColorReadoutFormat.HSL -> stringResource(R.string.color_format_hsl)
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent
                                )
                                .clickable { onFormatChange(option) }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("format_toggle_${option.name.lowercase()}")
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            swatches.forEachIndexed { idx, swatch ->
                SwatchDetailCard(
                    swatch = swatch,
                    format = format,
                    onCopy = onCopy,
                    modifier = Modifier.testTag("detail_swatch_$idx")
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText("Color code", text))
}
