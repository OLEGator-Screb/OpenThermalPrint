package app.openthermalprint.feature.print

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.ViewStream
import androidx.compose.material.icons.outlined.ViewWeek
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.BarcodeType

/**
 * Material 3 bottom sheet for inserting a QR code or a linear barcode. Choices are shown as
 * elevated cards in a two-column grid; tapping one inserts the block and closes the sheet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CodeInsertSheet(
    onAddQr: () -> Unit,
    onAddBarcode: (BarcodeType) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = tr(R.string.print_editor_codes_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    text = tr(R.string.print_editor_codes_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            CodeChoiceRow {
                CodeChoiceCard(
                    icon = Icons.Outlined.QrCode2,
                    label = tr(R.string.print_editor_codes_qr),
                    onClick = onAddQr,
                    modifier = Modifier.weight(1f),
                )
                CodeChoiceCard(
                    icon = Icons.Outlined.ViewWeek,
                    label = tr(
                        R.string.print_editor_codes_barcode,
                        tr(R.string.print_barcode_code128),
                    ),
                    onClick = { onAddBarcode(BarcodeType.CODE128) },
                    modifier = Modifier.weight(1f),
                )
            }
            CodeChoiceRow {
                CodeChoiceCard(
                    icon = Icons.Outlined.Straighten,
                    label = tr(
                        R.string.print_editor_codes_barcode,
                        tr(R.string.print_barcode_ean13),
                    ),
                    onClick = { onAddBarcode(BarcodeType.EAN13) },
                    modifier = Modifier.weight(1f),
                )
                CodeChoiceCard(
                    icon = Icons.Outlined.ViewStream,
                    label = tr(
                        R.string.print_editor_codes_barcode,
                        tr(R.string.print_barcode_code39),
                    ),
                    onClick = { onAddBarcode(BarcodeType.CODE39) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CodeChoiceRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun CodeChoiceCard(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ElevatedCard(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.heightIn(min = 88.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(30.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center,
                minLines = 2,
                maxLines = 2,
            )
        }
    }
}
