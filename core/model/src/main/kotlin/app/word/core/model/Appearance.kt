package app.word.core.model

/** Light, dark, AMOLED pure black, or follow the system setting. */
enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
    AMOLED("AMOLED");

    companion object {
        val DEFAULT = SYSTEM
        fun fromName(name: String?): ThemeMode = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * How big everything is drawn: text, spacing, buttons and cards scale together, so a smaller size fits more on screen
 * with the same proportions. Multiplies the phone's own display and font size settings rather than replacing them.
 */
enum class UiSize(val label: String, val scale: Float) {
    COMFORTABLE("Comfortable", 1f),
    COMPACT("Compact", 0.92f),
    DENSE("Dense", 0.85f);

    companion object {
        val DEFAULT = COMFORTABLE
        fun fromName(name: String?): UiSize = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * Where the theme's accent comes from: the device's wallpaper (Android 12+), Word's built-in deep teal & gold, or a
 * colour picked by the user.
 */
sealed interface ThemeColor {
    data object Device : ThemeColor
    data object Default : ThemeColor
    data class Custom(val argb: Int) : ThemeColor

    companion object {
        /** Ready-made picks shown as swatches; any colour can be chosen with the hue and vividness sliders too. */
        val Presets: List<Int> = listOf(
            0xFF0F5C62, 0xFFB8860B, 0xFFE0533A, 0xFFD81B60, 0xFF8E24AA, 0xFF5E35B1,
            0xFF1E88E5, 0xFF00897B, 0xFF43A047, 0xFF7CB342, 0xFFF9A825, 0xFF6D4C41,
        ).map { it.toInt() }
    }
}

/** Colour palette generation strategy, matching Salt's three expressive tiers and ten Material schemes. */
enum class ColorStyle(val label: String, val description: String) {
    MONOTONE("Monotone", "Neutral greys with colour for status and alerts."),
    BALANCED("Balanced", "Soft surfaces with your usual accent colours."),
    VIVID("Vivid", "Stronger colours on cards, controls and charts."),
    NEUTRAL("Neutral", "A light wash of your accent across quiet greys."),
    MONOCHROME("Monochrome", "Black, white and grey with high-contrast controls."),
    TONAL_SPOT("Tonal Spot", "Soft accents with gently tinted surfaces."),
    VIBRANT("Vibrant", "A saturated main colour with bright companion tones."),
    RAINBOW("Rainbow", "Colourful accents on neutral backgrounds."),
    EXPRESSIVE("Expressive", "A surprising shift in hue with contrasting accents."),
    FIDELITY("Fidelity", "Stays close to your colour and adds a complement."),
    CONTENT("Content", "Pairs your colour with neighbouring hues."),
    FRUIT_SALAD("Fruit Salad", "Shifts the first two accents and keeps your original hue."),
    CMF("CMF", "A coordinated family of shades from your chosen colour.");

    val isMaterial: Boolean get() = this != MONOTONE && this != BALANCED && this != VIVID
    val usesSeed: Boolean get() = this != MONOTONE && this != MONOCHROME

    companion object {
        val DEFAULT = EXPRESSIVE
        fun fromName(name: String?): ColorStyle = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}
