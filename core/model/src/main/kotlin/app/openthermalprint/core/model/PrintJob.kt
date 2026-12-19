package app.openthermalprint.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a queued job prints. Stored as a snapshot so history can reprint without UI state. */
@Serializable
sealed interface PrintJobContent {
    @Serializable
    @SerialName("text")
    data class Text(val text: String) : PrintJobContent

    @Serializable
    @SerialName("test")
    data class TestLabel(val printerName: String) : PrintJobContent

    @Serializable
    @SerialName("label")
    data class Label(val design: LabelDesign) : PrintJobContent
}

/**
 * A print job in the persistent queue or history. [printer] is a snapshot of the configuration
 * (driver, label size, position, offsets) at submission time.
 */
@Serializable
data class PrintJob(
    val id: String,
    val printer: PrinterConfig,
    val content: PrintJobContent,
    val status: PrintJobStatus = PrintJobStatus.QUEUED,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
    val finishedAt: Long? = null,
    val sentBytes: Int = 0,
    val totalBytes: Int = 0,
    val error: String? = null,
) {
    val active: Boolean
        get() = status == PrintJobStatus.QUEUED ||
            status == PrintJobStatus.RENDERING ||
            status == PrintJobStatus.SENDING

    val progress: Float
        get() = if (totalBytes <= 0) 0f else (sentBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}
