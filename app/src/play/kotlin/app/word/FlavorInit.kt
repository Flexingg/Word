package app.word

import app.word.feature.notes.SlideOcr
import app.word.play.MlKitSlideOcr

/** Play build: ML Kit slide scanning. */
object FlavorInit {
    fun install() {
        SlideOcr.recognizer = MlKitSlideOcr
    }
}
