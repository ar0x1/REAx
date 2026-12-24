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

            val snapshot = scanUnifiedScreen()
            val context = snapshot.context
            runtime.setLastPasswordBounds(snapshot.passwordBounds)
            runtime.setLastFrameSize(context.screen.width, context.screen.height)
            runtime.updateCaptureState(snapshot.captureState, snapshot.captureReason)

            when (snapshot.captureState) {
                ScreenCaptureState.SECURE_OR_UNAVAILABLE -> {
                    runtime.eventLog.add(
                        FeedKind.SAFETY,
                        "Visual capture unavailable (protected or blank screen)",
                        "Reason: ${snapshot.captureReason.ifBlank { "unavailable" }}. Switched to Accessibility-only mode; complete any manual action, then tap Resume.",
                    )
                    runtime.markPausedForSecureScreen(
                        resumeCommand = if (context.elements.isEmpty()) stepText else null,
                        reason = snapshot.captureReason,
                    )
                    if (context.elements.isEmpty()) {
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

            // EXACT Pipeline:
            // User Voice/Text -> Qwen3-0.6B (Brain) -> Needle 3 (Hands) -> SafetyGate -> Executor -> Action Result -> Qwen3-0.6B (Responds)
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

            // 1. QWEN 0.6B (THE BRAIN): understand request & decide Chat vs Action
            var actionInstruction = stepText
            if (qwenReady) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.THINKING, "Thinking…")
                runtime.setStatusLabel("Thinking…")
                when (val route = runtime.qwenChat.planTurn(stepText, context)) {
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
            runtime.setStatusLabel("Needle 3 acting…")

            var chosenLines: List<String>? = null
            var chosenSource = ""
            var suppressedFallback: List<String> = emptyList()

            val decision = runtime.needleEngine.planCommandsFromVision(
                request = actionInstruction,
                mode = mode,
                screenContext = context,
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

            // 4. ACTION RESULT -> QWEN 0.6B (RESPONDS TO USER)
            val onlySaidText = plan.lines.all { it.trimStart().startsWith("say ", ignoreCase = true) }
            if (idx == steps.lastIndex && qwenReady && !onlySaidText) {
                val spoken = runtime.qwenChat.summarizeResult(stepText, actionInstruction, stepOk, stepDetail)
                if (!spoken.isNullOrBlank()) {
                    runtime.eventLog.add(if (stepOk) FeedKind.AGENT else FeedKind.ERROR, spoken)
                    runtime.setAgentState(
                        if (stepOk) com.freefall.android.data.AgentVisualState.COMPLETED else com.freefall.android.data.AgentVisualState.FAILED,
                        spoken,
                    )
                    runtime.setStatusLabel("Ready")
                    if (runtime.settingsStore.state.value.speakReplies) {
                        runtime.voiceManager.speakOffline(spoken)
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
