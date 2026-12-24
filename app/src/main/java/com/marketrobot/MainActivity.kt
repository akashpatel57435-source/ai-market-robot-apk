package com.marketrobot

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(60, 120, 60, 60)
            setBackgroundColor(Color.parseColor("#0F172A"))
        }

        val title = TextView(this).apply {
            text = "🤖 AI Market Robot"
            textSize = 26f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 20)
        }

        val sub = TextView(this).apply {
            text = "Termux server chalu rakhein, phir Robot start karein."
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(0, 0, 0, 50)
        }

        val symbolInput = EditText(this).apply {
            setText("RELIANCE.NS")
            hint = "Stock symbol (e.g. TCS.NS)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#1E293B"))
            setPadding(36, 30, 36, 30)
        }

        val permBtn = Button(this).apply {
            text = "1. Allow Screen Overlay"
            setOnClickListener {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            }
        }

        val startBtn = Button(this).apply {
            text = "2. Start Floating Robot"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(
                        this@MainActivity,
                        "Pehle Overlay permission dein!",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@setOnClickListener
                }
                val symbol = symbolInput.text.toString().trim().uppercase()
                val intent = Intent(this@MainActivity, RobotOverlayService::class.java)
                intent.putExtra("symbol", symbol.ifEmpty { "RELIANCE.NS" })
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(intent)
                } else {
                    startService(intent)
                }
                Toast.makeText(this@MainActivity, "Robot screen par aa gaya!", Toast.LENGTH_SHORT).show()
            }
        }

        val stopBtn = Button(this).apply {
            text = "Stop Robot"
            setOnClickListener {
                stopService(Intent(this@MainActivity, RobotOverlayService::class.java))
            }
        }

        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 20, 0, 0) }

        layout.addView(title)
        layout.addView(sub)
        layout.addView(symbolInput, lp)
        layout.addView(permBtn, lp)
        layout.addView(startBtn, lp)
        layout.addView(stopBtn, lp)
        setContentView(layout)
    }
}
