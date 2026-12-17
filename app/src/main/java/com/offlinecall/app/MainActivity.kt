package com.offlinecall.app

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {

    private lateinit var statusText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(12, 18, 32)
        window.navigationBarColor = Color.rgb(12, 18, 32)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            setBackgroundColor(Color.rgb(12, 18, 32))
        }

        val logo = TextView(this).apply {
            text = "◉"
            textSize = 58f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(65, 220, 160))
        }

        val title = TextView(this).apply {
            text = "OFFLINE CALLER"
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
        }

        val subtitle = TextView(this).apply {
            text = "Talk nearby. No SIM. No Internet."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.LTGRAY)
            setPadding(0, 12, 0, 35)
        }

        statusText = TextView(this).apply {
            text = "●  Not connected"
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(255, 190, 90))
            setPadding(16, 18, 16, 18)
        }

        val createButton = Button(this).apply {
            text = "CREATE CALL ROOM"
            textSize = 15f
            setOnClickListener {
                statusText.text = "●  Ready to create a room"
            }
        }

        val joinButton = Button(this).apply {
            text = "JOIN CALL ROOM"
            textSize = 15f
            setOnClickListener {
                statusText.text = "●  Ready to find another phone"
            }
        }

        val info = TextView(this).apply {
            text = "PRIVATE TWO-PERSON CALLING\n\n" +
                "• Wi-Fi Direct connection\n" +
                "• No mobile network required\n" +
                "• Voice calling nearby\n" +
                "• Designed for Android 11+"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(12, 35, 12, 20)
            setLineSpacing(8f, 1f)
        }

        root.addView(logo)
        root.addView(title)
        root.addView(subtitle)
        root.addView(statusText)

        root.addView(createButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            58
        ).apply {
            bottomMargin = 14
        })

        root.addView(joinButton, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            58
        ))

        root.addView(info)

        setContentView(root)
    }
}
