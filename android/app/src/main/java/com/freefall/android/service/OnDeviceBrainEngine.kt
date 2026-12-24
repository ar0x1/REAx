package com.freefall.android.service

import com.freefall.android.data.FeedKind
import com.freefall.android.data.FreefallRuntime
import com.freefall.android.protocol.OnDevicePlanner
import com.freefall.android.protocol.SessionMode
import com.freefall.android.protocol.WireCommand
import com.freefall.android.vision.ScreenCaptureState
import com.freefall.android.vision.ScreenContextBuilder
import com.freefall.android.vision.VisionSnapshot
import kotlinx.coroutines.delay

/**
 * Fully offline on-device ARQ0N brain with clean separation of concerns:
 * 1. Inspects the live screen via [VisionAutomationCoordinator] (Accessibility + ML Kit OCR
 *    Latin/Devanagari + LiteRT `.tflite` UI detector, strictly password-masked).
 * 2. Replays saved routines strictly by live role + label (never stale coordinates).
 * 3. Action / tool-calling engine: **Needle 3** (35 MB `.cact`) handles ALL phone actions.
 * 4. Conversation engine: **Qwen3-0.6B Q4_K_M** (397 MB `.gguf`, non-thinking mode, 2K–4K ctx)
 *    handles normal chat, Q&A, Hinglish/English replies, and screen explanations.
 * Raw screenshots are NEVER sent to either model.
 */
class OnDeviceBrainEngine(private val runtime: FreefallRuntime) {

    private companion object {
        // Crystal-clear direct commands bypass Qwen3 pre-routing and go straight to Needle 3 (~2s faster).
        val CLEAR_DIRECT_ACTION = Regex(
            """^(open|launch|start|scroll|swipe|go\s+back|back|home|go\s+home|recents|recent\s+apps|notifications|tap|click|press|hit|type|enter|write|toggle|turn\s+on|turn\s+off|enable|disable)\b""",
            RegexOption.IGNORE_CASE,
        )
        // Global commands that never need expensive OCR + YOLOv8 screen capture.
        val NO_SCAN_ACTION = Regex(
            """^(open|launch|start|scroll|swipe|go\s+back|back|home|go\s+home|recents|recent\s+apps|notifications)\b""",
            RegexOption.IGNORE_CASE,
        )
        // Conversational cues indicating the user is asking ABOUT what is currently on screen.
        val SCREEN_REFERENCE_CUE = Regex(
            """\b(screen|this|here|above|below|button|icon|text|page|app|chat|message|read|explain\s+this|what's\s+on|whats\s+on|ye\s+kya|kya\s+likha|dikhao|padho|yahan|ispe|iss\s+page)\b""",
            RegexOption.IGNORE_CASE,
        )
        // Strong conversational/question cues -> skip screen scan & go straight to Qwen3 chat.
        val PURE_CHAT_PREFIX = Regex(
            """^(hi|hello|hey|yo|namaste|salam|good\s+(morning|afternoon|evening)|how\s+are|who\s+are|who\s+is|what\s+is|what's|why\s+|tell\s+me\s+a\s+joke|thanks|thank\s+you|bye|ok|okay|kaise\s+ho|kya\s+haal)\b""",
            RegexOption.IGNORE_CASE,
        )
    }

    private fun isClearDirectAction(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.endsWith("?")) return false
        return CLEAR_DIRECT_ACTION.containsMatchIn(t)
    }

    private fun needsScreenScan(text: String, isAction: Boolean): Boolean {
        val t = text.trim()
        if (isAction) {
            // Opening an app, scrolling, or pressing Back/Home needs zero OCR/YOLO latency.
            return !NO_SCAN_ACTION.containsMatchIn(t)
        }
        if (PURE_CHAT_PREFIX.containsMatchIn(t) && !SCREEN_REFERENCE_CUE.containsMatchIn(t)) {
            return false
        }
        return SCREEN_REFERENCE_CUE.containsMatchIn(t)
    }

    private fun formatFastSuccessReply(lines: List<String>, fallbackAction: String): String {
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
        }.ifBlank { "Done: $fallbackAction" }
    }

    private fun emptyScreenContext(): com.freefall.android.vision.ScreenContext {
        val dm = runtime.displayMetrics()
        return com.freefall.android.vision.ScreenContext(
            screen = com.freefall.android.vision.ScreenDimensions(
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

        runtime.setAgentState(com.freefall.android.data.AgentVisualState.PROCESSING, "Scanning screen…")
        runtime.setStatusLabel("Scanning screen…")

        // Saved routine execution ("run <name>")
        val lower = trimmed.lowercase()
        if (routineOnly || lower.startsWith("run ")) {
            val routineName = if (lower.startsWith("run ")) trimmed.substring(4).trim() else trimmed
            val handled = runSavedRoutine(routineName, mode)
            if (handled || routineOnly) return
        }

        val apps = runtime.loadLaunchableApps().map {
            OnDevicePlanner.AppCandidate(it.packageName, it.label)
        }

        val steps = OnDevicePlanner.splitSteps(trimmed)
        for ((idx, stepText) in steps.withIndex()) {
            if (runtime.emergencyStopped.value) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.FAILED, "Stopped by user")
                runtime.setStatusLabel("STOPPED")
                return
            }

            val directAction = isClearDirectAction(stepText)
            val scanNow = needsScreenScan(stepText, directAction)
            val context = if (scanNow) {
                val snapshot = scanUnifiedScreen()
                runtime.setLastPasswordBounds(snapshot.passwordBounds)
                runtime.setLastFrameSize(snapshot.context.screen.width, snapshot.context.screen.height)
                runtime.updateCaptureState(snapshot.captureState, snapshot.captureReason)

                when (snapshot.captureState) {
                    ScreenCaptureState.SECURE_OR_UNAVAILABLE -> {
                        runtime.eventLog.add(
                            FeedKind.SAFETY,
                            "Visual capture unavailable (protected or blank screen)",
                            "Reason: ${snapshot.captureReason.ifBlank { "unavailable" }}. Switched to Accessibility-only mode; complete any manual action, then tap Resume.",
                        )
                        runtime.markPausedForSecureScreen(
                            resumeCommand = if (snapshot.context.elements.isEmpty()) stepText else null,
                            reason = snapshot.captureReason,
                        )
                        if (snapshot.context.elements.isEmpty()) {
                            return
                        }
                    }
                    ScreenCaptureState.CONSENT_REQUIRED -> {
                        runtime.eventLog.add(
                            FeedKind.SYSTEM,
                            "Screen capture permission needed (Android 8–10)",
                            "Tap Share Screen once to enable OCR + UI detection via MediaProjection. Continuing with Accessibility-only for now.",
                        )
                    }
                    ScreenCaptureState.PRIVACY_SHIELD -> {
                        runtime.eventLog.add(
                            FeedKind.SAFETY,
                            "Privacy shield active",
                            "Screenshot skipped for protected/off-target app. Continuing safely.",
                        )
                    }
                    else -> Unit
                }
                snapshot.context
            } else {
                emptyScreenContext()
            }

            // LOW-LATENCY PIPELINE (full chatbot + instant actions):
            // - Clear direct actions ("open WhatsApp", "scroll down", "tap Send") skip Qwen3 pre/post
            //   calls and unnecessary OCR/YOLO -> ~2–3s faster! Action is still recorded in Qwen3 memory.
            // - Chat, questions, Hinglish, and ambiguous requests go through Qwen3-0.6B (The Brain).
            val needleReady = runtime.needleEngine.status.value == NativeModelStatus.READY
            val qwenReady = runtime.qwenChat.status.value == NativeModelStatus.READY

            if (!needleReady && !qwenReady) {
                val msg = "Download Needle 3 and Qwen3-0.6B in Settings → AI Models"
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.FAILED, msg)
                runtime.setStatusLabel("Download AI model")
                runtime.eventLog.add(
                    FeedKind.ERROR,
                    "No AI model ready",
                    "Open Settings → AI Models and tap Download.",
                )
                runtime.voiceManager.speakOffline("Please download the AI models in Settings first.")
                return
            }

            // 1. QWEN 0.6B (THE BRAIN) — runs for chat, Hinglish, questions, & non-obvious commands.
            //    Skipped on crystal-clear direct actions to keep latency ultra-low.
            var actionInstruction = stepText
            var usedFastPath = directAction && needleReady
            var activeContext = context

            if (!usedFastPath && qwenReady) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.THINKING, "Thinking…")
                runtime.setStatusLabel("Thinking…")
                when (val route = runtime.qwenChat.planTurn(stepText, activeContext)) {
                    is QwenRoute.Chat -> {
                        runtime.eventLog.add(FeedKind.AGENT, route.reply)
                        runtime.setAgentState(com.freefall.android.data.AgentVisualState.COMPLETED, route.reply)
                        runtime.setStatusLabel("Ready")
                        if (runtime.settingsStore.state.value.speakReplies) {
                            runtime.voiceManager.speakOffline(route.reply)
                        }
                        continue
                    }
                    is QwenRoute.Action -> {
                        actionInstruction = route.instruction
                        // If Qwen3 turned a Hinglish/indirect request into a screen action and we didn't scan yet, scan now!
                        if (!scanNow && needsScreenScan(actionInstruction, isAction = true)) {
                            val snap = scanUnifiedScreen()
                            runtime.setLastPasswordBounds(snap.passwordBounds)
                            runtime.setLastFrameSize(snap.context.screen.width, snap.context.screen.height)
                            runtime.updateCaptureState(snap.captureState, snap.captureReason)
                            activeContext = snap.context
                        }
                    }
                    null -> {
                        // Fall through to Needle 3 directly if Qwen3 returned nothing
                    }
                }
            }

            // 2. NEEDLE 3 (THE HANDS): turn clean action intent into grounded tool calls
            if (!needleReady) {
                val hint = "Needle 3 is needed to perform actions. Download it in Settings."
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.FAILED, hint)
                runtime.eventLog.add(FeedKind.ERROR, "Action model missing", hint)
                runtime.voiceManager.speakOffline(hint)
                return
            }

            runtime.setAgentState(com.freefall.android.data.AgentVisualState.THINKING, "Acting…")
            runtime.setStatusLabel("Acting…")

            var chosenLines: List<String>? = null
            var chosenSource = ""
            var suppressedFallback: List<String> = emptyList()

            val decision = runtime.needleEngine.planCommandsFromVision(
                request = actionInstruction,
                mode = mode,
                screenContext = activeContext,
            )
            val conf = decision?.confidence
            if (decision != null && decision.lines.isNotEmpty() &&
                (conf == null || conf >= Needle3Engine.LOW_CONFIDENCE_THRESHOLD)
            ) {
                chosenLines = decision.lines
                chosenSource = "Needle 3" + (conf?.let { " (${(it * 100).toInt()}%)" } ?: "")
            } else if (decision != null && decision.suppressedLines.isNotEmpty()) {
                suppressedFallback = decision.suppressedLines
            }

            // If fast-path didn't yield an action and Qwen3 is ready, seamlessly fall back to Qwen3 chat!
            if (chosenLines.isNullOrEmpty() && usedFastPath && qwenReady && suppressedFallback.isEmpty()) {
                val fallbackReply = runtime.qwenChat.chat(stepText, activeContext, maxNewTokens = 140)
                if (!fallbackReply.isNullOrBlank()) {
                    runtime.eventLog.add(FeedKind.AGENT, fallbackReply)
                    runtime.setAgentState(com.freefall.android.data.AgentVisualState.COMPLETED, fallbackReply)
                    runtime.setStatusLabel("Ready")
                    if (runtime.settingsStore.state.value.speakReplies) {
                        runtime.voiceManager.speakOffline(fallbackReply)
                    }
                    continue
                }
            }

            if (chosenLines.isNullOrEmpty()) {
                val detail = if (suppressedFallback.isNotEmpty()) {
                    "Action withheld (low confidence)"
                } else {
                    "No matching UI action found"
                }
                val response = if (qwenReady) {
                    runtime.qwenChat.summarizeResult(stepText, actionInstruction, false, detail)
                } else {
                    null
                } ?: "$detail — try rephrasing."
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.FAILED, response)
                runtime.eventLog.add(FeedKind.ERROR, response, detail)
                if (runtime.settingsStore.state.value.speakReplies) {
                    runtime.voiceManager.speakOffline(response)
                }
                return
            }

            // 3. SAFETY GATE + ANDROID EXECUTOR
            val plan = OnDevicePlanner.PlanResult(
                lines = chosenLines,
                summary = "$chosenSource step ${idx + 1}",
                needsRescanAfter = true,
            )

            val cmds = plan.lines.mapIndexed { cIdx, line ->
                WireCommand(cmdId = "local-${idx + 1}-${cIdx + 1}", line = line)
            }
            var stepOk = true
            var stepDetail = "Done"
            if (cmds.isNotEmpty()) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.EXECUTING, "Executing: $actionInstruction")
                val results = runtime.sessionClient.executeCommands(cmds)
                val firstErr = results.firstOrNull { !it.ok }
                if (firstErr != null) {
                    stepOk = false
                    stepDetail = firstErr.error ?: "Action failed"
                }
            }

            // 4. ACTION RESULT -> INSTANT REPLY ON OK, QWEN 0.6B REPLY ON ERROR (zero wasted latency!)
            val onlySaidText = plan.lines.all { it.trimStart().startsWith("say ", ignoreCase = true) }
            if (idx == steps.lastIndex && !onlySaidText) {
                if (stepOk) {
                    val fastReply = formatFastSuccessReply(plan.lines, actionInstruction)
                    if (qwenReady) {
                        runtime.qwenChat.recordTurn(stepText, fastReply)
                    }
                    runtime.eventLog.add(FeedKind.AGENT, fastReply)
                    runtime.setAgentState(com.freefall.android.data.AgentVisualState.COMPLETED, fastReply)
                    runtime.setStatusLabel("Ready")
                    if (runtime.settingsStore.state.value.speakReplies) {
                        runtime.voiceManager.speakOffline(fastReply)
                    }
                } else {
                    val errReply = if (qwenReady) {
                        runtime.qwenChat.summarizeResult(stepText, actionInstruction, false, stepDetail)
                    } else {
                        null
                    } ?: stepDetail
                    runtime.eventLog.add(FeedKind.ERROR, errReply, stepDetail)
                    runtime.setAgentState(com.freefall.android.data.AgentVisualState.FAILED, errReply)
                    runtime.setStatusLabel("Ready")
                    if (runtime.settingsStore.state.value.speakReplies) {
                        runtime.voiceManager.speakOffline(errReply)
                    }
                }
            } else if (!stepOk) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.FAILED, stepDetail)
            }

            if (plan.suggestedRoutine != null && settings.captureMode == "app" && mode != SessionMode.DRY_RUN && mode != SessionMode.GUIDE) {
                runtime.routinesStore.offerCandidate(plan.suggestedRoutine)
            }

            if (plan.needsRescanAfter && idx < steps.lastIndex) {
                delay(700L)
            }
        }

        if (!runtime.emergencyStopped.value && runtime.agentState.value != com.freefall.android.data.AgentVisualState.COMPLETED &&
            runtime.agentState.value != com.freefall.android.data.AgentVisualState.FAILED
        ) {
            runtime.setAgentState(com.freefall.android.data.AgentVisualState.COMPLETED, "Done: $trimmed")
            runtime.setStatusLabel("Ready")
        }
    }

    private fun rewriteSyntheticElementCommands(
        lines: List<String>,
        elements: List<com.freefall.android.protocol.AXElementInfo>,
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
            runtime.setStatusLabel("Offline ready")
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
