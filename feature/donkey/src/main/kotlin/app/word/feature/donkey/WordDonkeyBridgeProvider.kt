package app.word.feature.donkey

import app.word.core.data.BibleRepository
import app.word.core.data.HabitRepository
import app.word.core.model.VerseId
import com.cor925.donkey.bridge.BridgeCapabilitiesResponse
import com.cor925.donkey.bridge.DonkeyBridgeHost
import com.cor925.donkey.bridge.DonkeyBridgeProvider
import com.cor925.donkey.core.DonkeySettingsRepository
import com.cor925.donkey.core.DonkeyToolSpec
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Word's cross-app bridge host: exposes read-only reading progress and BSB lookup summaries to sibling
 * Cor925 apps (Salt, Coins, Gauntlet) ONLY when the user turns on "Share summaries with other Cor925 apps".
 */
@Singleton
class WordDonkeyBridgeHost @Inject constructor(
    private val settingsRepo: DonkeySettingsRepository,
    private val habitRepo: HabitRepository,
    private val bible: BibleRepository,
) : DonkeyBridgeHost {

    override suspend fun capabilities(): BridgeCapabilitiesResponse {
        val enabled = settingsRepo.settings.first().bridgeSharingEnabled
        if (!enabled) {
            return BridgeCapabilitiesResponse(appId = "word", displayName = "Word", enabled = false)
        }
        return BridgeCapabilitiesResponse(
            appId = "word",
            displayName = "Word",
            enabled = true,
            tools = listOf(
                DonkeyToolSpec(
                    name = "reading_summary",
                    description = "Get the user's Bible reading streak and overall coverage from Word.",
                    schema = buildJsonObject { put("type", JsonPrimitive("object")) },
                ),
                DonkeyToolSpec(
                    name = "get_passage",
                    description = "Fetch a BSB Bible passage by reference (e.g. 'Psalm 23:1-3').",
                    schema = buildJsonObject {
                        put("type", JsonPrimitive("object"))
                        put("properties", buildJsonObject {
                            put("reference", buildJsonObject { put("type", JsonPrimitive("string")) })
                        })
                    },
                ),
            ),
        )
    }

    override suspend fun execute(toolName: String, args: JsonObject): Result<String> = runCatching {
        val enabled = settingsRepo.settings.first().bridgeSharingEnabled
        check(enabled) { "Cross-app sharing is turned off in Word's Balaam's Donkey settings." }
        when (toolName) {
            "reading_summary" -> {
                val stats = habitRepo.snapshot()
                buildJsonObject {
                    put("current_streak_days", JsonPrimitive(stats.streak.current))
                    put("longest_streak_days", JsonPrimitive(stats.streak.longest))
                    put("chapters_completed", JsonPrimitive(stats.coverage.whole.any))
                    put("chapters_total", JsonPrimitive(stats.coverage.whole.chapters))
                }.toString()
            }
            "get_passage" -> {
                val refStr = args["reference"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val ref = bible.referenceParser().parse(refStr) ?: error("Invalid reference: $refStr")
                val start = VerseId.of(ref.book, ref.chapter, ref.verseStart ?: 1)
                val end = VerseId.of(ref.book, ref.chapter, ref.verseEnd ?: ref.verseStart ?: 1)
                val snippet = bible.snippet(start, end)
                buildJsonObject {
                    put("reference", JsonPrimitive(snippet.label))
                    put("text", JsonPrimitive(snippet.text))
                }.toString()
            }
            else -> error("Unknown Word bridge tool: $toolName")
        }
    }
}

/** ContentProvider registered in AndroidManifest under `${applicationId}.donkey`. */
class WordDonkeyBridgeProvider : DonkeyBridgeProvider() {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface BridgeEntryPoint {
        fun bridgeHost(): WordDonkeyBridgeHost
    }

    override fun bridgeHandler(): DonkeyBridgeHost? {
        val appContext = context?.applicationContext ?: return null
        return runCatching {
            EntryPointAccessors.fromApplication(appContext, BridgeEntryPoint::class.java).bridgeHost()
        }.getOrNull()
    }
}
