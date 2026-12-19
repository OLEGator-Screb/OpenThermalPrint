package app.openthermalprint.feature.printers

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import app.openthermalprint.core.model.Drivers
import app.openthermalprint.core.model.PrinterModel

/**
 * Stylised product illustration for a supported printer. There are no shipped photos, so the
 * shape is derived from the model family (portable label printer vs desktop receipt printer)
 * and the print head width.
 */
@Composable
fun PrinterThumbnail(model: PrinterModel, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val portable = Drivers.usesPhomemoProtocol(model.driverId)
    val wide = Drivers.paperWidthDots(model.driverId) > 384
    val bodyColor = if (portable) Color(0xFF2E3138) else Color(0xFF3C414B)
    val bodyHighlight = if (portable) Color(0xFF4A4F59) else Color(0xFF5B6270)
    val paper = Color(0xFFF7F5F0)
    val ink = Color(0xFF2A2A2A)

    Canvas(modifier = modifier.size(width = 84.dp, height = 62.dp)) {
        val w = size.width
        val h = size.height
        val bodyWidth = if (wide) w * 0.86f else w * 0.62f
        val bodyHeight = if (portable) h * 0.48f else h * 0.42f
        val left = (w - bodyWidth) / 2f
        val top = h * 0.40f
        val radius = CornerRadius(w * 0.07f, w * 0.07f)

        // Soft shadow under the device.
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.18f),
            topLeft = Offset(left + 2f, top + bodyHeight - 2f),
            size = Size(bodyWidth, bodyHeight * 0.5f),
            cornerRadius = radius,
        )

        // Paper / label sticking out of the top.
        val paperWidth = bodyWidth * if (portable) 0.68f else 0.76f
        val paperLeft = left + (bodyWidth - paperWidth) / 2f
        val paperHeight = top + 4f
        drawRoundRect(
            color = paper,
            topLeft = Offset(paperLeft, 2f),
            size = Size(paperWidth, paperHeight),
            cornerRadius = CornerRadius(3f, 3f),
        )
        // Printed content on the label: a title bar, a few lines and a QR block.
        drawRect(
            color = ink,
            topLeft = Offset(paperLeft + paperWidth * 0.12f, 8f),
            size = Size(paperWidth * 0.5f, 3f),
        )
        for (i in 0 until 3) {
            drawRect(
                color = ink.copy(alpha = 0.55f),
                topLeft = Offset(paperLeft + paperWidth * 0.12f, 16f + i * 6f),
                size = Size(paperWidth * (0.7f - i * 0.12f), 2f),
            )
        }
        val qr = paperWidth * 0.22f
        val qrLeft = paperLeft + paperWidth * 0.66f
        val qrTop = 15f
        for (x in 0 until 4) {
            for (y in 0 until 4) {
                if ((x + y * 3) % 5 != 1) {
                    drawRect(
                        color = ink,
                        topLeft = Offset(qrLeft + x * qr / 4f, qrTop + y * qr / 4f),
                        size = Size(qr / 4f, qr / 4f),
                    )
                }
            }
        }

        // Main body with a vertical highlight.
        drawRoundRect(
            brush = Brush.verticalGradient(
                listOf(bodyHighlight, bodyColor),
                startY = top,
                endY = top + bodyHeight,
            ),
            topLeft = Offset(left, top),
            size = Size(bodyWidth, bodyHeight),
            cornerRadius = radius,
        )
        // Paper slot.
        drawRoundRect(
            color = Color.Black.copy(alpha = 0.45f),
            topLeft = Offset(left + bodyWidth * 0.12f, top + bodyHeight * 0.12f),
            size = Size(bodyWidth * 0.76f, bodyHeight * 0.10f),
            cornerRadius = CornerRadius(2f, 2f),
        )
        // Front lip / output tray.
        drawRoundRect(
            color = bodyHighlight.copy(alpha = 0.75f),
            topLeft = Offset(left + bodyWidth * 0.16f, top + bodyHeight * 0.62f),
            size = Size(bodyWidth * 0.68f, bodyHeight * 0.30f),
            cornerRadius = CornerRadius(3f, 3f),
        )
        // Status LED.
        drawCircle(
            color = scheme.primary,
            radius = w * 0.016f,
            center = Offset(left + bodyWidth - w * 0.05f, top + bodyHeight * 0.16f),
        )
        // Feet.
        drawRect(
            color = Color.Black.copy(alpha = 0.25f),
            topLeft = Offset(left + bodyWidth * 0.12f, top + bodyHeight),
            size = Size(bodyWidth * 0.18f, h * 0.03f),
        )
        drawRect(
            color = Color.Black.copy(alpha = 0.25f),
            topLeft = Offset(left + bodyWidth * 0.70f, top + bodyHeight),
            size = Size(bodyWidth * 0.18f, h * 0.03f),
        )
        if (!portable) {
            // Receipt roll behind a desktop printer.
            drawCircle(
                color = paper,
                radius = bodyWidth * 0.18f,
                center = Offset(left + bodyWidth / 2f, top - bodyHeight * 0.08f),
            )
            drawCircle(
                color = bodyColor,
                radius = bodyWidth * 0.05f,
                center = Offset(left + bodyWidth / 2f, top - bodyHeight * 0.08f),
            )
        }
    }
}
