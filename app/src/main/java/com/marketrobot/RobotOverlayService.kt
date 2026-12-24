package com.marketrobot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.abs

class Robot3DView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var glowHex: String = "#64748B"
        set(value) { field = value; invalidate() }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h * 0.54f
        val r = w * 0.36f
        val glow = Color.parseColor(glowHex)

        paint.shader = RadialGradient(
            cx, cy, w * 0.49f,
            intArrayOf(Color.argb(140, Color.red(glow), Color.green(glow), Color.blue(glow)), Color.TRANSPARENT),
            floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, w * 0.49f, paint)

        paint.shader = null
        paint.color = Color.parseColor("#CBD5E1")
        paint.strokeWidth = w * 0.055f
        canvas.drawLine(cx, cy - r * 0.9f, cx, h * 0.13f, paint)
        paint.color = glow
        canvas.drawCircle(cx, h * 0.12f, w * 0.075f, paint)

        paint.shader = RadialGradient(
            cx - r * 0.32f, cy - r * 0.32f, r * 1.35f,
            intArrayOf(Color.WHITE, Color.parseColor("#CBD5E1"), Color.parseColor("#475569"), Color.parseColor("#1E293B")),
            floatArrayOf(0f, 0.35f, 0.78f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)

        paint.shader = null
        paint.color = Color.parseColor("#0B1120")
        canvas.drawRoundRect(RectF(cx - r * 0.72f, cy - r * 0.32f, cx + r * 0.72f, cy + r * 0.28f), r * 0.28f, r * 0.28f, paint)

        paint.color = glow
        canvas.drawCircle(cx - r * 0.3f, cy - r * 0.02f, r * 0.16f, paint)
        canvas.drawCircle(cx + r * 0.3f, cy - r * 0.02f, r * 0.16f, paint)

        paint.color = Color.WHITE
        canvas.drawCircle(cx - r * 0.34f, cy - r * 0.08f, r * 0.055f, paint)
        canvas.drawCircle(cx + r * 0.26f, cy - r * 0.08f, r * 0.055f, paint)
        paint.color = Color.argb(120, 255, 255, 255)
        canvas.drawOval(RectF(cx - r * 0.42f, cy - r * 0.82f, cx + r * 0.15f, cy - r * 0.56f), paint)
    }
}

class RobotOverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var bubble: Robot3DView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var miniAlert: TextView
    private lateinit var miniParams: WindowManager.LayoutParams
    private lateinit var popup: LinearLayout
    private lateinit var popupParams: WindowManager.LayoutParams
    private lateinit var tvHeader: TextView
    private lateinit var tvRule: TextView
    private lateinit var tvIndicators: TextView
    private lateinit var tvReason: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var popupVisible = false
    private var timeframe = "5m"

    private val pollTask = object : Runnable {
        override fun run() {
            fetchSignal(false)
            handler.postDelayed(this, 60_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotif()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        setupBubbleAndAlert()
        setupPopup()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
        return START_STICKY
    }

    private fun startForegroundNotif() {
        val channelId = "robot_channel"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "NIFTY 50 Rule Engine", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("NIFTY 50 AI Rule Engine")
            .setContentText("EMA 20/50/200 • VWAP • RSI • S/R")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, notif)
        }
    }

    private fun overlayType() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    else WindowManager.LayoutParams.TYPE_PHONE

    private fun bubblePx() = (46 * resources.displayMetrics.density).toInt()

    private fun setupBubbleAndAlert() {
        val size = bubblePx()
        bubble = Robot3DView(this)
        bubbleParams = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 20; y = 260 }

        miniAlert = TextView(this).apply {
            text = ""
            textSize = 10f
            setTextColor(Color.WHITE)
            setPadding(16, 8, 16, 8)
            background = GradientDrawable().apply {
                cornerRadius = 18f
                setColor(Color.parseColor("#E60F172A"))
                setStroke(2, Color.parseColor("#22C55E"))
            }
            visibility = View.GONE
            setOnClickListener { togglePopup() }
        }
        miniParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = bubbleParams.x + size + 8
            y = bubbleParams.y + 4
        }

        var sx = 0; var sy = 0; var tx = 0f; var ty = 0f
        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> { sx = bubbleParams.x; sy = bubbleParams.y; tx = event.rawX; ty = event.rawY; true }
                MotionEvent.ACTION_MOVE -> {
                    bubbleParams.x = sx + (event.rawX - tx).toInt()
                    bubbleParams.y = sy + (event.rawY - ty).toInt()
                    miniParams.x = bubbleParams.x + size + 8
                    miniParams.y = bubbleParams.y + 4
                    wm.updateViewLayout(bubble, bubbleParams)
                    wm.updateViewLayout(miniAlert, miniParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(event.rawX - tx) < 12 && abs(event.rawY - ty) < 12) togglePopup()
                    true
                }
                else -> false
            }
        }
        wm.addView(bubble, bubbleParams)
        wm.addView(miniAlert, miniParams)
    }

    private fun setupPopup() {
        popup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 20, 24, 20)
            background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(Color.parseColor("#F20F172A"))
                setStroke(2, Color.parseColor("#38BDF8"))
            }
            visibility = View.GONE
        }

        tvHeader = TextView(this).apply { text = "NIFTY 50 ($timeframe)"; textSize = 13.5f; setTextColor(Color.WHITE) }
        tvRule = TextView(this).apply { text = "Checking rules..."; textSize = 11.5f; setTextColor(Color.parseColor("#FACC15")); setPadding(0, 6, 0, 6) }
        tvIndicators = TextView(this).apply { text = ""; textSize = 10.5f; setTextColor(Color.parseColor("#93C5FD")); setPadding(0, 0, 0, 8) }
        tvReason = TextView(this).apply { text = ""; textSize = 11f; setTextColor(Color.parseColor("#E2E8F0")); setPadding(0, 0, 0, 10) }

        val tfRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btn5m = Button(this).apply { text = "5m"; textSize = 10f; setOnClickListener { timeframe = "5m"; fetchSignal(true) } }
        val btn15m = Button(this).apply { text = "15m"; textSize = 10f; setOnClickListener { timeframe = "15m"; fetchSignal(true) } }
        val btnTest = Button(this).apply { text = "Test"; textSize = 10f; setOnClickListener { fetchSignal(true) } }
        val btnHide = Button(this).apply { text = "✕"; textSize = 10f; setOnClickListener { togglePopup() } }

        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        tfRow.addView(btn5m, lp); tfRow.addView(btn15m, lp); tfRow.addView(btnTest, lp); tfRow.addView(btnHide, lp)

        popup.addView(tvHeader)
        popup.addView(tvRule)
        popup.addView(tvIndicators)
        popup.addView(tvReason)
        popup.addView(tfRow)

        val width = (288 * resources.displayMetrics.density).toInt()
        popupParams = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = 120 }
        wm.addView(popup, popupParams)
    }

    private fun togglePopup() {
        popupVisible = !popupVisible
        popup.visibility = if (popupVisible) View.VISIBLE else View.GONE
        if (popupVisible) fetchSignal(false)
    }

    private fun fetchSignal(force: Boolean) {
        thread {
            try {
                val url = URL("http://127.0.0.1:8000/nifty-option-signal?interval=$timeframe&force=$force")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 25_000
                val json = JSONObject(conn.inputStream.bufferedReader().readText())

                val alert = json.optBoolean("alert", false)
                val open = json.optBoolean("market_open", false)
                val pick = json.optString("option_pick", "WAIT")
                val rule = json.optString("rule_name", "")
                val entry = json.optInt("entry", 0)
                val tr = json.optInt("tr", 0)
                val sl = json.optInt("sl", 0)
                val rsi = json.optDouble("rsi", 0.0)
                val ema20 = json.optDouble("ema20", 0.0)
                val ema50 = json.optDouble("ema50", 0.0)
                val ema200 = json.optDouble("ema200", 0.0)
                val vwap = json.optDouble("vwap", 0.0)
                val atr = json.optDouble("atr", 0.0)
                val sup = json.optDouble("support", 0.0)
                val res = json.optDouble("resistance", 0.0)
                val reason = json.optString("ai_reason", "")
                val tIst = json.optString("time_ist", "")
                val glowHex = when (json.optString("robot_color", "gray")) {
                    "green" -> "#22C55E"
                    "red" -> "#EF4444"
                    "yellow" -> "#EAB308"
                    else -> "#64748B"
                }

                handler.post {
                    bubble.glowHex = glowHex
                    tvHeader.text = "$pick • $timeframe • $tIst"
                    if (!open && !force) {
                        tvRule.text = "Market Closed (Mon-Fri 9:15-3:30 IST)"
                        tvIndicators.text = ""
                        miniAlert.visibility = View.GONE
                    } else {
                        tvRule.text = if (alert) "RULE: $rule\nEntry:$entry | TR:$tr | SL:$sl" else "RULE: $rule (No Trade)"
                        tvIndicators.text = "RSI:$rsi | VWAP:$vwap | ATR:$atr\nEMA20:$ema20 | 50:$ema50 | 200:$ema200\nS:$sup | R:$res"
                        if (alert) {
                            miniAlert.text = "$pick\nTR:$tr SL:$sl"
                            (miniAlert.background as GradientDrawable).setStroke(2, Color.parseColor(glowHex))
                            miniAlert.visibility = View.VISIBLE
                        } else {
                            miniAlert.visibility = View.GONE
                        }
                    }
                    tvReason.text = reason
                }
            } catch (e: Exception) {
                handler.post {
                    bubble.glowHex = "#64748B"
                    tvReason.text = "Termux connect issue: ${e.message}"
                    miniAlert.visibility = View.GONE
                }
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollTask)
        if (::bubble.isInitialized) wm.removeView(bubble)
        if (::miniAlert.isInitialized) wm.removeView(miniAlert)
        if (::popup.isInitialized) wm.removeView(popup)
        super.onDestroy()
    }
}
