package com.freefall.android.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.freefall.android.FreefallApplication
import com.freefall.android.data.OverlayShape
import com.freefall.android.protocol.ConfirmRequest
import com.freefall.android.protocol.FrameMapper

/**
 * Floating SYSTEM_ALERT_WINDOW companion overlay:
 * 1. Full-screen pass-through canvas (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`) drawing
 *    Freefall `x-draw` annotations (boxes, circles, arrows, steps, labels, cards, ink).
 * 2. Draggable floating pill showing status + quick Clear & STOP controls.
 * 3. Confirm prompt overlay (`confirm.request`) with explicit Approve / Deny actions.
 */
class OverlayCompanionService : Service() {

    companion object {
        @Volatile
        var instance: OverlayCompanionService? = null
            private set

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(Intent(context, OverlayCompanionService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, OverlayCompanionService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private var canvasView: DrawingCanvasView? = null
    private var pillView: LinearLayout? = null
    private var pillLabel: TextView? = null
    private var confirmView: LinearLayout? = null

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
        attachPill()
    }

    private fun overlayWindowType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun attachCanvas() {
        val runtime = (application as FreefallApplication).runtime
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

    private fun attachPill() {
        val runtime = (application as FreefallApplication).runtime
        val density = resources.displayMetrics.density
        val padH = (12 * density).toInt()
        val padV = (8 * density).toInt()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, padV)
            setBackgroundColor(Color.parseColor("#EB111315"))
        }

        val dot = View(this).apply {
            setBackgroundColor(Color.parseColor("#E5A024"))
            layoutParams = LinearLayout.LayoutParams((8 * density).toInt(), (8 * density).toInt()).apply {
                marginEnd = (8 * density).toInt()
            }
        }
        val label = TextView(this).apply {
            text = "ARQ0N · ${runtime.statusLabel.value}"
            setTextColor(Color.parseColor("#F4F5F6"))
            textSize = 11f
        }
        val stopBtn = Button(this).apply {
            text = "STOP"
            textSize = 10f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC2626"))
            setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (30 * density).toInt(),
            ).apply {
                marginStart = (10 * density).toInt()
            }
            setOnClickListener {
                runtime.triggerEmergencyStop("escape")
            }
        }

        container.addView(dot)
        container.addView(label)
        container.addView(stopBtn)
        pillLabel = label

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayWindowType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (16 * density).toInt()
            y = (72 * density).toInt()
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (touchX - event.rawX).toInt()
                    params.y = initialY + (event.rawY - touchY).toInt()
                    wm.updateViewLayout(container, params)
                    true
                }
                else -> false
            }
        }

        wm.addView(container, params)
        pillView = container
    }

    fun updatePill(label: String, stopped: Boolean) {
        pillLabel?.post {
            pillLabel?.text = "ARQ0N · $label"
            pillView?.setBackgroundColor(
                if (stopped) Color.parseColor("#EB2D1214") else Color.parseColor("#EB111315")
            )
        }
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
        val runtime = (application as FreefallApplication).runtime
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.parseColor("#F5111315"))
        }
        val title = TextView(this).apply {
            text = "ARQ0N · CONFIRM ACTION (${req.countdownS.toInt()}s)"
            setTextColor(Color.parseColor("#E5A024"))
            textSize = 12f
        }
        val summary = TextView(this).apply {
            text = req.summary
            setTextColor(Color.parseColor("#F4F5F6"))
            textSize = 13f
            setPadding(0, (8 * density).toInt(), 0, (12 * density).toInt())
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val deny = Button(this).apply {
            text = "Deny"
            setTextColor(Color.parseColor("#F4F5F6"))
            setBackgroundColor(Color.parseColor("#252A30"))
            setOnClickListener { runtime.replyConfirm(req.confirmId, false) }
        }
        val allow = Button(this).apply {
            text = "Allow"
            setTextColor(Color.parseColor("#140D02"))
            setBackgroundColor(Color.parseColor("#E5A024"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = (10 * density).toInt() }
            setOnClickListener { runtime.replyConfirm(req.confirmId, true) }
        }
        row.addView(deny)
        row.addView(allow)
        card.addView(title)
        card.addView(summary)
        card.addView(row)

        val params = WindowManager.LayoutParams(
            (resources.displayMetrics.widthPixels * 0.88).toInt(),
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
        confirmView?.let { runCatching { wm.removeView(it) } }
        pillView?.let { runCatching { wm.removeView(it) } }
        canvasView?.let { runCatching { wm.removeView(it) } }
        confirmView = null
        pillView = null
        canvasView = null
        instance = null
        super.onDestroy()
    }

    private class DrawingCanvasView(
        context: Context,
        private val runtime: com.freefall.android.data.FreefallRuntime,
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
                canvas.drawRoundRect(cardRect, 14f, 14f, fillPaint)
                strokePaint.color = Color.parseColor("#CCE5A024")
                strokePaint.strokeWidth = 3f
                canvas.drawRoundRect(cardRect, 14f, 14f, strokePaint)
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
                if (raw != null && raw.startsWith("#")) Color.parseColor(raw) else Color.parseColor("#E5A024")
            }.getOrDefault(Color.parseColor("#E5A024"))
        }
    }
}
