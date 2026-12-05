package app.word.core.model

/**
 * Switch for future experiments: a feature that should ship in the foss build first, to be tried and debugged before it
 * reaches Google Play, can check [enabled]. It is set once at startup from the app's BuildConfig.LABS (true for foss,
 * false for play). It currently gates nothing: every feature is on in both builds. Data written by a gated feature must
 * stay readable when it is off (the Play build migrates the same database), so gate only UI and background jobs,
 * never schema.
 */
object Labs {
    @Volatile
    var enabled: Boolean = false
}
