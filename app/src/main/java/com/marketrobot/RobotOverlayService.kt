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
    private lateinit var tvLevels: TextView
    private lateinit var tvReason: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var popupVisible = false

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
                NotificationChannel(channelId, "NIFTY 50 AI Robot", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("NIFTY 50 3D AI Robot")
            .setContentText("Active during NSE market hours (9:15 AM - 3:30 PM)")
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
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 260
        }

        miniAlert = TextView(this).apply {
            text = ""
            textSize = 10.5f
            setTextColor(Color.WHITE)
            setPadding(18, 10, 18, 10)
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

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f

        bubble.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = bubbleParams.x
                    startY = bubbleParams.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    bubbleParams.x = startX + (event.rawX - touchX).toInt()
                    bubbleParams.y = startY + (event.rawY - touchY).toInt()
                    miniParams.x = bubbleParams.x + size + 8
                    miniParams.y = bubbleParams.y + 4
                    wm.updateViewLayout(bubble, bubbleParams)
                    wm.updateViewLayout(miniAlert, miniParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(event.rawX - touchX) < 12 && abs(event.rawY - touchY) < 12) {
                        togglePopup()
                    }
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
            setPadding(28, 22, 28, 22)
            background = GradientDrawable().apply {
                cornerRadius = 24f
                setColor(Color.parseColor("#F00F172A"))
                setStroke(2, Color.parseColor("#38BDF8"))
            }
            visibility = View.GONE
        }

        tvHeader = TextView(this).apply {
            text = "NIFTY 50 Options AI"
            textSize = 14f
            setTextColor(Color.WHITE)
        }
        tvLevels = TextView(this).apply {
            text = "Checking market status..."
            textSize = 12.5f
            setTextColor(Color.parseColor("#FACC15"))
            setPadding(0, 8, 0, 8)
        }
        tvReason = TextView(this).apply {
            text = ""
            textSize = 11.5f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 0, 0, 12)
        }

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val refreshBtn = Button(this).apply {
            text = "↻ Live"
            textSize = 11f
            setOnClickListener { fetchSignal(false) }
        }
        val testBtn = Button(this).apply {
            text = "Test Now"
            textSize = 11f
            setOnClickListener { fetchSignal(true) }
        }
        val closeBtn = Button(this).apply {
            text = "✕"
            textSize = 11f
            setOnClickListener { togglePopup() }
        }
        val blp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnRow.addView(refreshBtn, blp)
        btnRow.addView(testBtn, blp)
        btnRow.addView(closeBtn, blp)

        popup.addView(tvHeader)
        popup.addView(tvLevels)
        popup.addView(tvReason)
        popup.addView(btnRow)

        val width = (275 * resources.displayMetrics.density).toInt()
        popupParams = WindowManager.LayoutParams(
            width, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 140
        }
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
                val url = URL("http://127.0.0.1:8000/nifty-option-signal?force=$force")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 25_000
                val text = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(text)

                val alert = json.optBoolean("alert", false)
                val marketOpen = json.optBoolean("market_open", false)
                val colorName = json.optString("robot_color", "gray")
                val pick = json.optString("option_pick", "WAIT")
                val entry = json.optInt("entry", 0)
                val tr = json.optInt("tr", 0)
                val sl = json.optInt("sl", 0)
                val rsi = json.optDouble("rsi", 0.0)
                val reason = json.optString("ai_reason", "")
                val timeIst = json.optString("time_ist", "")

                val glowHex = when (colorName) {
                    "green" -> "#22C55E"
                    "red" -> "#EF4444"
                    "yellow" -> "#EAB308"
                    else -> "#64748B"
                }

                handler.post {
                    bubble.glowHex = glowHex
                    tvHeader.text = "$pick • $timeIst"
                    if (!marketOpen && !force) {
                        tvLevels.text = "Market Closed (Mon-Fri 9:15-3:30 IST)"
                        miniAlert.visibility = View.GONE
                    } else if (alert) {
                        tvLevels.text = "Entry: $entry | TR: $tr | SL: $sl | RSI: $rsi"
                        miniAlert.text = "$pick\nTR:$tr  SL:$sl"
                        (miniAlert.background as GradientDrawable).setStroke(2, Color.parseColor(glowHex))
                        miniAlert.visibility = View.VISIBLE
                    } else {
                        tvLevels.text = "Spot: $entry | RSI: $rsi | Wait"
                        miniAlert.visibility = View.GONE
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
