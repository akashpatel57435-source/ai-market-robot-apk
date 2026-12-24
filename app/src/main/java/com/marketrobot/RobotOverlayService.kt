package com.marketrobot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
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

class RobotOverlayService : Service() {

    private lateinit var wm: WindowManager
    private lateinit var bubble: TextView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var popup: LinearLayout
    private lateinit var popupParams: WindowManager.LayoutParams
    private lateinit var tvTitle: TextView
    private lateinit var tvBody: TextView

    private val handler = Handler(Looper.getMainLooper())
    private var symbol = "RELIANCE.NS"
    private var popupVisible = false

    private val pollTask = object : Runnable {
        override fun run() {
            fetchAiIdea()
            handler.postDelayed(this, 60_000L)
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
        intent?.getStringExtra("symbol")?.let { symbol = it }
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
        return START_STICKY
    }

    private fun startForegroundNotif() {
        val channelId = "robot_channel"
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "AI Market Robot", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("AI Market Robot Active")
            .setContentText("Monitoring $symbol")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(1, notif)
        }
    }

    private fun circleDrawable(hex: String) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor(hex))
        setStroke(4, Color.WHITE)
    }

    private fun setupBubble() {
        bubble = TextView(this).apply {
            text = "🤖"
            textSize = 26f
            gravity = Gravity.CENTER
            background = circleDrawable("#475569")
        }

        val size = (58 * resources.displayMetrics.density).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        bubbleParams = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 300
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
            setPadding(36, 28, 36, 28)
            background = GradientDrawable().apply {
                cornerRadius = 28f
                setColor(Color.parseColor("#E60F172A"))
                setStroke(3, Color.parseColor("#38BDF8"))
            }
            visibility = View.GONE
        }

        tvTitle = TextView(this).apply {
            text = "$symbol • Loading..."
            textSize = 15f
            setTextColor(Color.WHITE)
        }
        tvBody = TextView(this).apply {
            text = "Data fetch ho raha hai..."
            textSize = 13f
            setTextColor(Color.parseColor("#E2E8F0"))
            setPadding(0, 12, 0, 16)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val refreshBtn = Button(this).apply {
            text = "Refresh"
            setOnClickListener {
                tvBody.text = "Refreshing..."
                fetchAiIdea()
            }
        }
        val closeBtn = Button(this).apply {
            text = "Hide"
            setOnClickListener { togglePopup() }
        }
        btnRow.addView(refreshBtn)
        btnRow.addView(closeBtn)

        popup.addView(tvTitle)
        popup.addView(tvBody)
        popup.addView(btnRow)

        val width = (300 * resources.displayMetrics.density).toInt()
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
            y = 180
        }
        wm.addView(popup, popupParams)
    }

    private fun togglePopup() {
        popupVisible = !popupVisible
        popup.visibility = if (popupVisible) View.VISIBLE else View.GONE
        if (popupVisible) fetchAiIdea()
    }

    private fun fetchAiIdea() {
        thread {
            try {
                val url = URL("http://127.0.0.1:8000/ai-idea/$symbol")
                val conn = url.openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 20_000
                val text = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(text)

                val price = json.optDouble("price", 0.0)
                val rsi = json.optDouble("rsi", 0.0)
                val indicator = json.optString("indicator", "WAIT")
                val colorName = json.optString("robot_color", "gray")
                val idea = json.optString("ai_idea", "No AI response")

                val hex = when (colorName) {
                    "green" -> "#16A34A"
                    "red" -> "#DC2626"
                    "yellow" -> "#CA8A04"
                    else -> "#475569"
                }

                handler.post {
                    bubble.background = circleDrawable(hex)
                    tvTitle.text = "$symbol • ₹$price"
                    tvBody.text = "RSI: $rsi ($indicator)\n\n$idea"
                }
            } catch (e: Exception) {
                handler.post {
                    bubble.background = circleDrawable("#475569")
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
