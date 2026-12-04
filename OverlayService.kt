package com.teleprompter.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.*
import android.util.TypedValue
import android.view.*
import android.widget.*
import java.io.File

class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var root: View? = null
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var scroll: ScrollView
    private lateinit var tv: TextView
    private lateinit var playBtn: Button
    private val handler = Handler(Looper.getMainLooper())
    private var playing = false
    private var touching = false
    private var posY = 0f
    private var lastNs = 0L
    private var speedDp = 40f      // dp per second
    private var textSp = 28f
    private var density = 1f

    private val ticker = object : Runnable {
        override fun run() {
            if (!playing) return
            val now = System.nanoTime()
            val dt = (now - lastNs) / 1e9f
            lastNs = now
            if (!touching) {
                posY += speedDp * density * dt
                val max = (tv.height - scroll.height).coerceAtLeast(0)
                if (posY >= max) { posY = max.toFloat(); scroll.scrollTo(0, posY.toInt()); setPlaying(false); return }
                scroll.scrollTo(0, posY.toInt())
            }
            handler.postDelayed(this, 16)
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (root == null) buildOverlay()
        else { tv.text = readScript(); scroll.scrollTo(0, 0); posY = 0f; setPlaying(false) }
        return START_NOT_STICKY
    }

    private fun readScript(): String {
        val f = File(filesDir, "script.txt"); return if (f.exists()) f.readText() else ""
    }

    private fun startForegroundCompat() {
        if (Build.VERSION.SDK_INT >= 26) {
            val ch = NotificationChannel("tp", "Teleprompter", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, "tp") else Notification.Builder(this))
            .setContentTitle("Teleprompter running")
            .setContentText("Floating teleprompter is active")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE))
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, 0x40000000) // SPECIAL_USE
        else startForeground(1, n)
    }

    private fun dp(v: Int) = (v * density).toInt()

    private fun buildOverlay() {
        density = resources.displayMetrics.density
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val sw = resources.displayMetrics.widthPixels

        val bg = GradientDrawable().apply { setColor(0xE6000000.toInt()); cornerRadius = dp(14).toFloat() }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = bg; clipToOutline = true }

        // ---- top bar: drag + close
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setBackgroundColor(0xFF2A2A2A.toInt()); gravity = Gravity.CENTER_VERTICAL }
        top.addView(TextView(this).apply {
            text = "⠿  Drag to move"; setTextColor(Color.LTGRAY); textSize = 13f; setPadding(dp(12), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        top.addView(TextView(this).apply {
            text = "✕"; setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER
            setOnClickListener { stopSelf() }
        }, LinearLayout.LayoutParams(dp(48), dp(40)))
        box.addView(top, LinearLayout.LayoutParams(-1, -2))

        // ---- script area
        tv = TextView(this).apply {
            text = readScript(); setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
            setPadding(dp(14), dp(10), dp(14), dp(10)); setLineSpacing(0f, 1.15f)
        }
        scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            addView(tv, FrameLayout.LayoutParams(-1, -2))
            // let user scroll manually; keep auto-scroll position in sync
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> touching = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        touching = false; posY = scrollY.toFloat(); lastNs = System.nanoTime()
                    }
                }
                false
            }
            addOnLayoutChangeListener { _, _, t, _, b, _, _, _, _ ->
                val h = b - t
                if (tv.paddingBottom != h) tv.setPadding(dp(14), dp(10), dp(14), h) // lets last line reach the top
            }
        }
        box.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // ---- controls row 1: play/pause, font -, font +
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(4), dp(8), 0) }
        playBtn = Button(this).apply { text = "▶ Start"; setOnClickListener { setPlaying(!playing) } }
        row1.addView(playBtn, LinearLayout.LayoutParams(0, dp(44), 1f))
        row1.addView(Button(this).apply { text = "A−"; setOnClickListener { setFont(textSp - 2f) } }, LinearLayout.LayoutParams(dp(56), dp(44)))
        row1.addView(Button(this).apply { text = "A+"; setOnClickListener { setFont(textSp + 2f) } }, LinearLayout.LayoutParams(dp(56), dp(44)))
        box.addView(row1, LinearLayout.LayoutParams(-1, -2))

        // ---- controls row 2: speed slider + resize handle
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), 0, 0, 0) }
        row2.addView(TextView(this).apply { text = "Speed"; setTextColor(Color.LTGRAY); textSize = 12f })
        val seek = SeekBar(this).apply {
            max = 200; progress = speedDp.toInt()   // 0..200 dp/sec
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { speedDp = p.toFloat() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        row2.addView(seek, LinearLayout.LayoutParams(0, dp(40), 1f))
        val grip = TextView(this).apply { text = "◢"; setTextColor(Color.WHITE); textSize = 24f; gravity = Gravity.CENTER }
        row2.addView(grip, LinearLayout.LayoutParams(dp(52), dp(40)))
        box.addView(row2, LinearLayout.LayoutParams(-1, -2))

        // ---- window params
        val type = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        params = WindowManager.LayoutParams((sw * 0.88).toInt(), dp(380), type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = (sw * 0.06).toInt(); y = dp(120)
        }

        // drag to move
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        top.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = params.x; oy = params.y }
                MotionEvent.ACTION_MOVE -> {
                    params.x = ox + (e.rawX - sx).toInt(); params.y = oy + (e.rawY - sy).toInt()
                    wm.updateViewLayout(box, params)
                }
            }
            true
        }
        // drag corner to resize
        var sw0 = 0; var sh0 = 0
        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; sw0 = params.width; sh0 = params.height }
                MotionEvent.ACTION_MOVE -> {
                    params.width = (sw0 + (e.rawX - sx).toInt()).coerceAtLeast(dp(220))
                    params.height = (sh0 + (e.rawY - sy).toInt()).coerceAtLeast(dp(220))
                    wm.updateViewLayout(box, params)
                }
            }
            true
        }
        root = box
        wm.addView(box, params)
    }

    private fun setFont(sp: Float) {
        textSp = sp.coerceIn(12f, 90f)
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
    }

    private fun setPlaying(p: Boolean) {
        playing = p
        playBtn.text = if (p) "⏸ Pause" else "▶ Start"
        if (p) {
            // restart from top if we already finished
            if (posY >= (tv.height - scroll.height).coerceAtLeast(0) && posY > 0) { posY = 0f; scroll.scrollTo(0, 0) }
            posY = scroll.scrollY.toFloat(); lastNs = System.nanoTime()
            handler.removeCallbacks(ticker); handler.post(ticker)
        } else handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        root?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        root = null
        super.onDestroy()
    }
}
