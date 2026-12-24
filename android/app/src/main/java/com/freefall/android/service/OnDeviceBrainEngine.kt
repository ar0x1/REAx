package com.freefall.android.service

import com.freefall.android.data.BrainEngineMode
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
 * Fully offline on-device Freefall brain:
 * 1. Inspects the live screen via [VisionAutomationCoordinator] (Accessibility + ML Kit OCR
 *    Latin/Devanagari + optional LiteRT `.tflite` UI detector, strictly password-masked).
 * 2. Replays saved routines strictly by live role + label (never stale coordinates).
 * 3. Sends compact structured `ScreenContext` (never raw screenshots!) to FunctionGemma 270M.
 * 4. Always falls back cleanly to the instant zero-download [OnDevicePlanner] over fused elements.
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

            // Native in-process FunctionGemma 270M / LiteRT-LM inference (no raw screenshots sent!).
            val llmLines = if (settings.engineMode == BrainEngineMode.NATIVE_LLM &&
                runtime.nativeLlm.status.value == NativeModelStatus.READY
            ) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.THINKING, "Planning: $stepText")
                runtime.setStatusLabel("Thinking (native)…")
                runtime.nativeLlm.planCommandsFromVision(
                    request = stepText,
                    mode = mode,
                    screenContext = context,
                )
            } else {
                null
            }

            val plan = if (llmLines != null) {
                runtime.eventLog.add(
                    FeedKind.SYSTEM,
                    "Planned by native model",
                    "${llmLines.size} cmd(s) • ${context.elements.size} fused el (${snapshot.latencyMs}ms)",
                )
                OnDevicePlanner.PlanResult(
                    lines = llmLines,
                    summary = "Native model step ${idx + 1}",
                    needsRescanAfter = true,
                )
            } else {
                if (settings.engineMode == BrainEngineMode.NATIVE_LLM &&
                    runtime.nativeLlm.status.value != NativeModelStatus.READY
                ) {
                    runtime.eventLog.add(FeedKind.SYSTEM, "No native model loaded", "Using instant offline rules.")
                }
                val fusedAx = ScreenContextBuilder.toAXElements(context)
                val basePlan = OnDevicePlanner.planStep(
                    request = stepText,
                    mode = mode,
                    elements = fusedAx,
                    installedApps = apps,
                    frameWidth = context.screen.width,
                    frameHeight = context.screen.height,
                    targetPackage = snapshot.activePackage ?: settings.targetPackage,
                )
                // Rewrite synthetic IDs (>=1000, OCR/visual-only elements) to safe center-coordinate clicks.
                val rewrittenLines = rewriteSyntheticElementCommands(basePlan.lines, fusedAx)
                basePlan.copy(lines = rewrittenLines)
            }

            val cmds = plan.lines.mapIndexed { cIdx, line ->
                WireCommand(cmdId = "local-${idx + 1}-${cIdx + 1}", line = line)
            }
            if (cmds.isNotEmpty()) {
                runtime.setAgentState(com.freefall.android.data.AgentVisualState.EXECUTING, "Executing: $stepText")
                val results = runtime.sessionClient.executeCommands(cmds)
                val hadError = results.any { !it.ok }
                if (hadError) {
                    runtime.setAgentState(
                        com.freefall.android.data.AgentVisualState.FAILED,
                        results.firstOrNull { !it.ok }?.error ?: "Action failed",
                    )
                }
            }

            if (plan.suggestedRoutine != null && settings.captureMode == "app" && mode != SessionMode.DRY_RUN && mode != SessionMode.GUIDE) {
                runtime.routinesStore.offerCandidate(plan.suggestedRoutine)
            }

            if (plan.needsRescanAfter && idx < steps.lastIndex) {
                delay(700L)
            }
        }

        if (!runtime.emergencyStopped.value) {
            runtime.setAgentState(com.freefall.android.data.AgentVisualState.COMPLETED, "Completed: $trimmed")
            runtime.setStatusLabel("Offline ready")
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
