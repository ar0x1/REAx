package com.arq0n.android.service

import android.content.Context
import android.content.Intent
import com.arq0n.android.data.ConnectionStatus
import com.arq0n.android.data.FeedKind
import com.arq0n.android.data.Arq0nRuntime
import com.arq0n.android.data.OverlayShape
import com.arq0n.android.protocol.AXElementInfo
import com.arq0n.android.protocol.AXElementsPayload
import com.arq0n.android.protocol.AXQuery
import com.arq0n.android.protocol.AXResult
import com.arq0n.android.protocol.BrainErrorPayload
import com.arq0n.android.protocol.CommandParser
import com.arq0n.android.protocol.CommandResult
import com.arq0n.android.protocol.CommandResultsPayload
import com.arq0n.android.protocol.CommandsPayload
import com.arq0n.android.protocol.ConfirmReply
import com.arq0n.android.protocol.ConfirmRequest
import com.arq0n.android.protocol.DrawEventPayload
import com.arq0n.android.protocol.Envelope
import com.arq0n.android.protocol.FrameMapper
import com.arq0n.android.protocol.FrameMeta
import com.arq0n.android.protocol.Arq0nProtocol
import com.arq0n.android.protocol.InputNack
import com.arq0n.android.protocol.InputTextAppend
import com.arq0n.android.protocol.LabelUpdated
import com.arq0n.android.protocol.LiveActivityPayload
import com.arq0n.android.protocol.LiveStatePayload
import com.arq0n.android.protocol.LiveTranscriptPayload
import com.arq0n.android.protocol.MediaFrameCodec
import com.arq0n.android.protocol.ParsedCommand
import com.arq0n.android.protocol.RoutinesSetPayload
import com.arq0n.android.protocol.SafetyGate
import com.arq0n.android.protocol.SayPayload
import com.arq0n.android.protocol.SessionCreate
import com.arq0n.android.protocol.SessionCreated
import com.arq0n.android.protocol.Size2D
import com.arq0n.android.protocol.TaskUpdated
import com.arq0n.android.protocol.WireCommand
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * WebSocket client speaking ARQ0N protocol v1 (`ws://<host>:8765/v1/session`).
 */
class Arq0nSessionClient(
    private val context: Context,
    private val runtime: Arq0nRuntime,
) {
    private val http = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    @Volatile
    private var sessionId: String = "pending"

    @Volatile
    private var sessionStartNano: Long = System.nanoTime()

    @Volatile
    private var brainAcceptsRoutines: Boolean = false

    private val tableSeq = AtomicInteger(1)

    fun sessionClockSeconds(): Double =
        (System.nanoTime() - sessionStartNano) / 1_000_000_000.0

    fun connect(url: String) {
        disconnect()
        sessionStartNano = System.nanoTime()
        sessionId = "pending"
        brainAcceptsRoutines = false
        runtime.setConnectionState(ConnectionStatus.CONNECTING, "Connecting…")
        runtime.setStatusLabel("Connecting…")

        val req = runCatching { Request.Builder().url(url).build() }.getOrElse {
            runtime.setConnectionState(ConnectionStatus.ERROR, "Invalid URL")
            runtime.eventLog.add(FeedKind.ERROR, "Invalid brain URL", url)
            return
        }

        webSocket = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                sendSessionCreate()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleTextEnvelope(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleBinaryFrame(bytes.toByteArray())
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                runtime.setConnectionState(ConnectionStatus.ERROR, t.message ?: "Connection failed")
                runtime.setStatusLabel("Offline")
                runtime.eventLog.add(FeedKind.ERROR, "Brain disconnected", t.message ?: "Check URL & adb reverse tcp:8765 tcp:8765")
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (runtime.connectionStatus.value == ConnectionStatus.CONNECTED) {
                    runtime.setConnectionState(ConnectionStatus.DISCONNECTED, "Closed ($code)")
                    runtime.setStatusLabel("Disconnected")
                }
            }
        })
    }

    fun reconnectWithCurrentSettings() {
        val url = runtime.settingsStore.state.value.brainUrl
        connect(url)
    }

    fun disconnect() {
        webSocket?.close(1000, "client closing")
        webSocket = null
    }

    private fun sendSessionCreate() {
        val settings = runtime.settingsStore.state.value
        val payload = SessionCreate(
            displays = listOf(runtime.currentDisplayInfo()),
            mode = settings.mode.wire,
            targetApp = if (settings.captureMode == "app") settings.targetPackage else null,
            driveConsent = settings.driveConsent,
            capture = settings.captureMode,
            confirmations = true,
            platform = Arq0nProtocol.WIRE_PLATFORM_FOR_ANDROID,
        )
        sendEnvelope("session.create", Arq0nProtocol.strictEncoder.encodeToJsonElement(payload).jsonObject)
    }

    fun sendInputText(text: String, routineOnly: Boolean = false, spoken: Boolean = false) {
        val payload = InputTextAppend(
            text = text,
            routineOnly = if (routineOnly) true else null,
            spoken = if (spoken) true else null,
        )
        sendEnvelope("input.text.append", Arq0nProtocol.json.encodeToJsonElement(payload).jsonObject)
    }

    fun sendAudioChunk(payload: ByteArray, seq: Long, ts: Double) {
        val bytes = MediaFrameCodec.encode(MediaFrameCodec.KIND_AUDIO_IN, ts, seq, payload)
        webSocket?.send(bytes.toByteString())
    }

    fun sendAudioEnd() {
        sendEnvelope("input.audio.end", JsonObject(emptyMap()))
    }

    fun sendFrame(meta: FrameMeta, jpegBytes: ByteArray, seq: Long, ts: Double) {
        val bytes = MediaFrameCodec.encode(MediaFrameCodec.KIND_SCREEN_FRAME, ts, seq, jpegBytes)
        webSocket?.send(bytes.toByteString())
        sendEnvelope("media.frame.meta", Arq0nProtocol.json.encodeToJsonElement(meta).jsonObject)
    }

    fun sendAxElements(frameSeq: Int, frameW: Int, frameH: Int, entries: List<Arq0nAccessibilityService.ElementEntry>) {
        val payload = AXElementsPayload(
            table = "t${tableSeq.getAndIncrement()}",
            frameSeq = frameSeq,
            frame = Size2D(frameW, frameH),
            elements = entries.map { it.info },
        )
        sendEnvelope("ax.elements", Arq0nProtocol.json.encodeToJsonElement(payload).jsonObject)
    }

    fun sendConfirmReply(confirmId: String, approved: Boolean) {
        val payload = ConfirmReply(confirmId = confirmId, approved = approved)
        sendEnvelope("confirm.reply", Arq0nProtocol.json.encodeToJsonElement(payload).jsonObject)
    }

    fun sendInputNack(scope: String, cmdIds: List<String> = emptyList()) {
        val payload = InputNack(scope = scope, cmdIds = cmdIds, released = emptyList())
        sendEnvelope("computer.input.nack", Arq0nProtocol.json.encodeToJsonElement(payload).jsonObject)
    }

    fun sendDrawEvent(kind: String, by: String = "user") {
        val payload = DrawEventPayload(kind = kind, by = by)
        sendEnvelope("draw.event", Arq0nProtocol.json.encodeToJsonElement(payload).jsonObject)
    }

    fun syncRoutines() {
        if (!brainAcceptsRoutines) return
        val payload = RoutinesSetPayload(routines = runtime.routinesStore.routines.value)
        sendEnvelope("routines.set", Arq0nProtocol.json.encodeToJsonElement(payload).jsonObject)
    }

    private fun handleBinaryFrame(bytes: ByteArray) {
        val frame = runCatching { MediaFrameCodec.decode(bytes) }.getOrNull() ?: return
        if (frame.kind == MediaFrameCodec.KIND_VOICE_OUT) {
            runtime.voiceManager.playVoiceOutChunk(frame.payload)
        }
    }

    private fun handleTextEnvelope(raw: String) {
        val env = runCatching {
            Arq0nProtocol.json.decodeFromString(Envelope.serializer(), raw)
        }.getOrElse {
            runtime.eventLog.add(FeedKind.ERROR, "Bad protocol envelope", it.message ?: "")
            return
        }

        when (env.type) {
            "session.created" -> {
                val created = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(SessionCreated.serializer(), env.data)
                }.getOrNull() ?: return
                sessionId = created.session
                brainAcceptsRoutines = created.routines
                val providerLabel = created.provider ?: created.brain
                runtime.setConnectionState(ConnectionStatus.CONNECTED, providerLabel)
                runtime.setStatusLabel("Connected")
                runtime.eventLog.add(FeedKind.SYSTEM, "Connected to remote brain", "${created.brain} ($providerLabel)")
                syncRoutines()
            }

            "computer.label.updated" -> {
                val label = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(LabelUpdated.serializer(), env.data)
                }.getOrNull()?.label ?: return
                runtime.setStatusLabel(label)
            }

            "say" -> {
                val msg = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(SayPayload.serializer(), env.data)
                }.getOrNull()?.text ?: return
                runtime.eventLog.add(FeedKind.AGENT, msg)
                runtime.setStatusLabel(msg.take(36))
            }

            "confirm.request" -> {
                val req = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(ConfirmRequest.serializer(), env.data)
                }.getOrNull() ?: return
                runtime.eventLog.add(FeedKind.SAFETY, "Confirmation requested", req.summary)
                runtime.setActiveConfirm(req)
            }

            "task.updated" -> {
                val task = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(TaskUpdated.serializer(), env.data)
                }.getOrNull() ?: return
                runtime.eventLog.add(FeedKind.SYSTEM, "Task ${task.state}: ${task.title}", task.notes.orEmpty())
                if (task.state == "done" && task.origin == "user" && task.routine != null) {
                    runtime.routinesStore.offerCandidate(task.routine)
                    runtime.eventLog.add(FeedKind.SYSTEM, "Saved routine candidate ready", "Open Routines tab to review.")
                }
            }

            "computer.commands" -> {
                val payload = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(CommandsPayload.serializer(), env.data)
                }.getOrNull() ?: return
                runtime.scope.launch {
                    val results = executeCommands(payload.cmds)
                    sendEnvelope(
                        "computer.command.results",
                        Arq0nProtocol.json.encodeToJsonElement(CommandResultsPayload(results)).jsonObject,
                    )
                }
            }

            "ax.query" -> {
                val query = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(AXQuery.serializer(), env.data)
                }.getOrNull() ?: return
                handleAxQuery(query)
            }

            "live.state" -> {
                val state = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(LiveStatePayload.serializer(), env.data)
                }.getOrNull() ?: return
                runtime.eventLog.add(FeedKind.SYSTEM, if (state.on) "Live voice active" else "Live voice stopped", state.error ?: state.provider.orEmpty())
            }

            "live.transcript" -> {
                val tr = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(LiveTranscriptPayload.serializer(), env.data)
                }.getOrNull() ?: return
                runtime.eventLog.add(if (tr.role == "user") FeedKind.USER else FeedKind.AGENT, tr.text, "live")
            }

            "live.activity" -> {
                val act = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(LiveActivityPayload.serializer(), env.data)
                }.getOrNull() ?: return
                if (act.active) runtime.setStatusLabel(if (act.who == "user") "Listening…" else "Speaking…")
            }

            "error" -> {
                val err = runCatching {
                    Arq0nProtocol.json.decodeFromJsonElement(BrainErrorPayload.serializer(), env.data)
                }.getOrNull() ?: return
                runtime.eventLog.add(FeedKind.ERROR, "Brain error: ${err.code}", err.message)
                if (err.speechFallback == true) {
                    runtime.voiceManager.startSpeechRecognizer()
                }
            }
        }
    }

    private fun handleAxQuery(query: AXQuery) {
        val ax = Arq0nAccessibilityService.instance
        val settings = runtime.settingsStore.state.value
        val (shotW, shotH) = runtime.lastFrameSize.value
        val dm = context.resources.displayMetrics
        val elements: List<AXElementInfo> = if (ax != null) {
            val mapper = FrameMapper(shotW, shotH, 0.0, 0.0, dm.widthPixels.toDouble(), dm.heightPixels.toDouble())
            ax.captureSnapshot(
                mapper = mapper,
                privateTargetPackage = if (settings.captureMode == "app") settings.targetPackage else null,
            ).elements.map { it.info }
        } else {
            emptyList()
        }
        val result = AXResult(
            queryId = query.queryId,
            app = if (settings.captureMode == "app") settings.targetPackage else ax?.lastActivePackage,
            elements = elements,
            frame = Size2D(shotW, shotH),
        )
        sendEnvelope("ax.result", Arq0nProtocol.json.encodeToJsonElement(result).jsonObject)
    }

    suspend fun executeCommands(commands: List<WireCommand>): List<CommandResult> {
        val results = mutableListOf<CommandResult>()
        val settings = runtime.settingsStore.state.value
        val ax = Arq0nAccessibilityService.instance
        val (shotW, shotH) = runtime.lastFrameSize.value
        val dm = context.resources.displayMetrics
        val mapper = FrameMapper(shotW, shotH, 0.0, 0.0, dm.widthPixels.toDouble(), dm.heightPixels.toDouble())
        val cachedPasswordBounds = runtime.lastPasswordBounds.value

        for (wire in commands) {
            val parsed = CommandParser.parse(wire.line)
            val isPasswordTarget = when (parsed) {
                is ParsedCommand.ElementType -> ax?.isNodePassword(parsed.elementIndex) == true
                is ParsedCommand.TypeText -> ax?.isFocusedPassword() == true
                is ParsedCommand.Click -> {
                    val pt = mapper.toGlobal(parsed.x, parsed.y)
                    cachedPasswordBounds.any { it.contains(pt.x.toInt(), pt.y.toInt()) }
                }
                is ParsedCommand.DoubleClick -> {
                    val pt = mapper.toGlobal(parsed.x, parsed.y)
                    cachedPasswordBounds.any { it.contains(pt.x.toInt(), pt.y.toInt()) }
                }
                else -> false
            }

            val drawBounds = if (parsed is ParsedCommand.Draw && parsed.numbers.size >= 4) {
                val p1 = mapper.toGlobal(parsed.numbers[0], parsed.numbers[1])
                val d = mapper.scaleDelta(parsed.numbers[2], parsed.numbers[3])
                SafetyGate.Bounds(p1.x.toInt(), p1.y.toInt(), (p1.x + d.x).toInt(), (p1.y + d.y).toInt())
            } else {
                null
            }

            val decision = SafetyGate.evaluateCommand(
                command = parsed,
                mode = settings.mode,
                emergencyStopped = runtime.emergencyStopped.value,
                captureMode = settings.captureMode,
                targetPackage = settings.targetPackage,
                activePackage = ax?.lastActivePackage,
                confirmed = wire.confirmed == true,
                targetIsPasswordField = isPasswordTarget,
                drawBounds = drawBounds,
                passwordBounds = cachedPasswordBounds,
            )

            val at = sessionClockSeconds()
            when (decision) {
                is SafetyGate.Decision.Refuse -> {
                    runtime.eventLog.add(FeedKind.SAFETY, "Refused: ${wire.line}", "${decision.errorCode}: ${decision.detail}")
                    results.add(CommandResult(cmdId = wire.cmdId, ok = false, at = at, error = decision.errorCode))
                }

                is SafetyGate.Decision.DryRunPreview -> {
                    runtime.eventLog.add(FeedKind.COMMAND, "[dry-run] ${wire.line}")
                    results.add(
                        CommandResult(
                            cmdId = wire.cmdId,
                            ok = true,
                            at = at,
                            observed = buildJsonObject { put("via", "dry-run") },
                        )
                    )
                }

                is SafetyGate.Decision.Allow -> {
                    val outcome = runAllowedCommand(parsed, mapper, ax, shotW, shotH)
                    results.add(
                        CommandResult(
                            cmdId = wire.cmdId,
                            ok = outcome.first,
                            at = at,
                            error = outcome.third,
                            observed = buildJsonObject { put("via", outcome.second) },
                        )
                    )
                }
            }
        }
        return results
    }

    private suspend fun runAllowedCommand(
        cmd: ParsedCommand,
        mapper: FrameMapper,
        ax: Arq0nAccessibilityService?,
        shotW: Int,
        shotH: Int,
    ): Triple<Boolean, String, String?> = when (cmd) {
        is ParsedCommand.Draw -> {
            if (cmd.verb == "answer" && !cmd.text.isNullOrBlank()) {
                runtime.showAnswerCard(cmd.text)
            } else {
                runtime.addOverlayShape(
                    OverlayShape(
                        id = cmd.id ?: UUID.randomUUID().toString(),
                        command = cmd,
                        frameWidth = shotW,
                        frameHeight = shotH,
                    )
                )
            }
            runtime.eventLog.add(FeedKind.OVERLAY, "Draw ${cmd.verb}", cmd.text.orEmpty())
            Triple(true, "overlay", null)
        }
        is ParsedCommand.ClearDraw -> {
            runtime.eraseOverlay(cmd.id)
            Triple(true, "overlay", null)
        }
        is ParsedCommand.PointAt -> {
            if (cmd.x != null && cmd.y != null) {
                runtime.addOverlayShape(
                    OverlayShape(
                        id = "point-${UUID.randomUUID()}",
                        command = ParsedCommand.Draw("circle", listOf(cmd.x, cmd.y, 44.0), text = cmd.label, color = "cyan"),
                        frameWidth = shotW,
                        frameHeight = shotH,
                    )
                )
            }
            runtime.eventLog.add(FeedKind.OVERLAY, "Point", cmd.label.orEmpty())
            Triple(true, "overlay", null)
        }
        is ParsedCommand.Say -> {
            runtime.eventLog.add(FeedKind.AGENT, cmd.text)
            if (runtime.settingsStore.state.value.offlineDemo) {
                runtime.voiceManager.speakOffline(cmd.text)
            }
            Triple(true, "noop", null)
        }
        is ParsedCommand.Done -> {
            runtime.setStatusLabel("Done")
            runtime.eventLog.add(FeedKind.AGENT, "Done: ${cmd.summary}")
            Triple(true, "noop", null)
        }
        is ParsedCommand.Wait -> {
            kotlinx.coroutines.delay(cmd.ms)
            Triple(true, "noop", null)
        }
        is ParsedCommand.Noop -> Triple(true, "noop", null)
        is ParsedCommand.Invalid -> Triple(false, "noop", "bad_command")

        is ParsedCommand.ElementPress -> {
            val ok = ax?.performElementPress(cmd.elementIndex) == true
            runtime.eventLog.add(FeedKind.COMMAND, "press #${cmd.elementIndex}", if (ok) "ok" else "failed")
            Triple(ok, "ax-press", if (ok) null else "stale_target")
        }
        is ParsedCommand.ElementFocus -> {
            val ok = ax?.performElementFocus(cmd.elementIndex) == true
            Triple(ok, "ax-focus", if (ok) null else "stale_target")
        }
        is ParsedCommand.ElementType -> {
            val ok = ax?.performElementType(cmd.elementIndex, cmd.text) == true
            runtime.eventLog.add(FeedKind.COMMAND, "type #${cmd.elementIndex}", if (ok) "ok" else "failed")
            Triple(ok, "ax-insert", if (ok) null else "stale_target")
        }
        is ParsedCommand.Click -> {
            val pt = mapper.toGlobal(cmd.x, cmd.y)
            val ok = ax?.performTap(pt.x.toFloat(), pt.y.toFloat(), cmd.count) == true
            runtime.eventLog.add(FeedKind.COMMAND, "tap (${pt.x}, ${pt.y})", if (ok) "ok" else "needs Accessibility")
            Triple(ok, "hid-events", if (ok) null else "no_frame_mapping")
        }
        is ParsedCommand.DoubleClick -> {
            val pt = mapper.toGlobal(cmd.x, cmd.y)
            val ok = ax?.performTap(pt.x.toFloat(), pt.y.toFloat(), 2) == true
            Triple(ok, "hid-events", if (ok) null else "no_frame_mapping")
        }
        is ParsedCommand.Drag -> {
            val p1 = mapper.toGlobal(cmd.x1, cmd.y1)
            val p2 = mapper.toGlobal(cmd.x2, cmd.y2)
            val ok = ax?.performDrag(p1.x.toFloat(), p1.y.toFloat(), p2.x.toFloat(), p2.y.toFloat()) == true
            Triple(ok, "hid-events", if (ok) null else "no_frame_mapping")
        }
        is ParsedCommand.Scroll -> {
            val p = mapper.toGlobal(cmd.x, cmd.y)
            val d = mapper.scaleDelta(cmd.dx, cmd.dy)
            // Natural touch scroll moves the finger opposite to the scroll direction.
            val ok = ax?.performDrag(
                p.x.toFloat(),
                p.y.toFloat(),
                (p.x - d.x).toFloat(),
                (p.y - d.y).toFloat(),
            ) == true
            runtime.eventLog.add(FeedKind.COMMAND, "scroll (${cmd.dx}, ${cmd.dy})", if (ok) "ok" else "needs Accessibility")
            Triple(ok, "hid-events", if (ok) null else "no_frame_mapping")
        }
        is ParsedCommand.TypeText -> {
            val (ok, err) = ax?.performFocusedType(cmd.text) ?: Pair(false, "background_focus")
            Triple(ok, "ax-insert", err)
        }
        is ParsedCommand.KeyPress -> {
            val ok = ax?.performKeyCombo(cmd.combo) == true
            runtime.eventLog.add(FeedKind.COMMAND, "key ${cmd.combo}", if (ok) "ok" else "unsupported on Android")
            Triple(ok, "hid-events", if (ok) null else "bad_command")
        }
        is ParsedCommand.OpenTarget -> {
            val ok = launchAppByName(cmd.target)
            runtime.eventLog.add(FeedKind.COMMAND, "open ${cmd.target}", if (ok) "launched" else "not found")
            Triple(ok, "noop", if (ok) null else "no_target_app")
        }
        is ParsedCommand.CopyRegion -> Triple(false, "noop", "bad_command")
    }

    private fun launchAppByName(name: String): Boolean {
        val installed = runtime.loadLaunchableApps()
        val entries = installed.map { HinglishIntentEngine.AppEntry(it.packageName, it.label) }
        val exact = installed.firstOrNull {
            it.label.equals(name, ignoreCase = true) ||
                it.packageName.equals(name, ignoreCase = true)
        }
        val targetPkg = exact?.packageName
            ?: HinglishIntentEngine.findBestAppMatch(listOf(name), entries)?.packageName
            ?: return false
        val intent = context.packageManager.getLaunchIntentForPackage(targetPkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(intent); true }.getOrDefault(false)
    }

    private fun sendEnvelope(type: String, data: JsonObject) {
        val env = Envelope(
            type = type,
            id = UUID.randomUUID().toString(),
            session = sessionId,
            ts = sessionClockSeconds(),
            data = data,
        )
        webSocket?.send(Arq0nProtocol.strictEncoder.encodeToString(Envelope.serializer(), env))
    }
}
