package app.word.core.model

/**
 * Experimental features ("Labs") that ship in the foss build first so they can be tried and debugged before they
 * reach Google Play. [enabled] is set once at startup from the app's BuildConfig.LABS (true for foss, false for
 * play); feature code checks it to show or hide entry points. Data written by a Labs feature must stay readable when
 * Labs is off (the Play build migrates the same database), so gate only UI and background jobs, never schema.
 */
object Labs {
    @Volatile
    var enabled: Boolean = false
}
