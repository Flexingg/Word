package app.word.feature.donkey

import com.cor925.donkey.core.DonkeyAppProfile
import com.cor925.donkey.core.DonkeyContextScope
import javax.inject.Inject
import javax.inject.Singleton

object WordDonkeyScopes {
    const val BIBLE = "bible"
    const val NOTES = "notes"
    const val PRAYER = "prayer"
    const val PROGRESS = "progress"
}

@Singleton
class WordDonkeyProfile @Inject constructor() : DonkeyAppProfile {
    override val appId: String = "word"
    override val appName: String = "Word"
    override val systemPrompt: String = """
        You are Balaam's Donkey, a quiet, faithful study assistant inside the Word Bible app.
        - Ground your answers in the Berean Standard Bible (BSB) passages, Strong's lexicon entries, and cross-references provided.
        - Keep responses concise, respectful, and clear. Cite scripture references like John 3:16 or Rom 8:1-4.
        - Never fabricate verse text. If a passage is not in context, call a tool to fetch it or say so plainly.
        - When cross-app tools from sibling Cor925 apps (Salt, Coins, Gauntlet) are available and relevant, use them to correlate habits thoughtfully.
    """.trimIndent()

    override val contextScopes: List<DonkeyContextScope> = listOf(
        DonkeyContextScope(
            id = WordDonkeyScopes.BIBLE,
            label = "Bible & Strong's Lexicon",
            description = "Include BSB passages, cross-references, and Hebrew/Greek lexicon entries.",
            defaultEnabled = true,
        ),
        DonkeyContextScope(
            id = WordDonkeyScopes.PROGRESS,
            label = "Reading streak & coverage",
            description = "Include your reading streak and Bible coverage summary.",
            defaultEnabled = true,
        ),
        DonkeyContextScope(
            id = WordDonkeyScopes.NOTES,
            label = "Personal notes & wiki",
            description = "Allow searching your personal notes when answering questions.",
            defaultEnabled = false,
        ),
        DonkeyContextScope(
            id = WordDonkeyScopes.PRAYER,
            label = "Prayer list actions",
            description = "Allow proposing new prayer requests (always asks before saving).",
            defaultEnabled = false,
        ),
    )
}
