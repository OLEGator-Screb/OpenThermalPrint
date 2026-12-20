package app.openthermalprint.feature.print

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.FormatAlignLeft
import androidx.compose.material.icons.automirrored.outlined.FormatAlignRight
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Label
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AlignHorizontalLeft
import androidx.compose.material.icons.outlined.AlignHorizontalRight
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FormatAlignCenter
import androidx.compose.material.icons.outlined.FormatBold
import androidx.compose.material.icons.outlined.FormatItalic
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.VerticalAlignBottom
import androidx.compose.material.icons.outlined.VerticalAlignTop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.openthermalprint.core.haptics.HapticEvent
import app.openthermalprint.core.haptics.LocalHaptics
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.Align
import app.openthermalprint.core.model.BarcodeType
import app.openthermalprint.core.model.DOTS_PER_MM
import app.openthermalprint.core.model.ElementKind
import app.openthermalprint.core.model.LabelDesign
import app.openthermalprint.core.model.LabelFolder
import app.openthermalprint.core.model.LabelFont
import app.openthermalprint.core.model.SavedLabel
import app.openthermalprint.core.model.TextElement
import app.openthermalprint.core.model.normalizeRotation
import app.openthermalprint.core.printing.LabelRenderer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MAX_EDITOR_HEIGHT_DP = 360f
private val CONTROL_BUTTON_SIZE = 48.dp
private val COMPACT_BUTTON_SIZE = 40.dp
private val PillShape = RoundedCornerShape(50)

/**
 * WYSIWYG label canvas: draws the design with the same renderer as the print pipeline and lets
 * the user select, drag, resize with the corner handle or pinch with two fingers. Coordinates
 * are converted between screen pixels and printer dots so positions match the printed label.
 */
@Composable
fun LabelEditorCanvas(
    renderer: LabelRenderer,
    design: LabelDesign,
    widthDots: Int,
    heightDots: Int?,
    selectedId: String?,
    onSelect: (String?) -> Unit,
    onTransform: (
        id: String,
        xDots: Int,
        yDots: Int,
        widthDots: Int?,
        heightDots: Int?,
    ) -> Unit,
    modifier: Modifier = Modifier,
) {
    val layout = remember(design, widthDots, heightDots) {
        renderer.layoutDesign(design, widthDots, heightDots)
    }
    val currentLayout by rememberUpdatedState(layout)
    val currentSelectedId by rememberUpdatedState(selectedId)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val currentOnTransform by rememberUpdatedState(onTransform)
    val haptics = LocalHaptics.current
    val selectionColor = MaterialTheme.colorScheme.primary
    val minTouchPx = with(LocalDensity.current) { 20.dp.toPx() }
    val handleTouchPx = with(LocalDensity.current) { 22.dp.toPx() }
    val handleRadiusPx = with(LocalDensity.current) { 6.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center,
    ) {
        val ratio = layout.heightDots.toFloat() / layout.widthDots
        val boxHeight = (maxWidth.value * ratio).coerceAtMost(MAX_EDITOR_HEIGHT_DP).dp
        val scale = minOf(
            maxWidth.value / layout.widthDots,
            boxHeight.value / layout.heightDots,
        )
        val canvasWidth = (layout.widthDots * scale).dp
        val canvasHeight = (layout.heightDots * scale).dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(boxHeight),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(canvasWidth, canvasHeight)
                    .clip(MaterialTheme.shapes.small)
                    .background(Color.White)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startScale = size.width.toFloat() /
                                currentLayout.widthDots.coerceAtLeast(1)
                            val startLayout = currentLayout
                            val selected = startLayout.elements
                                .firstOrNull { it.id == currentSelectedId }
                            val handle = selected?.let { b ->
                                val rad = Math.toRadians(b.rotation.toDouble())
                                val localX = b.boxWidth / 2f
                                val localY = b.boxHeight / 2f
                                val x = b.centerX + localX * cos(rad).toFloat() -
                                    localY * sin(rad).toFloat()
                                val y = b.centerY + localX * sin(rad).toFloat() +
                                    localY * cos(rad).toFloat()
                                Offset(x * startScale, y * startScale)
                            }
                            val onHandle = selected != null && handle != null &&
                                (down.position - handle).getDistance() <= handleTouchPx
                            val hit = if (onHandle) {
                                selected
                            } else {
                                hitTest(startLayout, down.position, startScale, minTouchPx)
                            }
                            var targetId: String? = hit?.id
                            var mode = when {
                                hit == null -> CanvasGestureMode.NONE
                                onHandle -> CanvasGestureMode.RESIZE
                                else -> CanvasGestureMode.MOVE
                            }
                            var startBounds = hit?.toBlockBounds()
                            var lastBounds = startBounds
                            val startPointer = down.position
                            var moved = false
                            var multiTouch = false
                            var pinchStartDistance = 1f
                            var pinchStartCentroid = Offset.Zero
                            var pinchStartBounds = BlockBounds(0f, 0f, 1f, 1f)
                            var pinchActive = false

                            if (hit != null) {
                                currentOnSelect(hit.id)
                                haptics.perform(HapticEvent.Pick)
                                down.consume()
                            }

                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                val scalePx = size.width.toFloat() /
                                    currentLayout.widthDots.coerceAtLeast(1)

                                if (pressed.size >= 2) {
                                    multiTouch = true
                                    if (targetId == null) {
                                        // Pinch the block under either finger, or fall back to
                                        // the selected block so small blocks remain easy to resize.
                                        val hitUnderFinger = pressed.asSequence()
                                            .mapNotNull { pointer ->
                                                hitTest(
                                                    currentLayout,
                                                    pointer.position,
                                                    scalePx,
                                                    minTouchPx,
                                                )
                                            }
                                            .firstOrNull()
                                        val chosen = hitUnderFinger?.let { bounds ->
                                            currentLayout.elements
                                                .firstOrNull { it.id == bounds.id }
                                                ?: bounds
                                        } ?: currentLayout.elements
                                            .firstOrNull { it.id == currentSelectedId }
                                        if (chosen != null) {
                                            targetId = chosen.id
                                            startBounds = chosen.toBlockBounds()
                                            lastBounds = startBounds
                                            if (chosen.id != currentSelectedId) {
                                                currentOnSelect(chosen.id)
                                            }
                                        }
                                    }
                                    val id = targetId
                                    val base = lastBounds
                                    if (id != null && base != null) {
                                        if (mode != CanvasGestureMode.PINCH) {
                                            val p1 = pressed[0].position
                                            val p2 = pressed[1].position
                                            pinchStartDistance =
                                                (p1 - p2).getDistance().coerceAtLeast(1f)
                                            pinchStartCentroid = (p1 + p2) / 2f / scalePx
                                            pinchStartBounds = base
                                            pinchActive = false
                                            mode = CanvasGestureMode.PINCH
                                            pressed.forEach { it.consume() }
                                        } else {
                                            val p1 = pressed[0].position
                                            val p2 = pressed[1].position
                                            val distance = (p1 - p2).getDistance()
                                            val scale = (distance / pinchStartDistance)
                                                .coerceIn(0.05f, 20f)
                                            val centroid = (p1 + p2) / 2f / scalePx
                                            val centroidDelta =
                                                (centroid - pinchStartCentroid).getDistance()
                                            if (!pinchActive && (
                                                    abs(scale - 1f) > 0.01f ||
                                                        centroidDelta >
                                                        viewConfiguration.touchSlop / scalePx
                                                    )
                                            ) {
                                                pinchActive = true
                                                haptics.perform(HapticEvent.Pick)
                                            }
                                            if (pinchActive) {
                                                val sb = pinchStartBounds
                                                val newWidth = sb.width * scale
                                                val newHeight = sb.height * scale
                                                val oldCenterX = sb.left + sb.width / 2f
                                                val oldCenterY = sb.top + sb.height / 2f
                                                val newCenterX = centroid.x -
                                                    (pinchStartCentroid.x - oldCenterX) * scale
                                                val newCenterY = centroid.y -
                                                    (pinchStartCentroid.y - oldCenterY) * scale
                                                val newLeft = newCenterX - newWidth / 2f
                                                val newTop = newCenterY - newHeight / 2f
                                                lastBounds = BlockBounds(
                                                    newLeft,
                                                    newTop,
                                                    newWidth,
                                                    newHeight,
                                                    sb.rotation,
                                                )
                                                currentOnTransform(
                                                    id,
                                                    newLeft.roundToInt(),
                                                    newTop.roundToInt(),
                                                    newWidth.roundToInt().coerceAtLeast(
                                                        TextElement.MIN_BOX_DOTS,
                                                    ),
                                                    newHeight.roundToInt().coerceAtLeast(
                                                        TextElement.MIN_BOX_DOTS,
                                                    ),
                                                )
                                                moved = true
                                            }
                                            pressed.forEach { it.consume() }
                                        }
                                    }
                                } else if (pressed.size == 1) {
                                    if (mode == CanvasGestureMode.PINCH) {
                                        // After one finger lifts, end the transform and wait for release.
                                        mode = CanvasGestureMode.NONE
                                        targetId = null
                                    } else if (targetId != null &&
                                        mode != CanvasGestureMode.NONE &&
                                        startBounds != null
                                    ) {
                                        val change = pressed.firstOrNull { it.id == down.id }
                                            ?: pressed[0]
                                        val delta = change.position - startPointer
                                        if (!moved &&
                                            delta.getDistance() > viewConfiguration.touchSlop
                                        ) {
                                            moved = true
                                        }
                                        if (moved) {
                                            val sb = startBounds
                                            val dx = delta.x / scalePx
                                            val dy = delta.y / scalePx
                                            when (mode) {
                                                CanvasGestureMode.MOVE -> {
                                                    val newX = sb.left + dx
                                                    val newY = sb.top + dy
                                                    lastBounds = BlockBounds(
                                                        newX,
                                                        newY,
                                                        sb.width,
                                                        sb.height,
                                                    )
                                                    currentOnTransform(
                                                        targetId!!,
                                                        newX.roundToInt(),
                                                        newY.roundToInt(),
                                                        null,
                                                        null,
                                                    )
                                                }
                                                CanvasGestureMode.RESIZE -> {
                                                    val rad = Math.toRadians(sb.rotation.toDouble())
                                                    val c = cos(rad).toFloat()
                                                    val s = sin(rad).toFloat()
                                                    val localDx = dx * c + dy * s
                                                    val localDy = -dx * s + dy * c
                                                    val newWidth = (sb.width + localDx)
                                                        .coerceAtLeast(
                                                            TextElement.MIN_BOX_DOTS.toFloat(),
                                                        )
                                                    val newHeight = (sb.height + localDy)
                                                        .coerceAtLeast(
                                                            TextElement.MIN_BOX_DOTS.toFloat(),
                                                        )
                                                    lastBounds = BlockBounds(
                                                        sb.left,
                                                        sb.top,
                                                        newWidth,
                                                        newHeight,
                                                        sb.rotation,
                                                    )
                                                    currentOnTransform(
                                                        targetId!!,
                                                        sb.left.roundToInt(),
                                                        sb.top.roundToInt(),
                                                        newWidth.roundToInt(),
                                                        newHeight.roundToInt(),
                                                    )
                                                }
                                                else -> Unit
                                            }
                                            change.consume()
                                        }
                                    } else {
                                        val change = pressed[0]
                                        if (!moved && (change.position - down.position)
                                                .getDistance() > viewConfiguration.touchSlop
                                        ) {
                                            moved = true
                                        }
                                    }
                                } else {
                                    if (targetId == null && !moved && !multiTouch) {
                                        currentOnSelect(null)
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    // The native canvas works in pixels, so convert dots with the pixel scale.
                    val drawScale = size.width / layout.widthDots
                    val native = drawContext.canvas.nativeCanvas
                    native.save()
                    native.scale(drawScale, drawScale)
                    renderer.drawDesign(native, design, layout)
                    native.restore()

                    val selected = layout.elements.firstOrNull { it.id == selectedId }
                    if (selected != null) {
                        val center = Offset(
                            selected.centerX * drawScale,
                            selected.centerY * drawScale,
                        )
                        val left = (selected.centerX - selected.boxWidth / 2f) * drawScale
                        val top = (selected.centerY - selected.boxHeight / 2f) * drawScale
                        val right = (selected.centerX + selected.boxWidth / 2f) * drawScale
                        val bottom = (selected.centerY + selected.boxHeight / 2f) * drawScale
                        rotate(degrees = selected.rotation, pivot = center) {
                            drawRect(
                                color = selectionColor,
                                topLeft = Offset(left, top),
                                size = Size(right - left, bottom - top),
                                style = Stroke(width = 1.5.dp.toPx()),
                            )
                            drawCircle(
                                color = Color.White,
                                radius = handleRadiusPx + 1.5.dp.toPx(),
                                center = Offset(right, bottom),
                            )
                            drawCircle(
                                color = selectionColor,
                                radius = handleRadiusPx,
                                center = Offset(right, bottom),
                            )
                        }
                    }
                }
                if (design.elements.isEmpty()) {
                    Text(
                        text = tr(R.string.print_editor_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF777777),
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(16.dp),
                    )
                }
            }
        }
    }
}

private enum class CanvasGestureMode { NONE, MOVE, RESIZE, PINCH }

private data class BlockBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val rotation: Float = 0f,
)

private fun LabelRenderer.ElementBounds.toBlockBounds() = BlockBounds(
    left = localLeft.toFloat(),
    top = localTop.toFloat(),
    width = boxWidth.toFloat(),
    height = boxHeight.toFloat(),
    rotation = rotation,
)

private fun hitTest(
    layout: LabelRenderer.DesignLayout,
    offset: Offset,
    scalePx: Float,
    minTouchPx: Float,
): LabelRenderer.ElementBounds? {
    val x = offset.x / scalePx
    val y = offset.y / scalePx
    val margin = (minTouchPx / scalePx).coerceAtLeast(6f)
    return layout.elements.lastOrNull { bounds ->
        val dx = x - bounds.centerX
        val dy = y - bounds.centerY
        val rad = Math.toRadians(bounds.rotation.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        val localX = dx * c + dy * s
        val localY = -dx * s + dy * c
        abs(localX) <= bounds.boxWidth / 2f + margin &&
            abs(localY) <= bounds.boxHeight / 2f + margin
    }
}

/** Controls for the currently selected block. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ElementInspector(
    element: TextElement,
    onTextChange: (String) -> Unit,
    onFontSizeChange: (Int) -> Unit,
    onBoldChange: (Boolean) -> Unit,
    onItalicChange: (Boolean) -> Unit,
    onMonoChange: (Boolean) -> Unit,
    onAlignChange: (Align) -> Unit,
    onBarcodeTypeChange: (BarcodeType) -> Unit,
    onFlipXChange: (Boolean) -> Unit,
    onFlipYChange: (Boolean) -> Unit,
    fontName: String,
    onPickFont: () -> Unit,
    onPosition: (MoveTarget) -> Unit,
    onStepMove: (Int, Int) -> Unit,
    onRotationChange: (Float) -> Unit,
    onCrop: () -> Unit,
    onFit: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHaptics.current
    var stepMm by remember { mutableStateOf(1) }
    val stepDots = stepMm * DOTS_PER_MM
    val textFocusRequester = remember { FocusRequester() }
    LaunchedEffect(element.id) {
        if (element.kind != ElementKind.IMAGE) {
            runCatching { textFocusRequester.requestFocus() }
        }
    }

    ElevatedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = tr(R.string.print_editor_selected),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                if (element.kind == ElementKind.IMAGE) {
                    FilledTonalIconButton(
                        onClick = {
                            haptics.perform(HapticEvent.Toggle)
                            onCrop()
                        },
                        modifier = Modifier.size(CONTROL_BUTTON_SIZE),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Crop,
                            contentDescription = tr(R.string.print_editor_crop),
                        )
                    }
                }
                FilledTonalIconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(CONTROL_BUTTON_SIZE),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = tr(R.string.print_editor_delete),
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr(R.string.print_editor_angle),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${element.rotation.roundToInt()}°",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Slider(
                value = element.rotation,
                onValueChange = onRotationChange,
                valueRange = 0f..359f,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                listOf(-90f, -45f, -15f, 15f, 45f, 90f).forEach { delta ->
                    OutlinedButton(
                        onClick = {
                            haptics.perform(HapticEvent.Toggle)
                            onRotationChange(normalizeRotation(element.rotation + delta))
                        },
                        shape = PillShape,
                        contentPadding = PaddingValues(horizontal = 2.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                    ) {
                        Text(
                            text = if (delta > 0f) "+${delta.toInt()}" else "${delta.toInt()}",
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (element.kind != ElementKind.IMAGE) {
                OutlinedTextField(
                    value = element.text,
                    onValueChange = onTextChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(textFocusRequester),
                    label = {
                        Text(
                            tr(
                                when (element.kind) {
                                    ElementKind.QR -> R.string.print_editor_qr_content
                                    ElementKind.BARCODE -> R.string.print_editor_barcode_content
                                    else -> R.string.print_editor_text
                                },
                            ),
                        )
                    },
                    placeholder = {
                        Text(
                            tr(
                                when (element.kind) {
                                    ElementKind.QR -> R.string.print_editor_qr_hint
                                    ElementKind.BARCODE -> R.string.print_editor_barcode_hint
                                    else -> R.string.print_editor_text_hint
                                },
                            ),
                        )
                    },
                    minLines = if (element.kind == ElementKind.TEXT) 2 else 1,
                )
            }

            if (element.kind == ElementKind.BARCODE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    BarcodeType.entries.forEach { type ->
                        FilterChip(
                            selected = element.barcodeType == type,
                            onClick = {
                                haptics.perform(HapticEvent.Toggle)
                                onBarcodeTypeChange(type)
                            },
                            shape = PillShape,
                            label = {
                                Text(
                                    tr(
                                        when (type) {
                                            BarcodeType.CODE128 -> R.string.print_barcode_code128
                                            BarcodeType.EAN13 -> R.string.print_barcode_ean13
                                            BarcodeType.CODE39 -> R.string.print_barcode_code39
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
            }

            if (element.kind != ElementKind.IMAGE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = tr(R.string.print_editor_size),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilledTonalIconButton(
                        onClick = {
                            haptics.perform(HapticEvent.Toggle)
                            onFontSizeChange(-4)
                        },
                        enabled = element.fontSizeDots > TextElement.MIN_FONT_DOTS,
                        modifier = Modifier.size(CONTROL_BUTTON_SIZE),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Remove,
                            contentDescription = tr(R.string.print_editor_smaller),
                        )
                    }
                    Text(
                        text = tr(
                            R.string.print_editor_size_value,
                            String.format(
                                Locale.getDefault(),
                                "%.1f",
                                element.fontSizeDots / DOTS_PER_MM.toFloat(),
                            ),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilledTonalIconButton(
                        onClick = {
                            haptics.perform(HapticEvent.Toggle)
                            onFontSizeChange(4)
                        },
                        enabled = element.fontSizeDots < TextElement.MAX_FONT_DOTS,
                        modifier = Modifier.size(CONTROL_BUTTON_SIZE),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = tr(R.string.print_editor_larger),
                        )
                    }
                }
            }

            if (element.kind == ElementKind.TEXT) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StyleChip(
                        selected = element.font == LabelFont.MONO,
                        icon = Icons.Outlined.TextFields,
                        label = tr(R.string.print_editor_mono),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                        onClick = { onMonoChange(element.font != LabelFont.MONO) },
                    )
                    StyleChip(
                        selected = element.bold,
                        icon = Icons.Outlined.FormatBold,
                        label = tr(R.string.print_editor_bold),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                        onClick = { onBoldChange(!element.bold) },
                    )
                    StyleChip(
                        selected = element.italic,
                        icon = Icons.Outlined.FormatItalic,
                        label = tr(R.string.print_editor_italic),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                        onClick = { onItalicChange(!element.italic) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StyleChip(
                        selected = element.align == Align.START,
                        icon = Icons.AutoMirrored.Outlined.FormatAlignLeft,
                        label = tr(R.string.print_editor_align_left),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                        onClick = { onAlignChange(Align.START) },
                    )
                    StyleChip(
                        selected = element.align == Align.CENTER,
                        icon = Icons.Outlined.FormatAlignCenter,
                        label = tr(R.string.print_editor_align_center),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                        onClick = { onAlignChange(Align.CENTER) },
                    )
                    StyleChip(
                        selected = element.align == Align.END,
                        icon = Icons.AutoMirrored.Outlined.FormatAlignRight,
                        label = tr(R.string.print_editor_align_right),
                        modifier = Modifier
                            .weight(1f)
                            .height(COMPACT_BUTTON_SIZE),
                        onClick = { onAlignChange(Align.END) },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tr(R.string.print_editor_font),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedButton(
                        onClick = {
                            haptics.perform(HapticEvent.Toggle)
                            onPickFont()
                        },
                        shape = PillShape,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp),
                    ) {
                        Text(
                            text = fontName,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = tr(R.string.print_editor_font_change),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (element.kind == ElementKind.TEXT || element.kind == ElementKind.IMAGE) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = tr(R.string.print_editor_transforms),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    StyleChip(
                        selected = element.flipX,
                        icon = Icons.Outlined.SwapHoriz,
                        label = tr(R.string.print_editor_flip_h),
                        onClick = { onFlipXChange(!element.flipX) },
                    )
                    StyleChip(
                        selected = element.flipY,
                        icon = Icons.Outlined.SwapVert,
                        label = tr(R.string.print_editor_flip_v),
                        onClick = { onFlipYChange(!element.flipY) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tr(R.string.print_editor_box),
                    style = MaterialTheme.typography.bodyMedium,
                )
                FilterChip(
                    selected = element.fitsText,
                    onClick = {
                        haptics.perform(HapticEvent.Toggle)
                        onFit()
                    },
                    shape = PillShape,
                    label = {
                        Text(
                            tr(
                                if (element.kind == ElementKind.TEXT) {
                                    R.string.print_editor_fit_text
                                } else {
                                    R.string.print_editor_fit_auto
                                },
                            ),
                        )
                    },
                )
            }
            Text(
                text = tr(R.string.print_editor_resize_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tr(R.string.print_editor_position),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = tr(R.string.print_editor_step),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                listOf(1, 2, 5).forEach { mm ->
                    FilterChip(
                        selected = stepMm == mm,
                        onClick = {
                            haptics.perform(HapticEvent.Toggle)
                            stepMm = mm
                        },
                        shape = PillShape,
                        label = { Text(tr(R.string.print_editor_step_value, mm)) },
                    )
                }
            }

            // Two compact groups: step keypad on the left, snap-to-edge controls on the right.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = tr(R.string.print_editor_move_step_group),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Spacer(Modifier.size(COMPACT_BUTTON_SIZE))
                        MoveButton(
                            icon = Icons.Outlined.KeyboardArrowUp,
                            label = tr(R.string.print_editor_nudge_up),
                            onClick = { onStepMove(0, -stepDots) },
                        )
                        Spacer(Modifier.size(COMPACT_BUTTON_SIZE))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MoveButton(
                            icon = Icons.AutoMirrored.Outlined.KeyboardArrowLeft,
                            label = tr(R.string.print_editor_nudge_left),
                            onClick = { onStepMove(-stepDots, 0) },
                        )
                        Spacer(Modifier.size(COMPACT_BUTTON_SIZE))
                        MoveButton(
                            icon = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                            label = tr(R.string.print_editor_nudge_right),
                            onClick = { onStepMove(stepDots, 0) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Spacer(Modifier.size(COMPACT_BUTTON_SIZE))
                        MoveButton(
                            icon = Icons.Outlined.KeyboardArrowDown,
                            label = tr(R.string.print_editor_nudge_down),
                            onClick = { onStepMove(0, stepDots) },
                        )
                        Spacer(Modifier.size(COMPACT_BUTTON_SIZE))
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = tr(R.string.print_editor_move_edge_group),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 3x3 snap keypad: arrow cross around the center button.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MoveButton(
                            icon = Icons.Outlined.AlignHorizontalLeft,
                            label = tr(R.string.print_editor_move_left),
                            onClick = { onPosition(MoveTarget.LEFT) },
                        )
                        MoveButton(
                            icon = Icons.Outlined.ArrowUpward,
                            label = tr(R.string.print_editor_move_side_top),
                            onClick = { onPosition(MoveTarget.TOP_CENTER) },
                        )
                        MoveButton(
                            icon = Icons.Outlined.AlignHorizontalRight,
                            label = tr(R.string.print_editor_move_right),
                            onClick = { onPosition(MoveTarget.RIGHT) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MoveButton(
                            icon = Icons.AutoMirrored.Outlined.ArrowBack,
                            label = tr(R.string.print_editor_move_side_left),
                            onClick = { onPosition(MoveTarget.LEFT_CENTER) },
                        )
                        FilledIconButton(
                            onClick = {
                                haptics.perform(HapticEvent.Toggle)
                                onPosition(MoveTarget.CENTER)
                            },
                            modifier = Modifier.size(COMPACT_BUTTON_SIZE),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CenterFocusStrong,
                                contentDescription = tr(R.string.print_editor_move_center),
                            )
                        }
                        MoveButton(
                            icon = Icons.AutoMirrored.Outlined.ArrowForward,
                            label = tr(R.string.print_editor_move_side_right),
                            onClick = { onPosition(MoveTarget.RIGHT_CENTER) },
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MoveButton(
                            icon = Icons.Outlined.VerticalAlignTop,
                            label = tr(R.string.print_editor_move_up),
                            onClick = { onPosition(MoveTarget.UP) },
                        )
                        MoveButton(
                            icon = Icons.Outlined.ArrowDownward,
                            label = tr(R.string.print_editor_move_side_bottom),
                            onClick = { onPosition(MoveTarget.BOTTOM_CENTER) },
                        )
                        MoveButton(
                            icon = Icons.Outlined.VerticalAlignBottom,
                            label = tr(R.string.print_editor_move_down),
                            onClick = { onPosition(MoveTarget.DOWN) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoveButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val haptics = LocalHaptics.current
    FilledTonalIconButton(
        onClick = {
            haptics.perform(HapticEvent.Toggle)
            onClick()
        },
        modifier = Modifier.size(COMPACT_BUTTON_SIZE),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
        )
    }
}

@Composable
private fun StyleChip(
    selected: Boolean,
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val haptics = LocalHaptics.current
    FilterChip(
        selected = selected,
        onClick = {
            haptics.perform(HapticEvent.Toggle)
            onClick()
        },
        modifier = modifier,
        shape = PillShape,
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        },
        label = { Text(label, maxLines = 1) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavedLabelsSheet(
    labels: List<SavedLabel>,
    onOpen: (String) -> Unit,
    onDelete: (String) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = tr(R.string.print_labels_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onNew) {
                    Text(tr(R.string.print_editor_new))
                }
            }
            if (labels.isEmpty()) {
                Text(
                    text = tr(R.string.print_labels_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn {
                    items(labels, key = { it.id }) { label ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpen(label.id) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.Label,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp),
                            ) {
                                Text(text = label.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    text = tr(R.string.print_labels_elements, label.design.elements.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { onDelete(label.id) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = tr(R.string.print_labels_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaveLabelDialog(
    initialName: String,
    folders: List<LabelFolder> = emptyList(),
    initialFolderId: String = "",
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var folderId by remember(initialFolderId, folders) {
        mutableStateOf(folders.firstOrNull { it.id == initialFolderId }?.id ?: "")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.print_editor_save_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(tr(R.string.print_editor_label_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (folders.isNotEmpty()) {
                    Text(
                        text = tr(R.string.print_folder),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = folderId.isEmpty(),
                            onClick = { folderId = "" },
                            shape = PillShape,
                            label = { Text(tr(R.string.print_folder_none)) },
                        )
                        folders.forEach { folder ->
                            FilterChip(
                                selected = folderId == folder.id,
                                onClick = { folderId = folder.id },
                                shape = PillShape,
                                label = { Text(folder.name) },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim(), folderId) }) {
                Text(tr(R.string.print_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.print_cancel))
            }
        },
    )
}

private data class CropRect(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
)

private fun decodeCropBitmap(path: String): android.graphics.Bitmap? {
    if (path.isBlank()) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) {
        sample *= 2
    }
    return BitmapFactory.decodeFile(
        path,
        BitmapFactory.Options().apply { inSampleSize = sample },
    )
}

/** Lets the user drag the four corners of a crop rectangle over a photo block. */
@Composable
fun CropImageDialog(
    element: TextElement,
    onDismiss: () -> Unit,
    onApply: (Float, Float, Float, Float) -> Unit,
) {
    val bitmap = remember(element.imagePath) { decodeCropBitmap(element.imagePath) }
    val haptics = LocalHaptics.current
    val accent = MaterialTheme.colorScheme.primary
    var crop by remember(element.id) {
        mutableStateOf(
            CropRect(
                left = element.cropLeft.coerceIn(0f, 0.95f),
                top = element.cropTop.coerceIn(0f, 0.95f),
                right = element.cropRight.coerceIn(0.05f, 1f),
                bottom = element.cropBottom.coerceIn(0.05f, 1f),
            ),
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.print_editor_crop_title)) },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (bitmap == null) {
                    Text(tr(R.string.print_image_failed))
                } else {
                    val imageAspect = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
                    val previewModifier = if (imageAspect >= 1f) {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(imageAspect)
                    } else {
                        Modifier
                            .height(300.dp)
                            .aspectRatio(imageAspect)
                    }
                    Box(
                        modifier = previewModifier
                            .clip(MaterialTheme.shapes.small)
                            .background(Color.White)
                            .pointerInput(bitmap) {
                                var active = -1
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                        val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                        val corners = listOf(
                                            crop.left to crop.top,
                                            crop.right to crop.top,
                                            crop.left to crop.bottom,
                                            crop.right to crop.bottom,
                                        )
                                        var best = -1
                                        var bestDist = Float.MAX_VALUE
                                        corners.forEachIndexed { index, (cx, cy) ->
                                            val dist = (nx - cx) * (nx - cx) + (ny - cy) * (ny - cy)
                                            if (dist < bestDist) {
                                                bestDist = dist
                                                best = index
                                            }
                                        }
                                        if (bestDist <= 0.05f) {
                                            active = best
                                            haptics.perform(HapticEvent.Pick)
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        if (active < 0) return@detectDragGestures
                                        change.consume()
                                        val dx = dragAmount.x / size.width
                                        val dy = dragAmount.y / size.height
                                        val minSize = 0.08f
                                        crop = when (active) {
                                            0 -> crop.copy(
                                                left = (crop.left + dx).coerceIn(0f, crop.right - minSize),
                                                top = (crop.top + dy).coerceIn(0f, crop.bottom - minSize),
                                            )
                                            1 -> crop.copy(
                                                right = (crop.right + dx).coerceIn(crop.left + minSize, 1f),
                                                top = (crop.top + dy).coerceIn(0f, crop.bottom - minSize),
                                            )
                                            2 -> crop.copy(
                                                left = (crop.left + dx).coerceIn(0f, crop.right - minSize),
                                                bottom = (crop.bottom + dy).coerceIn(crop.top + minSize, 1f),
                                            )
                                            else -> crop.copy(
                                                right = (crop.right + dx).coerceIn(crop.left + minSize, 1f),
                                                bottom = (crop.bottom + dy).coerceIn(crop.top + minSize, 1f),
                                            )
                                        }
                                    },
                                    onDragEnd = { active = -1 },
                                    onDragCancel = { active = -1 },
                                )
                            },
                    ) {
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Canvas(Modifier.fillMaxSize()) {
                            val left = crop.left * size.width
                            val top = crop.top * size.height
                            val right = crop.right * size.width
                            val bottom = crop.bottom * size.height
                            val shade = Color.Black.copy(alpha = 0.45f)
                            drawRect(shade, Offset(0f, 0f), Size(size.width, top))
                            drawRect(shade, Offset(0f, bottom), Size(size.width, size.height - bottom))
                            drawRect(shade, Offset(0f, top), Size(left, bottom - top))
                            drawRect(shade, Offset(right, top), Size(size.width - right, bottom - top))
                            drawRect(
                                color = Color.White,
                                topLeft = Offset(left, top),
                                size = Size(right - left, bottom - top),
                                style = Stroke(width = 2.dp.toPx()),
                            )
                            val radius = 6.dp.toPx()
                            listOf(
                                Offset(left, top),
                                Offset(right, top),
                                Offset(left, bottom),
                                Offset(right, bottom),
                            ).forEach { corner ->
                                drawCircle(Color.White, radius + 1.5.dp.toPx(), corner)
                                drawCircle(accent, radius, corner)
                            }
                        }
                    }
                }
                Text(
                    text = tr(R.string.print_editor_crop_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = { crop = CropRect() }) {
                    Text(tr(R.string.print_editor_crop_reset))
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = bitmap != null,
                onClick = { onApply(crop.left, crop.top, crop.right, crop.bottom) },
            ) {
                Text(tr(R.string.print_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr(R.string.print_cancel))
            }
        },
    )
}
