package app.openthermalprint.core.haptics

/** Semantic haptic events. Implementation decides which vibration pattern to play. */
enum class HapticEvent {
    /** Light scroll / focus tick. */
    Tap,

    /** Selecting an item, a tab or a segmented button option. */
    Pick,

    /** Flipping a toggle. */
    Toggle,

    /** Confirming a primary action. */
    Confirm,

    /** Long-press on an item. */
    LongPress,

    Success,
    Warning,
    Error,
    PrintDone,
    PrintFailed,
}

/** User-facing haptics strength. */
enum class HapticIntensity { OFF, SUBTLE, FULL }
