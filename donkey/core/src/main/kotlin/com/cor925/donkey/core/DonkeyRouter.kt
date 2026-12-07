package com.cor925.donkey.core

import kotlinx.serialization.json.JsonObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates Balaam's Donkey's 3-tier pipeline:
 * 1. Tier 1 — Built-in deterministic search & parser (+ local RAG context builder)
 * 2. Tier 2 — On-device AI (AICore/MediaPipe on Play; downloadable Gemma on FOSS)
 * 3. Tier 3 — Cloud API LLM (manual opt-in; requires explicit per-request permission unless Turbo mode is on)
 */
@Singleton
class DonkeyRouter @Inject constructor(
    private val profile: DonkeyAppProfile,
    private val localHandler: LocalIntentHandler,
    private val onDeviceEngine: OnDeviceEngine,
    private val cloudClient: CloudLlmClient,
    private val toolExecutor: DonkeyToolExecutor,
) {
    /**
     * Runs a query through Tier 1 -> Tier 2 -> (optional Tier 3).
     *
     * @param forceCloud skips Tier 1/2 resolution and goes directly to the cloud permission/Turbo gate.
     * @param cloudConsentGranted true when the user explicitly tapped "Send once" on a permission prompt.
     */
    suspend fun ask(
        query: String,
        settings: DonkeySettings,
        history: List<ChatHistoryTurn> = emptyList(),
        contextHint: String? = null,
        forceCloud: Boolean = false,
        cloudConsentGranted: Boolean = false,
    ): DonkeyTurnResult {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            return DonkeyTurnResult.Error("Ask a question, verse reference, or search phrase.")
        }

        val activeScopes = settings.resolvedScopes(profile.contextScopes)

        // Tier 1: Built-in search & parse (always runs first so even cloud queries get grounded local context).
        val localOutcome = localHandler.handle(trimmed, activeScopes, contextHint)

        if (localOutcome is LocalOutcome.Resolved && !forceCloud) {
            return DonkeyTurnResult.Answered(
                text = localOutcome.answer,
                source = DonkeySource.LOCAL_SEARCH,
                engineLabel = "Built-in Search",
                cards = localOutcome.cards,
                actions = localOutcome.actions,
                canEscalateToCloud = settings.isCloudReady,
                contextSummary = localOutcome.context.summary,
            )
        }

        val contextPacket = when (localOutcome) {
            is LocalOutcome.Resolved -> localOutcome.context
            is LocalOutcome.NeedsLlm -> localOutcome.context
        }
        val localCards = when (localOutcome) {
            is LocalOutcome.Resolved -> localOutcome.cards
            is LocalOutcome.NeedsLlm -> localOutcome.localCards
        }
        val systemAddendum = (localOutcome as? LocalOutcome.NeedsLlm)?.systemAddendum.orEmpty()

        // Tier 2: On-device AI (unless user explicitly requested cloud or turned on-device off).
        var escalationReason = "Requested cloud model"
        if (!forceCloud && settings.onDeviceEnabled) {
            val totalContextSize = contextPacket.formattedContext().length + trimmed.length
            if (totalContextSize > onDeviceEngine.maxContextChars) {
                escalationReason = "Context is larger than the on-device model's window."
            } else {
                val systemPrompt = buildSystemPrompt(systemAddendum, forOnDevice = true)
                when (val result = onDeviceEngine.generate(systemPrompt, trimmed, contextPacket, history)) {
                    is OnDeviceResult.Answered -> {
                        val cleaned = sanitizeOnDeviceReply(result.text)
                        if (cleaned != null) {
                            return DonkeyTurnResult.Answered(
                                text = cleaned,
                                source = DonkeySource.ON_DEVICE,
                                engineLabel = result.engineLabel,
                                cards = localCards,
                                canEscalateToCloud = settings.isCloudReady,
                                contextSummary = contextPacket.summary,
                            )
                        }
                        escalationReason = "On-device model recommended a larger model for this question."
                    }
                    is OnDeviceResult.Escalate -> {
                        escalationReason = result.reason
                    }
                }
            }
        } else if (!forceCloud && !settings.onDeviceEnabled) {
            escalationReason = "On-device AI is turned off."
        }

        // Tier 3: Cloud API LLM — must be manually enabled in Settings.
        val cloudConfig = settings.activeCloudConfig()
            ?: return DonkeyTurnResult.NeedsCloudSetup(
                reason = if (!settings.cloudEnabled) {
                    "$escalationReason Enable Cloud fallback in Settings → Balaam's Donkey to ask a cloud model."
                } else {
                    "$escalationReason Add an API key for ${settings.cloudProvider.label} in Settings → Balaam's Donkey."
                },
                localCards = localCards,
            )

        // Consent gate: require explicit permission unless Turbo mode is enabled.
        if (!settings.turboMode && !cloudConsentGranted) {
            return DonkeyTurnResult.AwaitingCloudPermission(
                provider = cloudConfig.provider,
                model = cloudConfig.model,
                contextSummary = contextPacket.summary.ifBlank { "Your question only" },
                escalationReason = escalationReason,
                localCards = localCards,
                pendingQuery = trimmed,
                pendingContext = contextPacket,
                systemAddendum = systemAddendum,
            )
        }

        return runCloudWithTools(
            config = cloudConfig,
            query = trimmed,
            context = contextPacket,
            systemAddendum = systemAddendum,
            history = history,
            activeScopes = activeScopes,
            localCards = localCards,
        )
    }

    /** Approves a pending [DonkeyTurnResult.AwaitingCloudPermission] handoff and sends it to the cloud provider. */
    suspend fun approveCloudHandoff(
        pending: DonkeyTurnResult.AwaitingCloudPermission,
        settings: DonkeySettings,
        history: List<ChatHistoryTurn> = emptyList(),
    ): DonkeyTurnResult {
        val cloudConfig = settings.activeCloudConfig()
            ?: return DonkeyTurnResult.NeedsCloudSetup(
                reason = "Cloud provider is no longer configured.",
                localCards = pending.localCards,
            )
        val activeScopes = settings.resolvedScopes(profile.contextScopes)
        return runCloudWithTools(
            config = cloudConfig,
            query = pending.pendingQuery,
            context = pending.pendingContext,
            systemAddendum = pending.systemAddendum,
            history = history,
            activeScopes = activeScopes,
            localCards = pending.localCards,
        )
    }

    /** Executes a user-confirmed write action (e.g. Save Note, Add Prayer, Memorize). */
    suspend fun executeConfirmedAction(action: DonkeyProposedAction): Result<String> =
        runCatching { toolExecutor.execute(action.toolName, action.args) }

    private suspend fun runCloudWithTools(
        config: CloudRequestConfig,
        query: String,
        context: DonkeyContextPacket,
        systemAddendum: String,
        history: List<ChatHistoryTurn>,
        activeScopes: Set<String>,
        localCards: List<DonkeyCard>,
    ): DonkeyTurnResult {
        val tools = toolExecutor.availableTools(activeScopes)
        val toolsByName = tools.associateBy { it.name }
        val userPrompt = buildString {
            if (!context.isEmpty) {
                append("Local context from ${profile.appName}:\n")
                append(context.formattedContext())
                append("\n\nUser request:\n")
            }
            append(query)
        }

        val session = cloudClient.newSession(
            config = config,
            systemPrompt = buildSystemPrompt(systemAddendum, forOnDevice = false),
            history = history,
            userPrompt = userPrompt,
            tools = tools,
        )

        val proposedActions = mutableListOf<DonkeyProposedAction>()
        val usedCrossApp = linkedSetOf<String>()
        var pendingResults = emptyList<DonkeyToolResult>()

        return try {
            for (round in 0 until MAX_TOOL_ROUNDS) {
                val turn = session.next(pendingResults)
                if (turn.toolCalls.isEmpty()) {
                    val answer = turn.text.trim().ifEmpty { turn.notice ?: "Done." }
                    return DonkeyTurnResult.Answered(
                        text = answer,
                        source = DonkeySource.CLOUD,
                        engineLabel = "${config.provider.shortName} · ${config.model}",
                        cards = localCards,
                        actions = proposedActions,
                        canEscalateToCloud = false,
                        contextSummary = context.summary,
                        usedCrossAppTools = usedCrossApp.toList(),
                    )
                }

                pendingResults = turn.toolCalls.map { call ->
                    if (call.parseError != null) {
                        DonkeyToolResult(call.id, call.name, "Invalid JSON arguments: ${call.parseError}", isError = true)
                    } else {
                        val spec = toolsByName[call.name]
                        if (spec == null) {
                            DonkeyToolResult(call.id, call.name, "Unknown tool: ${call.name}", isError = true)
                        } else if (spec.requiresConfirmation) {
                            proposedActions += DonkeyProposedAction(
                                id = call.id,
                                label = spec.description.substringBefore('.').take(48),
                                description = formatActionDescription(call.name, call.args),
                                toolName = call.name,
                                args = call.args,
                            )
                            DonkeyToolResult(
                                call.id,
                                call.name,
                                "Queued for user confirmation. Tell the user they can tap the button below to confirm.",
                            )
                        } else {
                            spec.sourceApp?.let { usedCrossApp += it }
                            runCatching { toolExecutor.execute(call.name, call.args) }.fold(
                                onSuccess = { DonkeyToolResult(call.id, call.name, it) },
                                onFailure = { DonkeyToolResult(call.id, call.name, "Tool error: ${it.message}", isError = true) },
                            )
                        }
                    }
                }
            }
            DonkeyTurnResult.Error("Reached tool-call limit before completing an answer.", localCards)
        } catch (e: DonkeyException) {
            DonkeyTurnResult.Error(e.message ?: "Cloud request failed.", localCards)
        } catch (e: Exception) {
            DonkeyTurnResult.Error("Cloud request failed: ${e.message ?: e::class.simpleName}", localCards)
        }
    }

    private fun buildSystemPrompt(addendum: String, forOnDevice: Boolean): String = buildString {
        append(profile.systemPrompt.trim())
        if (forOnDevice) {
            append("\n\nAnswer directly in plain prose. Only if you truly cannot answer at all, reply with the single word: ")
            append(ESCALATE_SENTINEL)
        }
        if (addendum.isNotBlank()) {
            append("\n\n")
            append(addendum.trim())
        }
    }

    private fun formatActionDescription(toolName: String, args: JsonObject): String {
        val summary = args.entries.take(3).joinToString(", ") { (k, v) -> "$k: ${v.toString().trim('"').take(40)}" }
        return if (summary.isNotEmpty()) "$toolName ($summary)" else toolName
    }

    companion object {
        const val ESCALATE_SENTINEL = "ESCALATE"
        private const val MAX_TOOL_ROUNDS = 6

        /**
         * Cleans up small on-device model output:
         * - Returns null (triggering escalation) ONLY if the model emitted an escalation token with no answer.
         * - Strips malformed wrappers like `[[ESCALATE\nActual answer.]]` and converts escaped `\n` to real newlines.
         */
        internal fun sanitizeOnDeviceReply(raw: String): String? {
            var text = raw.replace("\\n", "\n").trim()
            if (text.isEmpty()) return null

            val normalized = text.trim('[', ']', ' ', '\n', '\r', '.', ':')
            if (normalized.equals("ESCALATE", ignoreCase = true)) return null

            val leadingEscalate = Regex("^\\[*\\s*ESCALATE\\]*\\s*[:\\-]?\\s*", RegexOption.IGNORE_CASE)
            if (leadingEscalate.containsMatchIn(text)) {
                val hadOpeningBrackets = text.startsWith("[")
                text = text.replaceFirst(leadingEscalate, "").trim()
                if (hadOpeningBrackets) {
                    text = text.trimEnd(']').trim()
                }
            }
            return text.takeIf { it.isNotBlank() }
        }
    }
}
