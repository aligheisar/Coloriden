package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CollectionsBookmark
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.analysis.ColorNamingEngine
import com.example.data.model.ColorSwatchItem
import com.example.data.model.DetectedRegionItem
import com.example.ui.theme.AsymmetricCardShape
import com.example.ui.theme.MonoFontFamily
import java.io.File
import kotlin.math.roundToInt

enum class ColorReadoutFormat {
    HEX, RGB, HSL
}

@Composable
fun rememberImageAspectRatio(imagePath: String, fallback: Float = 4f / 3f): Float {
    return remember(imagePath) {
        runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imagePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                (opts.outWidth.toFloat() / opts.outHeight.toFloat()).coerceIn(0.55f, 1.9f)
            } else {
                fallback
            }
        }.getOrDefault(fallback)
    }
}

@Composable
fun ExpressiveFloatingNavBar(
    selectedTabIndex: Int,
    historyCount: Int,
    hapticsEnabled: Boolean,
    onSelectCapture: () -> Unit,
    onSelectHistory: () -> Unit,
    onSelectSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val view = androidx.compose.ui.platform.LocalView.current
    val isCaptureSelected = selectedTabIndex == 0
    val isHistorySelected = selectedTabIndex == 1
    val isSettingsSelected = selectedTabIndex == 2

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
            tonalElevation = 8.dp,
            shadowElevation = 10.dp,
            modifier = Modifier.border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                shape = CircleShape
            )
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NavDockPill(
                    selected = isCaptureSelected,
                    label = stringResource(R.string.nav_capture),
                    icon = if (isCaptureSelected) Icons.Filled.CameraAlt else Icons.Outlined.CameraAlt,
                    badgeCount = null,
                    onClick = {
                        HapticHelper.performTap(context, view, hapticsEnabled)
                        onSelectCapture()
                    },
                    modifier = Modifier.testTag("nav_capture_tab")
                )
                NavDockPill(
                    selected = isHistorySelected,
                    label = stringResource(R.string.nav_history),
                    icon = if (isHistorySelected) Icons.Filled.CollectionsBookmark else Icons.Outlined.CollectionsBookmark,
                    badgeCount = historyCount.takeIf { it > 0 },
                    onClick = {
                        HapticHelper.performTap(context, view, hapticsEnabled)
                        onSelectHistory()
                    },
                    modifier = Modifier.testTag("nav_history_tab")
                )
                NavDockPill(
                    selected = isSettingsSelected,
                    label = stringResource(R.string.nav_settings),
                    icon = if (isSettingsSelected) Icons.Filled.Settings else Icons.Outlined.Settings,
                    badgeCount = null,
                    onClick = {
                        HapticHelper.performTap(context, view, hapticsEnabled)
                        onSelectSettings()
                    },
                    modifier = Modifier.testTag("nav_settings_tab")
                )
            }
        }
    }
}

@Composable
private fun NavDockPill(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    badgeCount: Int?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            Color.Transparent
        },
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "navPillColor"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "navPillContent"
    )

    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = contentColor,
            modifier = Modifier.size(19.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
        if (badgeCount != null) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.22f)
                        else MaterialTheme.colorScheme.primaryContainer
                    )
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary
                    else MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
    }
}

/**
 * Draws ONLY the detected object bounding rectangles over a full-scene image
 * (no static center rectangle). Tapping any object box selects that object's palette.
 */
@Composable
fun ObjectBoxesOverlay(
    regions: List<DetectedRegionItem>,
    selectedIndex: Int,
    onSelectRegion: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        regions.forEachIndexed { idx, region ->
            val isSelected = idx == selectedIndex
            val accentColor = Color(region.dominantArgb)
            val animAlpha by animateFloatAsState(
                targetValue = if (isSelected) 1f else 0.72f,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                label = "boxAlpha_$idx"
            )

            val boxLeftPx = (region.left.coerceIn(0f, 1f) * widthPx)
            val boxTopPx = (region.top.coerceIn(0f, 1f) * heightPx)
            val boxRightPx = (region.right.coerceIn(0f, 1f) * widthPx)
            val boxBottomPx = (region.bottom.coerceIn(0f, 1f) * heightPx)
            val boxWidthDp = with(density) { (boxRightPx - boxLeftPx).coerceAtLeast(36f).toDp() }
            val boxHeightDp = with(density) { (boxBottomPx - boxTopPx).coerceAtLeast(36f).toDp() }

            Box(
                modifier = Modifier
                    .offset { IntOffset(boxLeftPx.roundToInt(), boxTopPx.roundToInt()) }
                    .width(boxWidthDp)
                    .height(boxHeightDp)
                    .clickable { onSelectRegion(idx) }
                    .testTag("scene_object_box_$idx")
            ) {
                if (isSelected && !region.maskPath.isNullOrBlank()) {
                    AsyncImage(
                        model = File(region.maskPath),
                        contentDescription = null,
                        contentScale = ContentScale.FillBounds,
                        alpha = 0.34f,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                    )
                }

                Canvas(modifier = Modifier.fillMaxSize()) {
                    val cornerPx = 14.dp.toPx()
                    if (isSelected) {
                        drawRoundRect(
                            color = accentColor.copy(alpha = 0.12f),
                            cornerRadius = CornerRadius(cornerPx, cornerPx)
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.92f),
                            cornerRadius = CornerRadius(cornerPx, cornerPx),
                            style = Stroke(width = 4.dp.toPx())
                        )
                    }
                    drawRoundRect(
                        color = accentColor.copy(alpha = animAlpha),
                        cornerRadius = CornerRadius(cornerPx, cornerPx),
                        style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.75.dp.toPx())
                    )
                }

                // Compact label pill anchored inside top-left of object rectangle
                val pillTopOffset = if (boxTopPx < 28f) 4.dp else 6.dp
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) Color(0xFF171520).copy(alpha = 0.92f)
                    else Color(0xFF171520).copy(alpha = 0.72f),
                    shadowElevation = if (isSelected) 4.dp else 0.dp,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 6.dp, top = pillTopOffset)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) accentColor else Color.White.copy(alpha = 0.25f),
                            shape = CircleShape
                        )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                                .border(0.75.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                        )
                        Text(
                            text = region.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ObjectSelectorChipRow(
    regions: List<DetectedRegionItem>,
    selectedIndex: Int,
    tagPrefix: String,
    onSelectRegion: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        itemsIndexed(regions) { idx, region ->
            val isSelected = idx == selectedIndex
            val chipContainer = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val chipContent = if (isSelected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val borderColor = if (isSelected) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
            }

            Surface(
                shape = CircleShape,
                color = chipContainer,
                contentColor = chipContent,
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
                    .clip(CircleShape)
                    .border(1.dp, borderColor, CircleShape)
                    .clickable { onSelectRegion(idx) }
                    .testTag("${tagPrefix}_$idx")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(region.dominantArgb))
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = 0.45f),
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = region.label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun ProportionalColorBar(
    swatches: List<ColorSwatchItem>,
    modifier: Modifier = Modifier,
    heightDp: Int = 26
) {
    if (swatches.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(heightDp.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(14.dp)
            )
    ) {
        swatches.forEach { swatch ->
            Box(
                modifier = Modifier
                    .weight(swatch.populationPercent.coerceAtLeast(6).toFloat())
                    .fillMaxHeight()
                    .background(Color(swatch.argb))
            )
        }
    }
}

@Composable
fun SwatchDetailCard(
    swatch: ColorSwatchItem,
    format: ColorReadoutFormat,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val swatchColor = Color(swatch.argb)
    val isLight = ColorNamingEngine.isLightColor(swatch.argb)
    val onSwatch = if (isLight) Color(0xFF171520) else Color(0xFFFAF7F2)
    val formattedValue = remember(swatch.argb, format) {
        when (format) {
            ColorReadoutFormat.HEX -> swatch.hex
            ColorReadoutFormat.RGB -> ColorNamingEngine.toRgbString(swatch.argb)
            ColorReadoutFormat.HSL -> ColorNamingEngine.toHslString(swatch.argb)
        }
    }

    Surface(
        shape = AsymmetricCardShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(AsymmetricCardShape)
            .clickable { onCopy(formattedValue) }
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(swatchColor)
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(18.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "${swatch.populationPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = onSwatch,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = swatch.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = swatch.role,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = formattedValue,
                    fontFamily = MonoFontFamily,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy $formattedValue",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
fun RenameLabelDialog(
    initialLabel: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draft by remember(initialLabel) { mutableStateOf(initialLabel) }

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                text = stringResource(R.string.rename_dialog_title),
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                label = { Text(stringResource(R.string.rename_dialog_hint)) },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_object_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(draft) },
                enabled = draft.trim().isNotEmpty(),
                shape = CircleShape,
                modifier = Modifier.testTag("rename_confirm_button")
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("rename_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
