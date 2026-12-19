package app.openthermalprint.feature.print

import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.openthermalprint.core.data.GoogleFontSpec
import app.openthermalprint.core.data.GoogleFontsCatalog
import app.openthermalprint.core.i18n.tr
import app.openthermalprint.core.model.FontSource
import app.openthermalprint.core.model.InstalledFont
import app.openthermalprint.core.model.LabelFont
import app.openthermalprint.core.model.TextElement

/** Human-readable name for a text block's current font. */
@Composable
fun textElementFontName(element: TextElement, fonts: List<InstalledFont>): String {
    if (element.fontPath.isNotBlank()) {
        fonts.firstOrNull { it.path == element.fontPath }?.let { return it.name }
    }
    return builtInFontName(element.font)
}

@Composable
fun builtInFontName(font: LabelFont): String = tr(
    when (font) {
        LabelFont.SANS -> R.string.print_editor_font_sans
        LabelFont.CONDENSED -> R.string.print_editor_font_condensed
        LabelFont.SERIF -> R.string.print_editor_font_serif
        LabelFont.MONO -> R.string.print_editor_font_mono
    },
)

/** Sample text used in font previews: the block's own text when available. */
@Composable
fun fontPreviewSample(element: TextElement): String {
    val firstLine = element.text.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    return firstLine.ifBlank { tr(R.string.print_fonts_preview_sample) }.take(48)
}

private fun builtInTypeface(font: LabelFont): Typeface = Typeface.create(
    when (font) {
        LabelFont.SANS -> "sans-serif"
        LabelFont.CONDENSED -> "sans-serif-condensed"
        LabelFont.SERIF -> "serif"
        LabelFont.MONO -> "monospace"
    },
    Typeface.NORMAL,
)

private fun fileTypeface(path: String): Typeface? =
    runCatching { Typeface.createFromFile(path) }.getOrNull()

@Composable
private fun FontPreview(
    sample: String,
    typeface: Typeface,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.fillMaxWidth().height(26.dp)) {
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textSize = 18.sp.toPx()
            this.color = color.toArgb()
        }
        val fitted = TextUtils.ellipsize(
            sample,
            TextPaint(paint),
            size.width.coerceAtLeast(1f),
            TextUtils.TruncateAt.END,
        ).toString()
        drawContext.canvas.nativeCanvas.drawText(fitted, 0f, size.height * 0.72f, paint)
    }
}

@Composable
private fun FontRow(
    name: String,
    subtitle: String?,
    sample: String,
    typeface: Typeface,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val contentColor = if (enabled) {
        MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleSmall,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            FontPreview(
                sample = sample,
                typeface = typeface,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else contentColor,
            )
        }
        trailing?.invoke()
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/**
 * Font chooser with live previews written in each font. Built-in fonts, user-imported files and
 * Google Fonts live in one sheet. Selecting a row calls [onSelect] with the built-in font and the
 * installed file path (empty for built-in fonts).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FontPickerSheet(
    selectedFont: LabelFont,
    selectedFontPath: String,
    sample: String,
    fonts: List<InstalledFont>,
    busyFamily: String?,
    onSelect: (LabelFont, String) -> Unit,
    onImportFile: () -> Unit,
    onDownloadGoogle: (GoogleFontSpec) -> Unit,
    onDeleteFont: (InstalledFont) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 680.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                Text(
                    text = tr(R.string.print_fonts_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            item { SectionTitle(tr(R.string.print_fonts_builtin)) }
            items(LabelFont.values().toList(), key = { "builtin_${it.name}" }) { font ->
                val selected = selectedFontPath.isBlank() && selectedFont == font
                FontRow(
                    name = builtInFontName(font),
                    subtitle = null,
                    sample = sample,
                    typeface = remember(font) { builtInTypeface(font) },
                    selected = selected,
                    onClick = { onSelect(font, "") },
                )
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = tr(R.string.print_fonts_custom),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onImportFile) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(tr(R.string.print_fonts_import))
                    }
                }
            }
            if (fonts.isEmpty()) {
                item {
                    Text(
                        text = tr(R.string.print_fonts_custom_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            } else {
                items(fonts, key = { it.id }) { font ->
                    val selected = selectedFontPath == font.path
                    val typeface = remember(font.path) {
                        fileTypeface(font.path) ?: Typeface.DEFAULT
                    }
                    FontRow(
                        name = font.name,
                        subtitle = tr(
                            if (font.source == FontSource.GOOGLE) {
                                R.string.print_fonts_source_google
                            } else {
                                R.string.print_fonts_source_file
                            },
                        ),
                        sample = sample,
                        typeface = typeface,
                        selected = selected,
                        onClick = { onSelect(LabelFont.SANS, font.path) },
                        trailing = {
                            IconButton(onClick = { onDeleteFont(font) }) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = tr(R.string.print_fonts_delete),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }

            item {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                SectionTitle(tr(R.string.print_fonts_google))
                Text(
                    text = tr(R.string.print_fonts_google_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            items(GoogleFontsCatalog.ALL, key = { "google_${it.family}" }) { spec ->
                val installed = fonts.firstOrNull {
                    it.source == FontSource.GOOGLE &&
                        it.name.substringBefore(" (").trim().equals(spec.family, ignoreCase = true)
                }
                val busy = busyFamily == spec.family
                val anyBusy = busyFamily != null
                val typeface = remember(installed?.path, spec.family) {
                    installed?.path?.let(::fileTypeface) ?: Typeface.DEFAULT
                }
                FontRow(
                    name = spec.family,
                    subtitle = if (installed != null) {
                        tr(R.string.print_fonts_source_google)
                    } else {
                        null
                    },
                    sample = sample,
                    typeface = typeface,
                    selected = installed != null && selectedFontPath == installed.path,
                    enabled = installed != null || !anyBusy,
                    onClick = {
                        if (installed != null) {
                            onSelect(LabelFont.SANS, installed.path)
                        } else {
                            onDownloadGoogle(spec)
                        }
                    },
                    trailing = {
                        if (installed == null) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier
                                        .padding(12.dp)
                                        .size(22.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                IconButton(
                                    onClick = { onDownloadGoogle(spec) },
                                    enabled = !anyBusy,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Download,
                                        contentDescription = tr(R.string.print_fonts_download),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}

