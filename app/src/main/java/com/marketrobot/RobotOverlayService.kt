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
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.abs

class Robot3DView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var glowHex: String = "#38BDF8"
        set(value) {
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = h * 0.54f
        val r = w * 0.36f
        val glowColor = Color.parseColor(glowHex)

        paint.shader = RadialGradient(
            cx, cy, w * 0.49f,
            intArrayOf(Color.argb(130, Color.red(glowColor), Color.green(glowColor), Color.blue(glowColor)), Color.TRANSPARENT),
            floatArrayOf(0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, w * 0.49f, paint)

        paint.shader = null
        paint.color = Color.parseColor("#CBD5E1")
        paint.strokeWidth = w * 0.055f
        canvas.drawLine(cx, cy - r * 0.9f, cx, h * 0.13f, paint)
        paint.color = glowColor
        canvas.drawCircle(cx, h * 0.12f, w * 0.075f, paint)

        paint.shader = RadialGradient(
            cx - r * 0.32f, cy - r * 0.32f, r * 1.35f,
            intArrayOf(Color.WHITE, Color.parseColor("#CBD5E1"), Color.parseColor("#475569"), Color.parseColor("#1E293B")),
            floatArrayOf(0f, 0.35f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, paint)

        paint.shader = null
        paint.color = Color.parseColor("#0B1120")
        val visor = RectF(cx - r * 0.72f, cy - r * 0.32f, cx + r * 0.72f, cy + r * 0.28f)
        canvas.drawRoundRect(visor, r * 0.28f, r * 0.28f, paint)

        paint.color = glowColor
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
    private lateinit var popup: LinearLayout
    private lateinit var popupParams: WindowManager.LayoutParams
    private lateinit var tvHeader: TextView
    private lateinit var tvBody: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var popupVisible = false

    private val pollTask = object : Runnable {
        override fun run() {
            fetchNiftyScan()
            handler.postDelayed(this, 120_000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotif()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        setupBubble()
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
                NotificationChannel(channelId, "3D AI Nifty Robot", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("3D AI Nifty Robot Active")
            .setContentText("Scanning Nifty 50 BUY / AVOID setups")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, notif)
        }
    }

    private fun setupBubble() {
        bubble = Robot3DView(this)
        val size = (46 * resources.displayMetrics.density).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        bubbleParams = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 260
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
                    wm.updateViewLayout(bubble, bubbleParams)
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
    }

    private fun setupPopup() {
        popup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 22, 28, 22)
            background = GradientDrawable().apply {
                cornerRadius = 26f
                setColor(Color.parseColor("#F00F172A"))
                setStroke(2, Color.parseColor("#38BDF8"))
            }
            visibility = View.GONE
        }

        tvHeader = TextView(this).apply {
            text = "🤖 Nifty 50 AI Scanner"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 8)
        }

        val scroll = ScrollView(this)
        tvBody = TextView(this).apply {
            text = "Nifty 50 scan ho raha hai..."
            textSize = 12f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 4, 0, 12)
        }
        scroll.addView(tvBody)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val refreshBtn = Button(this).apply {
            text = "↻ Scan Again"
            textSize = 11f
            setOnClickListener {
                tvBody.text = "Nifty 50 AI scan chal raha hai..."
                fetchNiftyScan()
            }
        }
        val closeBtn = Button(this).apply {
            text = "✕ Hide"
            textSize = 11f
            setOnClickListener { togglePopup() }
        }
        val blp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnRow.addView(refreshBtn, blp)
        btnRow.addView(closeBtn, blp)

        popup.addView(tvHeader)
        popup.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            (210 * resources.displayMetrics.density).toInt()
        ))
        popup.addView(btnRow)

        val width = (280 * resources.displayMetrics.density).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        popupParams = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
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
        if (popupVisible) fetchNiftyScan()
    }

    private fun fetchNiftyScan() {
        thread {
            try {
                val url = URL("http://127.0.0.1:8000/nifty50-scan")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 30_000
                val text = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(text)

                val colorName = json.optString("robot_color", "yellow")
                val buys = json.optInt("buy_count", 0)
                val avoids = json.optInt("avoid_count", 0)
                val aiPick = json.optString("ai_pick", "No AI output")

                val glowHex = when (colorName) {
                    "green" -> "#22C55E"
                    "red" -> "#EF4444"
                    "yellow" -> "#EAB308"
                    else -> "#38BDF8"
                }

                handler.post {
                    bubble.glowHex = glowHex
                    tvHeader.text = "Nifty 50 • 🟢$buys Buy | 🔴$avoids Avoid"
                    tvBody.text = aiPick
                }
            } catch (e: Exception) {
                handler.post {
                    bubble.glowHex = "#64748B"
                    tvBody.text = "Termux server se connect nahi hua:\n${e.message}"
                }
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(pollTask)
        if (::bubble.isInitialized) wm.removeView(bubble)
        if (::popup.isInitialized) wm.removeView(popup)
        super.onDestroy()
    }
}
