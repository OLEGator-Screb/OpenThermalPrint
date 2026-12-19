package app.openthermalprint.core.common

/** Errors surfaced to the UI layer. Never leak platform exceptions into features. */
sealed interface AppError {
    val message: String?

    data class Permission(override val message: String?) : AppError
    data class Transport(val kind: Kind, override val message: String?, val cause: Throwable? = null) : AppError {
        enum class Kind { NOT_CONNECTED, TIMEOUT, IO, UNSUPPORTED }
    }
    data class Protocol(override val message: String?) : AppError
    data class Plugin(val pluginId: String, override val message: String?) : AppError
    data class Storage(override val message: String?) : AppError
    data class Unknown(override val message: String?) : AppError
}
