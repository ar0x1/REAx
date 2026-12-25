package com.arq0n.android.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.arq0n.android.Arq0nApplication
import com.arq0n.android.MainActivity
import com.arq0n.android.data.AgentVisualState
import com.arq0n.android.data.OverlayShape
import com.arq0n.android.protocol.ConfirmRequest
import com.arq0n.android.protocol.FrameMapper
import kotlin.math.abs

/**
 * Floating SYSTEM_ALERT_WINDOW companion overlay powered by the animated chibi `ar0x` sprite sheet:
 * 1. Full-screen pass-through canvas (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`) drawing
 *    ARQ0N `x-draw` annotations (boxes, circles, arrows, steps, labels, cards, ink).
 * 2. Corner-peek animated floating sprite avatar with:
 *    - Smooth spring slide-out entrance (`summonFromCorner`) for wake word / commands
 *    - Cute alternating tap reactions + sparkle/blossom bursts + soft haptic tick
 *    - Double-tap or long-press compact control panel (Status, Mic, STOP, Clear, Open App)
 *    - Screen-clamped drag & magnetic left/right edge snap (auto-mirrored to face inward)
 *    - Idle auto-tuck back into a subtle half-peek at the corner
 * 3. Rounded obsidian-violet Confirm prompt overlay (`confirm.request`) with Approve / Deny.
 */
class OverlayCompanionService : Service() {

    companion object {
        private const val EXTRA_SUMMON = "extra_summon"

        @Volatile
        var instance: OverlayCompanionService? = null
            private set

        fun start(context: Context, summonNow: Boolean = false) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, OverlayCompanionService::class.java)
                .putExtra(EXTRA_SUMMON, summonNow)
            context.startService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayCompanionService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private var canvasView: DrawingCanvasView? = null
    private var avatarContainer: FrameLayout? = null
    private var avatarView: SpriteAvatarView? = null
    private var avatarParams: WindowManager.LayoutParams? = null
    private var panelView: LinearLayout? = null
    private var panelStatusText: TextView? = null
    private var panelTaskText: TextView? = null
    private var confirmView: LinearLayout? = null

    private var edgeAnimator: ValueAnimator? = null
    private var isDockedRight: Boolean = true
    private var isTucked: Boolean = false
    private var panelVisible: Boolean = false
    private var lastTapTimeMs: Long = 0L
    private var lastAgentState: AgentVisualState = AgentVisualState.IDLE
    private var lastEmergencyStopped: Boolean = false
    private var lastTaskLabel: String = "Ready"
    private var avatarSizePx: Int = 0

    private val autoTuckRunnable = Runnable {
        if (!panelVisible && lastAgentState == AgentVisualState.IDLE && !lastEmergencyStopped) {
            tuckIntoCorner()
        }
    }

    private val singleTapRunnable = Runnable {
        avatarView?.playCuteTapReaction()
        avatarContainer?.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        scheduleAutoTuck()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        instance = this
        wm = getSystemService(WindowManager::class.java)
        attachCanvas()
        attachAvatar()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        applySettings()
        if (intent?.getBooleanExtra(EXTRA_SUMMON, false) == true) {
            summonFromCorner()
        }
        return START_STICKY
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels.coerceAtLeast(320)
    private fun screenHeight(): Int = resources.displayMetrics.heightPixels.coerceAtLeast(480)

    private fun roundedBg(fillHex: String, strokeHex: String, radiusDp: Float, strokeDp: Float = 1.2f): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * resources.displayMetrics.density
            setColor(Color.parseColor(fillHex))
            setStroke((strokeDp * resources.displayMetrics.density).toInt().coerceAtLeast(1), Color.parseColor(strokeHex))
        }

    private fun attachCanvas() {
        val runtime = (application as Arq0nApplication).runtime
        val view = DrawingCanvasView(this, runtime)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        wm.addView(view, params)
        canvasView = view
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachAvatar() {
        val runtime = (application as Arq0nApplication).runtime
        val settings = runtime.settingsStore.state.value
        val corner = settings.avatarCorner
        isDockedRight = corner.isRight
        avatarSizePx = dp(settings.avatarSizeDp.coerceIn(64, 128).toFloat())

        val sprite = SpriteAvatarView(this).apply {
            setMirrorHorizontal(!isDockedRight)
            setState(SpriteAvatarConfig.stateNameFor(runtime.agentState.value, runtime.emergencyStopped.value))
        }

        val container = FrameLayout(this).apply {
            clipChildren = false
            clipToPadding = false
            addView(
                sprite,
                FrameLayout.LayoutParams(avatarSizePx, avatarSizePx, Gravity.CENTER),
            )
        }

        val edgeMargin = dp(8f)
        val startX = if (isDockedRight) screenWidth() - avatarSizePx - edgeMargin else edgeMargin
        val startY = if (corner.isBottom) {
            (screenHeight() - avatarSizePx - dp(120f)).coerceAtLeast(dp(64f))
        } else {
            dp(96f)
        }

        val params = WindowManager.LayoutParams(
            avatarSizePx,
            avatarSizePx,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            y = startY
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val doubleTapTimeout = ViewConfiguration.getDoubleTapTimeout().toLong()
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        var downRawX = 0f
        var downRawY = 0f
        var startWinX = 0
        var startWinY = 0
        var dragging = false
        var longPressTriggered = false

        val longPressRunnable = Runnable {
            if (!dragging) {
                longPressTriggered = true
                container.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                togglePanel()
            }
        }

        container.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    edgeAnimator?.cancel()
                    handler.removeCallbacks(autoTuckRunnable)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startWinX = params.x
                    startWinY = params.y
                    dragging = false
                    longPressTriggered = false
                    container.alpha = 1f
                    handler.postDelayed(longPressRunnable, longPressTimeout)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        handler.removeCallbacks(longPressRunnable)
                        if (panelVisible) hidePanel()
                    }
                    if (dragging) {
                        isTucked = false
                        val maxX = screenWidth() - avatarSizePx + dp(10f)
                        val minX = -dp(10f)
                        val maxY = screenHeight() - avatarSizePx - dp(36f)
                        val minY = dp(32f)
                        params.x = (startWinX + dx.toInt()).coerceIn(minX, maxX)
                        params.y = (startWinY + dy.toInt()).coerceIn(minY, maxY)
                        runCatching { wm.updateViewLayout(container, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressRunnable)
                    if (dragging) {
                        snapToNearestEdge()
                        scheduleAutoTuck()
                    } else if (!longPressTriggered) {
                        if (isTucked) {
                            summonFromCorner(playPeek = true)
                        } else {
                            val now = System.currentTimeMillis()
                            if (now - lastTapTimeMs <= doubleTapTimeout) {
                                handler.removeCallbacks(singleTapRunnable)
                                lastTapTimeMs = 0L
                                togglePanel()
                            } else {
                                lastTapTimeMs = now
                                handler.removeCallbacks(singleTapRunnable)
                                handler.postDelayed(singleTapRunnable, doubleTapTimeout.coerceAtMost(240L))
                            }
                        }
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(container, params)
        avatarContainer = container
        avatarView = sprite
        avatarParams = params
        scheduleAutoTuck()
    }

    /** Called when user updates avatar size or corner preference in Settings. */
    fun applySettings() {
        handler.post {
            val runtime = (application as Arq0nApplication).runtime
            val settings = runtime.settingsStore.state.value
            val container = avatarContainer ?: return@post
            val sprite = avatarView ?: return@post
            val params = avatarParams ?: return@post

            val newSize = dp(settings.avatarSizeDp.coerceIn(64, 128).toFloat())
            val corner = settings.avatarCorner
            if (newSize != avatarSizePx) {
                avatarSizePx = newSize
                sprite.layoutParams = FrameLayout.LayoutParams(avatarSizePx, avatarSizePx, Gravity.CENTER)
                params.width = avatarSizePx
                params.height = avatarSizePx
            }
            isDockedRight = corner.isRight
            sprite.setMirrorHorizontal(!isDockedRight)
            val edgeMargin = dp(8f)
            params.x = if (isDockedRight) screenWidth() - avatarSizePx - edgeMargin else edgeMargin
            params.y = if (corner.isBottom) {
                (screenHeight() - avatarSizePx - dp(120f)).coerceAtLeast(dp(64f))
            } else {
                dp(96f)
            }
            isTucked = false
            container.alpha = 1f
            runCatching { wm.updateViewLayout(container, params) }
            scheduleAutoTuck()
        }
    }

    /** Smooth corner-peek spring entrance animation (triggered by `"Aar Kon"` wake word or tap from tucked state). */
    fun summonFromCorner(playPeek: Boolean = true) {
        handler.post {
            val container = avatarContainer ?: return@post
            val sprite = avatarView ?: return@post
            val params = avatarParams ?: return@post
            edgeAnimator?.cancel()
            handler.removeCallbacks(autoTuckRunnable)

            val edgeMargin = dp(10f)
            val offscreenX = if (isDockedRight) screenWidth() + dp(12f) else -avatarSizePx - dp(12f)
            val targetX = if (isDockedRight) screenWidth() - avatarSizePx - edgeMargin else edgeMargin

            if (isTucked) {
                params.x = if (isDockedRight) screenWidth() - (avatarSizePx * 0.42f).toInt() else -(avatarSizePx * 0.58f).toInt()
            } else if (abs(params.x - targetX) > avatarSizePx) {
                params.x = offscreenX
            }
            isTucked = false
            container.alpha = 1f
            sprite.setMirrorHorizontal(!isDockedRight)
            if (playPeek) {
                sprite.setState(SpriteAvatarConfig.STATE_PEEK_IN, forceRestart = true)
            }
            runCatching { wm.updateViewLayout(container, params) }
            animateX(params.x, targetX, durationMs = 460L, overshoot = true)
            scheduleAutoTuck()
        }
    }

    /** Slips gently halfway into the nearest side edge when idle so screen stays uncluttered. */
    private fun tuckIntoCorner() {
        val container = avatarContainer ?: return
        val sprite = avatarView ?: return
        val params = avatarParams ?: return
        if (panelVisible || isTucked) return
        isTucked = true
        val targetX = if (isDockedRight) {
            screenWidth() - (avatarSizePx * 0.46f).toInt()
        } else {
            -(avatarSizePx * 0.54f).toInt()
        }
        sprite.setState(SpriteAvatarConfig.STATE_IDLE)
        animateX(params.x, targetX, durationMs = 420L, overshoot = false)
        container.animate().alpha(0.68f).setDuration(360L).start()
    }

    private fun snapToNearestEdge() {
        val params = avatarParams ?: return
        val sprite = avatarView ?: return
        val center = params.x + avatarSizePx / 2
        isDockedRight = center >= screenWidth() / 2
        sprite.setMirrorHorizontal(!isDockedRight)
        val edgeMargin = dp(8f)
        val targetX = if (isDockedRight) screenWidth() - avatarSizePx - edgeMargin else edgeMargin
        animateX(params.x, targetX, durationMs = 300L, overshoot = true)
    }

    private fun animateX(fromX: Int, toX: Int, durationMs: Long, overshoot: Boolean) {
        val container = avatarContainer ?: return
        val params = avatarParams ?: return
        edgeAnimator?.cancel()
        edgeAnimator = ValueAnimator.ofInt(fromX, toX).apply {
            duration = durationMs
            interpolator = if (overshoot) OvershootInterpolator(1.35f) else DecelerateInterpolator()
            addUpdateListener { anim ->
                params.x = anim.animatedValue as Int
                runCatching { wm.updateViewLayout(container, params) }
            }
            start()
        }
    }

    private fun scheduleAutoTuck() {
        handler.removeCallbacks(autoTuckRunnable)
        val runtime = (application as Arq0nApplication).runtime
        val delaySec = runtime.settingsStore.state.value.avatarAutoTuckSec
        if (delaySec <= 0) return
        if (!panelVisible && lastAgentState == AgentVisualState.IDLE && !lastEmergencyStopped) {
            handler.postDelayed(autoTuckRunnable, delaySec * 1000L)
        }
    }

    private fun togglePanel() {
        if (panelVisible) hidePanel() else showPanel()
    }

    private fun showPanel() {
        hidePanel()
        val runtime = (application as Arq0nApplication).runtime
        val paramsAvatar = avatarParams ?: return
        panelVisible = true
        handler.removeCallbacks(autoTuckRunnable)
        avatarContainer?.alpha = 1f

        val pad = dp(12f)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = roundedBg("#F2111315", "#AA8B5CF6", 16f, 1.3f)
        }

        val header = TextView(this).apply {
            text = "ARQ0N · ${if (lastEmergencyStopped) "STOPPED" else lastAgentState.displayLabel}"
            setTextColor(Color.parseColor(if (lastEmergencyStopped) "#EF4444" else "#C4B5FD"))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        val task = TextView(this).apply {
            text = lastTaskLabel
            setTextColor(Color.parseColor("#E5E7EB"))
            textSize = 11.5f
            maxLines = 2
            setPadding(0, dp(3f), 0, dp(10f))
        }
        panelStatusText = header
        panelTaskText = task

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun pillBtn(label: String, bgHex: String, textHex: String, onClick: () -> Unit): Button =
            Button(this).apply {
                text = label
                textSize = 10.5f
                isAllCaps = false
                setTextColor(Color.parseColor(textHex))
                background = roundedBg(bgHex, "#33FFFFFF", 10f, 0.8f)
                minimumWidth = 0
                minWidth = 0
                minimumHeight = 0
                minHeight = 0
                setPadding(dp(11f), dp(6f), dp(11f), dp(6f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(6f) }
                setOnClickListener { onClick() }
            }

        row.addView(pillBtn("Mic", "#7C3AED", "#FFFFFF") {
            hidePanel()
            runtime.setAgentState(AgentVisualState.LISTENING, "Listening...")
            runtime.voiceManager.startRecording()
        })
        row.addView(pillBtn("Clear", "#1F2937", "#E5E7EB") {
            runtime.eraseOverlay(null)
            hidePanel()
        })
        row.addView(pillBtn("App", "#1F2937", "#E5E7EB") {
            hidePanel()
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            runCatching { startActivity(launch) }
        })
        row.addView(pillBtn("STOP", "#DC2626", "#FFFFFF") {
            runtime.triggerEmergencyStop("escape")
            hidePanel()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginEnd = 0
        })

        card.addView(header)
        card.addView(task)
        card.addView(row)

        val panelY = (paramsAvatar.y - dp(12f)).coerceIn(dp(40f), screenHeight() - dp(130f))
        val panelParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = if (isDockedRight) Gravity.TOP or Gravity.END else Gravity.TOP or Gravity.START
            x = avatarSizePx + dp(14f)
            y = panelY
        }

        wm.addView(card, panelParams)
        panelView = card
    }

    private fun hidePanel() {
        panelVisible = false
        panelView?.let { runCatching { wm.removeView(it) } }
        panelView = null
        panelStatusText = null
        panelTaskText = null
        scheduleAutoTuck()
    }

    fun updateState(agentState: AgentVisualState, taskLabel: String?, emergencyStopped: Boolean) {
        handler.post {
            lastAgentState = agentState
            lastEmergencyStopped = emergencyStopped
            if (!taskLabel.isNullOrBlank()) {
                lastTaskLabel = taskLabel
            }
            val spriteState = SpriteAvatarConfig.stateNameFor(agentState, emergencyStopped)
            avatarView?.setState(spriteState)
            panelStatusText?.text = "ARQ0N · ${if (emergencyStopped) "STOPPED" else agentState.displayLabel}"
            panelStatusText?.setTextColor(Color.parseColor(if (emergencyStopped) "#EF4444" else "#C4B5FD"))
            panelTaskText?.text = lastTaskLabel

            if (agentState != AgentVisualState.IDLE || emergencyStopped) {
                if (isTucked) {
                    summonFromCorner(playPeek = agentState == AgentVisualState.LISTENING)
                }
                handler.removeCallbacks(autoTuckRunnable)
                avatarContainer?.alpha = 1f
            } else {
                scheduleAutoTuck()
            }
        }
    }

    /** Backwards-compatible hook used by `AppState.setStatusLabel()`. */
    fun updatePill(label: String, stopped: Boolean) {
        updateState(lastAgentState, label, stopped)
    }

    fun invalidateDrawings() {
        canvasView?.postInvalidate()
    }

    fun showConfirm(req: ConfirmRequest?) {
        confirmView?.let {
            runCatching { wm.removeView(it) }
            confirmView = null
        }
        if (req == null) return
        summonFromCorner(playPeek = false)
        val runtime = (application as Arq0nApplication).runtime
        val pad = dp(18f)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            background = roundedBg("#F5111315", "#CCE5A024", 18f, 1.5f)
        }
        val title = TextView(this).apply {
            text = "ARQ0N · CONFIRM ACTION (${req.countdownS.toInt()}s)"
            setTextColor(Color.parseColor("#E5A024"))
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
        }
        val summary = TextView(this).apply {
            text = req.summary
            setTextColor(Color.parseColor("#F4F5F6"))
            textSize = 13.5f
            setPadding(0, dp(8f), 0, dp(14f))
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val deny = Button(this).apply {
            text = "Deny"
            isAllCaps = false
            setTextColor(Color.parseColor("#F4F5F6"))
            background = roundedBg("#252A30", "#33FFFFFF", 10f, 0.8f)
            setOnClickListener { runtime.replyConfirm(req.confirmId, false) }
        }
        val allow = Button(this).apply {
            text = "Allow"
            isAllCaps = false
            setTextColor(Color.parseColor("#140D02"))
            background = roundedBg("#E5A024", "#FFE5A024", 10f, 0.8f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10f) }
            setOnClickListener { runtime.replyConfirm(req.confirmId, true) }
        }
        row.addView(deny)
        row.addView(allow)
        card.addView(title)
        card.addView(summary)
        card.addView(row)

        val params = WindowManager.LayoutParams(
            (screenWidth() * 0.88).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.CENTER
        }
        wm.addView(card, params)
        confirmView = card
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        edgeAnimator?.cancel()
        hidePanel()
        confirmView?.let { runCatching { wm.removeView(it) } }
        avatarContainer?.let { runCatching { wm.removeView(it) } }
        canvasView?.let { runCatching { wm.removeView(it) } }
        avatarView?.release()
        confirmView = null
        avatarContainer = null
        avatarView = null
        avatarParams = null
        canvasView = null
        instance = null
        super.onDestroy()
    }

    private class DrawingCanvasView(
        context: Context,
        private val runtime: com.arq0n.android.data.Arq0nRuntime,
    ) : View(context) {
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val shapes = runtime.overlayShapes.value
            val answer = runtime.answerCard.value
            if (shapes.isEmpty() && answer.isNullOrBlank()) return

            for (shape in shapes) {
                drawShape(canvas, shape)
            }

            if (!answer.isNullOrBlank()) {
                val pad = 36f
                val cardRect = RectF(pad, height - 340f, width - pad, height - 110f)
                fillPaint.color = Color.parseColor("#EC111315")
                canvas.drawRoundRect(cardRect, 18f, 18f, fillPaint)
                strokePaint.color = Color.parseColor("#CCA78BFA")
                strokePaint.strokeWidth = 3f
                canvas.drawRoundRect(cardRect, 18f, 18f, strokePaint)
                textPaint.color = Color.parseColor("#F4F5F6")
                textPaint.textSize = 34f
                val lines = answer.take(260).split("\n").take(4)
                lines.forEachIndexed { idx, line ->
                    canvas.drawText(line.take(46), cardRect.left + 28f, cardRect.top + 60f + idx * 46f, textPaint)
                }
            }
        }

        private fun drawShape(canvas: Canvas, shape: OverlayShape) {
            val cmd = shape.command
            val mapper = FrameMapper(
                shotWidth = shape.frameWidth.coerceAtLeast(1),
                shotHeight = shape.frameHeight.coerceAtLeast(1),
                displayWidthPx = width.toDouble().coerceAtLeast(1.0),
                displayHeightPx = height.toDouble().coerceAtLeast(1.0),
            )
            val color = parseColor(cmd.color)
            strokePaint.color = color
            strokePaint.strokeWidth = ((cmd.width ?: 5f) * resources.displayMetrics.density * 0.6f).coerceIn(4f, 32f)
            val nums = cmd.numbers

            when (cmd.verb) {
                "box", "highlight" -> if (nums.size >= 4) {
                    val p1 = mapper.toGlobal(nums[0], nums[1])
                    val d = mapper.scaleDelta(nums[2], nums[3])
                    val rect = RectF(p1.x.toFloat(), p1.y.toFloat(), (p1.x + d.x).toFloat(), (p1.y + d.y).toFloat())
                    fillPaint.color = Color.argb(42, Color.red(color), Color.green(color), Color.blue(color))
                    canvas.drawRoundRect(rect, 18f, 18f, fillPaint)
                    canvas.drawRoundRect(rect, 18f, 18f, strokePaint)
                    cmd.text?.let { drawBadgeText(canvas, it, rect.left, rect.top - 16f, color) }
                }
                "circle" -> if (nums.size >= 3) {
                    val c = mapper.toGlobal(nums[0], nums[1])
                    val r = mapper.scaleDelta(nums[2], nums[2]).x.toFloat()
                    canvas.drawCircle(c.x.toFloat(), c.y.toFloat(), r, strokePaint)
                    cmd.text?.let { drawBadgeText(canvas, it, c.x.toFloat() - r, c.y.toFloat() - r - 14f, color) }
                }
                "ellipse" -> if (nums.size >= 4) {
                    val p1 = mapper.toGlobal(nums[0], nums[1])
                    val d = mapper.scaleDelta(nums[2], nums[3])
                    canvas.drawOval(RectF(p1.x.toFloat(), p1.y.toFloat(), (p1.x + d.x).toFloat(), (p1.y + d.y).toFloat()), strokePaint)
                }
                "line", "arrow" -> if (nums.size >= 4) {
                    val p1 = mapper.toGlobal(nums[0], nums[1])
                    val p2 = mapper.toGlobal(nums[2], nums[3])
                    canvas.drawLine(p1.x.toFloat(), p1.y.toFloat(), p2.x.toFloat(), p2.y.toFloat(), strokePaint)
                    if (cmd.verb == "arrow") {
                        fillPaint.color = color
                        canvas.drawCircle(p2.x.toFloat(), p2.y.toFloat(), 12f, fillPaint)
                    }
                    cmd.text?.let { drawBadgeText(canvas, it, p1.x.toFloat(), p1.y.toFloat() - 16f, color) }
                }
                "stroke" -> if (nums.size >= 4) {
                    val path = Path()
                    val first = mapper.toGlobal(nums[0], nums[1])
                    path.moveTo(first.x.toFloat(), first.y.toFloat())
                    var i = 2
                    while (i + 1 < nums.size) {
                        val pt = mapper.toGlobal(nums[i], nums[i + 1])
                        path.lineTo(pt.x.toFloat(), pt.y.toFloat())
                        i += 2
                    }
                    canvas.drawPath(path, strokePaint)
                }
                "step" -> if (nums.size >= 2) {
                    val p = mapper.toGlobal(nums[0], nums[1])
                    fillPaint.color = color
                    canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), 30f, fillPaint)
                    textPaint.color = Color.WHITE
                    textPaint.textSize = 32f
                    canvas.drawText((cmd.stepNumber ?: 1).toString(), p.x.toFloat() - 10f, p.y.toFloat() + 11f, textPaint)
                    cmd.text?.let { drawBadgeText(canvas, it, p.x.toFloat() + 38f, p.y.toFloat() + 10f, color) }
                }
                "label", "card", "text" -> if (nums.size >= 2 && !cmd.text.isNullOrBlank()) {
                    val p = mapper.toGlobal(nums[0], nums[1])
                    drawBadgeText(canvas, cmd.text, p.x.toFloat(), p.y.toFloat(), color)
                }
            }
        }

        private fun drawBadgeText(canvas: Canvas, text: String, x: Float, y: Float, color: Int) {
            textPaint.textSize = 30f
            val w = textPaint.measureText(text)
            val rect = RectF(x - 10f, y - 34f, x + w + 18f, y + 12f)
            fillPaint.color = Color.argb(225, 10, 13, 18)
            canvas.drawRoundRect(rect, 12f, 12f, fillPaint)
            strokePaint.color = color
            strokePaint.strokeWidth = 2.5f
            canvas.drawRoundRect(rect, 12f, 12f, strokePaint)
            textPaint.color = Color.WHITE
            canvas.drawText(text, x + 4f, y - 2f, textPaint)
        }

        private fun parseColor(raw: String?): Int = when (raw?.lowercase()) {
            "red" -> Color.parseColor("#EF4444")
            "orange" -> Color.parseColor("#F97316")
            "yellow" -> Color.parseColor("#EAB308")
            "green", "mint" -> Color.parseColor("#22C55E")
            "teal", "cyan" -> Color.parseColor("#06B6D4")
            "blue" -> Color.parseColor("#3B82F6")
            "indigo" -> Color.parseColor("#6366F1")
            "purple", "pink" -> Color.parseColor("#A855F7")
            "white" -> Color.WHITE
            "black" -> Color.BLACK
            else -> runCatching {
                if (raw != null && raw.startsWith("#")) Color.parseColor(raw) else Color.parseColor("#A78BFA")
            }.getOrDefault(Color.parseColor("#A78BFA"))
        }
    }
}
