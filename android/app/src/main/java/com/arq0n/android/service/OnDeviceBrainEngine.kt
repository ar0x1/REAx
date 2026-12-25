package com.arq0n.android.service

import com.arq0n.android.data.AgentVisualState
import com.arq0n.android.data.Arq0nRuntime
import com.arq0n.android.data.FeedKind
import com.arq0n.android.protocol.OnDevicePlanner
import com.arq0n.android.protocol.SessionMode
import com.arq0n.android.protocol.WireCommand
import com.arq0n.android.vision.ScreenCaptureState
import com.arq0n.android.vision.ScreenContext
import com.arq0n.android.vision.ScreenContextBuilder
import com.arq0n.android.vision.ScreenDimensions
import com.arq0n.android.vision.VisionSnapshot
import kotlinx.coroutines.delay

/**
 * Fully offline 3-layer ARQ0N brain supporting raw English, broken English, Hinglish & Hindi:
 *
 * Layer 1 — [HinglishIntentEngine] (~1–5 ms, zero LLM wait):
 *   Cached installed app list + aliases + Levenshtein fuzzy match + Hindi/Hinglish/Devanagari
 *   verbs for open-app, navigation (back/home/recents/notifications), and scroll/swipe.
 *
 * Layer 2 — [Needle3Engine] (35 MB `.cact`, grounded tool calling):
 *   Handles on-screen tap, type, toggle, highlight actions over AX + ML Kit OCR + YOLOv8.
 *   Never masks action failures behind a fake green "Done" chat reply.
 *
 * Layer 3 — [QwenChatEngine] (397 MB `.gguf`, non-thinking mode):
 *   Handles normal conversation, questions, screen explanations, and complex indirect Hinglish
 *   (translating indirect action requests back into Layer 1 / Layer 2).
 *
 * Raw screenshots are NEVER sent to either AI model.
 */
class OnDeviceBrainEngine(private val runtime: Arq0nRuntime) {

    private companion object {
        const val APP_CACHE_TTL_MS = 60_000L

        val SCREEN_REFERENCE_CUE = Regex(
            """\b(screen|this|here|above|below|button|icon|text|page|read|explain\s+this|what's\s+on|whats\s+on|ye\s+kya|kya\s+likha|dikhao|padho|yahan|ispe|iss\s+page)\b""",
            RegexOption.IGNORE_CASE,
        )
        val PURE_CHAT_PREFIX = Regex(
            """^(hi|hello|hey|yo|namaste|salam|good\s+(morning|afternoon|evening)|how\s+are|who\s+are|who\s+is|what\s+is|what's|why\s+|tell\s+me|story|joke|thanks|thank\s+you|bye|ok|okay|kaise\s+ho|kya\s+haal)\b""",
            RegexOption.IGNORE_CASE,
        )
    }

    @Volatile
    private var cachedApps: List<HinglishIntentEngine.AppEntry> = emptyList()

    @Volatile
    private var cachedAppsAtMs: Long = 0L

    private fun getCachedApps(): List<HinglishIntentEngine.AppEntry> {
        val now = System.currentTimeMillis()
        if (cachedApps.isEmpty() || now - cachedAppsAtMs > APP_CACHE_TTL_MS) {
            cachedApps = runtime.loadLaunchableApps()
                .map { HinglishIntentEngine.AppEntry(it.packageName, it.label) }
            cachedAppsAtMs = now
        }
        return cachedApps
    }

    private fun needsScreenScanForChat(text: String): Boolean {
        val t = text.trim()
        if (PURE_CHAT_PREFIX.containsMatchIn(t) && !SCREEN_REFERENCE_CUE.containsMatchIn(t)) {
            return false
        }
        return SCREEN_REFERENCE_CUE.containsMatchIn(t)
    }

    private fun emptyScreenContext(): ScreenContext {
        val dm = runtime.displayMetrics()
        return ScreenContext(
            screen = ScreenDimensions(
                width = dm.first.toInt().coerceAtLeast(1),
                height = dm.second.toInt().coerceAtLeast(1),
            ),
            elements = emptyList(),
        )
    }

    suspend fun handleInput(input: String, mode: SessionMode, routineOnly: Boolean) {
        val settings = runtime.settingsStore.state.value
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return

        // Saved routine execution ("run <name>")
        val lower = trimmed.lowercase()
        if (routineOnly || lower.startsWith("run ")) {
            val routineName = if (lower.startsWith("run ")) trimmed.substring(4).trim() else trimmed
            val handled = runSavedRoutine(routineName, mode)
            if (handled || routineOnly) return
        }

        val dm = runtime.displayMetrics()
        val frameW = dm.first.toInt().coerceAtLeast(1)
        val frameH = dm.second.toInt().coerceAtLeast(1)
        val steps = OnDevicePlanner.splitSteps(trimmed)

        for ((idx, stepText) in steps.withIndex()) {
            if (runtime.emergencyStopped.value) {
                runtime.setAgentState(AgentVisualState.FAILED, "Stopped by user")
                runtime.setStatusLabel("STOPPED")
                return
            }

            // ---------------------------------------------------------------
            // LAYER 1: Instant Fuzzy Hindi/Hinglish/English Direct Matcher (~1–5 ms)
            // Zero LLM wait, zero hallucination, works even while models download!
            // ---------------------------------------------------------------
            val directMatch = HinglishIntentEngine.matchDirectAction(stepText, getCachedApps(), frameW, frameH)
            if (directMatch != null) {
                val ok = executeLines(
                    lines = directMatch.commandLines,
                    stepIndex = idx,
                    displayLabel = stepText,
                    successReply = directMatch.spokenReply,
                    sourceLabel = "Direct",
                    userInput = stepText,
                )
                if (!ok) return
                if (idx < steps.lastIndex) {
                    val waitMs = if (directMatch.matchedVerb.startsWith("open_app")) 850L else 450L
                    delay(waitMs)
                }
                continue
            }

            val needleReady = runtime.needleEngine.status.value == NativeModelStatus.READY
            val qwenReady = runtime.qwenChat.status.value == NativeModelStatus.READY

            if (!needleReady && !qwenReady) {
                val msg = "Download Needle 3 and Qwen3-0.6B in Settings → AI Models"
                runtime.setAgentState(AgentVisualState.FAILED, msg)
                runtime.setStatusLabel("Download AI model")
                runtime.eventLog.add(FeedKind.ERROR, "No AI model ready", "Open Settings → AI Models and tap Download.")
                runtime.voiceManager.speakOffline("Please download the AI models in Settings first.")
                return
            }

            val looksLikeScreenAction = HinglishIntentEngine.looksLikeOnScreenAction(stepText)
            var actionInstruction = stepText
            var activeContext: ScreenContext? = null

            // ---------------------------------------------------------------
            // LAYER 3 (PRE-ROUTE): Qwen3-0.6B for chat, questions, & unclear Hinglish
            // Skipped when user gave an obvious on-screen action ("tap send", "hi likho").
            // ---------------------------------------------------------------
            if (!looksLikeScreenAction && qwenReady) {
                val scanForChat = needsScreenScanForChat(stepText)
                activeContext = if (scanForChat) scanAndReportScreen(stepText) else emptyScreenContext()
                if (activeContext == null) return

                runtime.setAgentState(AgentVisualState.THINKING, "Thinking…")
                runtime.setStatusLabel("Thinking…")
                when (val route = runtime.qwenChat.planTurn(stepText, activeContext)) {
                    is QwenRoute.Chat -> {
                        runtime.eventLog.add(FeedKind.AGENT, route.reply)
                        runtime.setAgentState(AgentVisualState.COMPLETED, route.reply)
                        runtime.setStatusLabel("Ready")
                        if (settings.speakReplies) runtime.voiceManager.speakOffline(route.reply)
                        continue
                    }
                    is QwenRoute.Action -> {
                        actionInstruction = route.instruction
                        // If Qwen3 translated indirect Hinglish into an open/nav/scroll command, run Layer 1 instantly!
                        val resolvedDirect = HinglishIntentEngine.matchDirectAction(
                            actionInstruction,
                            getCachedApps(),
                            frameW,
                            frameH,
                        )
                        if (resolvedDirect != null) {
                            val ok = executeLines(
                                lines = resolvedDirect.commandLines,
                                stepIndex = idx,
                                displayLabel = actionInstruction,
                                successReply = resolvedDirect.spokenReply,
                                sourceLabel = "Brain→Direct",
                                userInput = stepText,
                            )
                            if (!ok) return
                            if (idx < steps.lastIndex) {
                                val waitMs = if (resolvedDirect.matchedVerb.startsWith("open_app")) 850L else 450L
                                delay(waitMs)
                            }
                            continue
                        }
                    }
                    null -> Unit
                }
            }

            // ---------------------------------------------------------------
            // LAYER 2: Needle 3 Grounded On-Screen Action Caller
            // HONEST error reporting — never fakes a green "Done" with chatbot excuses!
            // ---------------------------------------------------------------
            if (!needleReady) {
                val hint = "Needle 3 is needed for screen actions. Download it in Settings."
                runtime.setAgentState(AgentVisualState.FAILED, hint)
                runtime.eventLog.add(FeedKind.ERROR, hint)
                if (settings.speakReplies) runtime.voiceManager.speakOffline(hint)
                return
            }

            runtime.setAgentState(AgentVisualState.PROCESSING, "Scanning screen…")
            val screenCtx = scanAndReportScreen(stepText) ?: return
            runtime.setAgentState(AgentVisualState.THINKING, "Acting…")
            runtime.setStatusLabel("Acting…")

            val decision = runtime.needleEngine.planCommandsFromVision(
                request = actionInstruction,
                mode = mode,
                screenContext = screenCtx,
            )
            val conf = decision?.confidence
            val chosenLines = if (decision != null && decision.lines.isNotEmpty() &&
                (conf == null || conf >= Needle3Engine.LOW_CONFIDENCE_THRESHOLD)
            ) {
                decision.lines
            } else {
                emptyList()
            }

            if (chosenLines.isEmpty()) {
                val detail = when {
                    decision == null -> "Needle 3 returned no valid tool call"
                    decision.suppressedLines.isNotEmpty() -> "Low confidence — try being a bit more specific"
                    else -> "No matching button or action found on screen"
                }
                runtime.setAgentState(AgentVisualState.FAILED, detail)
                runtime.setStatusLabel("Failed")
                runtime.eventLog.add(FeedKind.ERROR, detail, "Command: $actionInstruction")
                if (settings.speakReplies) runtime.voiceManager.speakOffline("Could not do that. Please try again.")
                return
            }

            val sourceLabel = "Needle 3" + (conf?.let { " (${(it * 100).toInt()}%)" } ?: "")
            val ok = executeLines(
                lines = chosenLines,
                stepIndex = idx,
                displayLabel = actionInstruction,
                successReply = formatSuccessReply(chosenLines),
                sourceLabel = sourceLabel,
                userInput = stepText,
            )
            if (!ok) return

            if (idx < steps.lastIndex) delay(500L)
        }
    }

    private suspend fun executeLines(
        lines: List<String>,
        stepIndex: Int,
        displayLabel: String,
        successReply: String,
        sourceLabel: String,
        userInput: String,
    ): Boolean {
        val settings = runtime.settingsStore.state.value
        val cmds = lines.mapIndexed { cIdx, line ->
            WireCommand(cmdId = "local-${stepIndex + 1}-${cIdx + 1}", line = line)
        }
        runtime.setAgentState(AgentVisualState.EXECUTING, "Executing: $displayLabel")
        val results = runtime.sessionClient.executeCommands(cmds)
        val firstErr = results.firstOrNull { !it.ok }
        if (firstErr != null) {
            val rawErr = firstErr.error ?: "Action failed"
            val userMsg = when (rawErr) {
                "no_target_app" -> "App not found on this phone"
                "emergency_stop" -> "Stopped by user"
                else -> rawErr
            }
            runtime.setAgentState(AgentVisualState.FAILED, userMsg)
            runtime.setStatusLabel("Failed")
            runtime.eventLog.add(FeedKind.ERROR, userMsg, "$sourceLabel • ${lines.joinToString("; ")}")
            if (settings.speakReplies) runtime.voiceManager.speakOffline(userMsg)
            return false
        }

        val onlySaidText = lines.all { it.trimStart().startsWith("say ", ignoreCase = true) }
        if (!onlySaidText) {
            if (runtime.qwenChat.status.value == NativeModelStatus.READY) {
                runtime.qwenChat.recordTurn(userInput, successReply)
            }
            runtime.eventLog.add(FeedKind.AGENT, successReply, sourceLabel)
            runtime.setAgentState(AgentVisualState.COMPLETED, successReply)
            runtime.setStatusLabel("Ready")
            if (settings.speakReplies) runtime.voiceManager.speakOffline(successReply)
        }
        return true
    }

    private suspend fun scanAndReportScreen(stepText: String): ScreenContext? {
        val snapshot = scanUnifiedScreen()
        runtime.setLastPasswordBounds(snapshot.passwordBounds)
        runtime.setLastFrameSize(snapshot.context.screen.width, snapshot.context.screen.height)
        runtime.updateCaptureState(snapshot.captureState, snapshot.captureReason)

        when (snapshot.captureState) {
            ScreenCaptureState.SECURE_OR_UNAVAILABLE -> {
                runtime.eventLog.add(
                    FeedKind.SAFETY,
                    "Visual capture unavailable (protected or blank screen)",
                    "Reason: ${snapshot.captureReason.ifBlank { "unavailable" }}. Switched to Accessibility-only mode.",
                )
                runtime.markPausedForSecureScreen(
                    resumeCommand = if (snapshot.context.elements.isEmpty()) stepText else null,
                    reason = snapshot.captureReason,
                )
                if (snapshot.context.elements.isEmpty()) return null
            }
            ScreenCaptureState.CONSENT_REQUIRED -> {
                runtime.eventLog.add(
                    FeedKind.SYSTEM,
                    "Screen capture permission needed (Android 8–10)",
                    "Tap Share Screen once to enable OCR + UI detection. Continuing with Accessibility-only.",
                )
            }
            ScreenCaptureState.PRIVACY_SHIELD -> {
                runtime.eventLog.add(
                    FeedKind.SAFETY,
                    "Privacy shield active",
                    "Screenshot skipped for protected/off-target app.",
                )
            }
            else -> Unit
        }
        return snapshot.context
    }

    private fun formatSuccessReply(lines: List<String>): String {
        val first = lines.firstOrNull()?.trim().orEmpty()
        return when {
            first.startsWith("open ", ignoreCase = true) -> {
                val app = first.substringAfter(" ").trim().trim('"')
                if (app.isNotEmpty()) "Opened $app" else "Opened app"
            }
            first.equals("press back", ignoreCase = true) -> "Went back"
            first.equals("press home", ignoreCase = true) -> "Went home"
            first.equals("press recents", ignoreCase = true) -> "Opened recents"
            first.equals("press notifications", ignoreCase = true) -> "Opened notifications"
            first.startsWith("scroll ", ignoreCase = true) -> "Scrolled"
            first.startsWith("type ", ignoreCase = true) -> "Typed"
            first.startsWith("say ", ignoreCase = true) ->
                first.substringAfter(" ").trim().trim('"').ifEmpty { "Done" }
            else -> "Done"
        }
    }

    private fun rewriteSyntheticElementCommands(
        lines: List<String>,
        elements: List<com.arq0n.android.protocol.AXElementInfo>,
    ): List<String> {
        val pressRegex = Regex("""^press\s+#(\d+)$""", RegexOption.IGNORE_CASE)
        val byId = elements.associateBy { it.n }
        return lines.map { line ->
            val m = pressRegex.matchEntire(line.trim())
            if (m != null) {
                val id = m.groupValues[1].toIntOrNull()
                if (id != null && id >= 1000) {
                    val el = byId[id]
                    if (el != null) {
                        val cx = el.x + el.w / 2
                        val cy = el.y + el.h / 2
                        return@map "click $cx $cy"
                    }
                }
            }
            line
        }
    }

    private suspend fun runSavedRoutine(name: String, mode: SessionMode): Boolean {
        val routine = runtime.routinesStore.routines.value.firstOrNull {
            it.request.equals(name, ignoreCase = true) ||
                it.request.contains(name, ignoreCase = true)
        } ?: run {
            runtime.eventLog.add(FeedKind.ERROR, "Routine not found", name)
            runtime.setStatusLabel("Ready")
            return false
        }

        if (mode == SessionMode.GUIDE) {
            runtime.eventLog.add(FeedKind.SAFETY, "Guide mode never runs routines", routine.request)
            return true
        }

        val words = routine.request.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        runtime.eventLog.add(FeedKind.SYSTEM, "Running saved routine: ${routine.request}", "${routine.steps.size} steps")

        for ((idx, step) in routine.steps.withIndex()) {
            if (runtime.emergencyStopped.value) return true
            val snap = scanUnifiedScreen()
            runtime.setLastPasswordBounds(snap.passwordBounds)
            val fusedAx = ScreenContextBuilder.toAXElements(snap.context)
            val rawLine = OnDevicePlanner.resolveRoutineStep(step, words, fusedAx)
            if (rawLine == null) {
                runtime.eventLog.add(FeedKind.ERROR, "Routine step ${idx + 1} unresolved", "${step.action} ${step.label.orEmpty()}")
                runtime.setStatusLabel("Routine stopped")
                return true
            }
            val line = rewriteSyntheticElementCommands(listOf(rawLine), fusedAx).first()
            val results = runtime.sessionClient.executeCommands(
                listOf(WireCommand(cmdId = "routine-${idx + 1}", line = line))
            )
            if (results.any { !it.ok }) {
                runtime.eventLog.add(FeedKind.ERROR, "Routine stopped at step ${idx + 1}", results.firstOrNull { !it.ok }?.error.orEmpty())
                return true
            }
            delay(500L)
        }
        runtime.eventLog.add(FeedKind.AGENT, "Routine finished: ${routine.request}")
        runtime.setStatusLabel("Done")
        return true
    }

    private suspend fun scanUnifiedScreen(): VisionSnapshot {
        val settings = runtime.settingsStore.state.value
        val dm = runtime.displayMetrics()
        return runtime.visionCoordinator.inspectCurrentScreen(
            screenWidth = dm.first.toInt().coerceAtLeast(1),
            screenHeight = dm.second.toInt().coerceAtLeast(1),
            privateTargetPackage = if (settings.captureMode == "app") settings.targetPackage else null,
            hidePasswordManagers = settings.hidePasswordManagers,
            enableOcr = settings.visionOcrEnabled,
        )
    }
}
