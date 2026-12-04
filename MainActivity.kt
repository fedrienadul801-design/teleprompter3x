package com.teleprompter.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import android.graphics.Color
import java.io.File

class MainActivity : Activity() {
    private lateinit var input: EditText
    private val file get() = File(filesDir, "script.txt")

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density
        val pad = (16 * d).toInt()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(pad, pad * 2, pad, pad)
        }
        root.addView(TextView(this).apply { text = "Teleprompter"; textSize = 24f; setTextColor(Color.BLACK) })
        input = EditText(this).apply {
            hint = "Paste or type your script here (no limit)"
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            isSingleLine = false
            if (file.exists()) setText(file.readText())
        }
        root.addView(input, LinearLayout.LayoutParams(-1, 0, 1f))
        val btn = Button(this).apply { text = "START TELEPROMPTER"; setOnClickListener { start() } }
        root.addView(btn, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    private fun start() {
        val text = input.text.toString()
        if (text.isBlank()) { Toast.makeText(this, "Enter some text first", Toast.LENGTH_SHORT).show(); return }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow \"Display over other apps\", then press Start again", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        file.writeText(text)  // file instead of Intent extra => no size limit
        val i = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
        moveTaskToBack(true)
    }
}
