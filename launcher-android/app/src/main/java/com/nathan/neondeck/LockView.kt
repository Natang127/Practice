package com.nathan.neondeck

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Native breach-terminal lock: black ground, yellow frames, beige readouts, lime live column.
 *  Plain Android views only, so it always draws and always takes touches. */
class LockView(c: Context, private val onOpen: () -> Unit) : FrameLayout(c) {
    private val Y = Color.parseColor("#FCEE0A"); private val B = Color.parseColor("#E8E2CC")
    private val LIME = Color.parseColor("#C4F02A"); private val RED = Color.parseColor("#FF5F57")
    private val DIM = Color.parseColor("#8A8670"); private val BG = Color.parseColor("#050505")
    private val mono = Typeface.MONOSPACE
    private val bold = Typeface.create("sans-serif-condensed", Typeface.BOLD)
    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).toInt()

    private var entry = ""; private var attempts = 0
    private val len = LockState.pinLength(c).coerceIn(4, 8)
    private var codes = listOf<String>()
    private var liveCol = 0

    private val time = tv(76f, B, bold)
    private val date = tv(14f, DIM, mono)
    private val status = tv(12f, B, mono)
    private val bat = tv(12f, Y, mono)
    private val att = tv(12f, DIM, mono)
    private val msg = tv(13f, B, mono)
    private val bufRow = LinearLayout(c).apply { gravity = Gravity.CENTER }
    private val grid = GridLayout(c).apply { columnCount = 3 }
    private val hex = tv(11f, DIM, mono)
    private val ticker = object : Runnable { override fun run() { tick(); postDelayed(this, 1000) } }

    init {
        setBackgroundColor(BG)
        isClickable = true; isFocusable = true
        val col = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(44), dp(20), dp(28)) }

        // header: tag + node + battery. Hold the tag 3 s = emergency open (never trap the user).
        val hdr = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        val tag = tv(13f, Y, bold).apply {
            text = "CYBERPUNK OS"; letterSpacing = .14f
            background = frame(Y, 0); setPadding(dp(8), dp(3), dp(10), dp(3))
            setOnLongClickListener { postDelayed({ if (isPressed) onOpen() }, 2500); true }
        }
        hdr.addView(tag)
        hdr.addView(tv(12f, Y, mono).apply { text = "  ACCESS NODE 07" })
        hdr.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        hdr.addView(bat)
        col.addView(hdr)

        col.addView(time.apply { setPadding(0, dp(18), 0, 0) })
        col.addView(date.apply { letterSpacing = .08f })
        col.addView(status.apply { setPadding(0, dp(6), 0, 0) })
        col.addView(View(c), LinearLayout.LayoutParams(1, 0, 1f))

        // breach panel
        val panel = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL; background = frame(Y, Color.parseColor("#0C0B06"))
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val ph = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        ph.addView(tv(14f, Y, bold).apply { text = "ACCESS CODE"; letterSpacing = .12f })
        ph.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f)); ph.addView(att)
        panel.addView(ph)
        panel.addView(bufRow, LinearLayout.LayoutParams(-1, dp(44)).apply { topMargin = dp(10) })
        panel.addView(msg.apply { gravity = Gravity.CENTER; setPadding(0, dp(6), 0, dp(8)) })
        panel.addView(grid, LinearLayout.LayoutParams(-1, -2))
        val foot = LinearLayout(c).apply { setPadding(0, dp(8), 0, 0) }
        foot.addView(hex); foot.addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))
        foot.addView(tv(11f, DIM, mono).apply { text = "BUFFER // HEX" })
        panel.addView(foot)
        col.addView(panel)
        addView(col, LayoutParams(-1, -1))
        wake()
    }

    /** Hide status + nav bars so the lock owns the whole screen (a swipe only peeks them briefly). */
    fun hideBars() {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) windowInsetsController?.let {
                it.hide(android.view.WindowInsets.Type.systemBars())
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else @Suppress("DEPRECATION") { systemUiVisibility = SYSTEM_UI_FLAG_IMMERSIVE_STICKY or SYSTEM_UI_FLAG_FULLSCREEN or
                SYSTEM_UI_FLAG_HIDE_NAVIGATION or SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or SYSTEM_UI_FLAG_LAYOUT_STABLE }
        } catch (_: Exception) {}
    }
    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has) hideBars() }
    // back does nothing while locked
    override fun dispatchKeyEvent(e: android.view.KeyEvent): Boolean =
        if (e.keyCode == android.view.KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(e)

    override fun onAttachedToWindow() { super.onAttachedToWindow(); post(ticker); hideBars() }
    override fun onDetachedFromWindow() { removeCallbacks(ticker); super.onDetachedFromWindow() }

    /** Fresh codes every time the screen wakes. */
    fun wake() { entry = ""; deal(); keypad(); buf(false); say("ENTER CODE TO JACK IN", B); tick() }

    private fun deal() {
        val s = LinkedHashSet<String>()
        while (s.size < 10) s.add("%02X".format((Math.random() * 256).toInt()))
        codes = s.toList(); liveCol = (Math.random() * 3).toInt()
    }

    private fun keypad() {
        grid.removeAllViews()
        val order = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "CLR", "0", "DEL")
        val w = (resources.displayMetrics.widthPixels - dp(40 + 28 + 24)) / 3
        order.forEachIndexed { i, k ->
            val num = k.length == 1
            val live = num && i % 3 == liveCol
            val cell = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = frame(if (live) LIME else Color.parseColor("#4A4630"), if (live) Color.parseColor("#141A05") else 0)
                addView(tv(22f, if (num) (if (live) LIME else B) else Y, bold).apply { text = if (num) codes[k.toInt()] else k; gravity = Gravity.CENTER })
                addView(tv(10f, DIM, mono).apply { text = if (num) k else if (k == "CLR") "FLUSH" else "BACK"; gravity = Gravity.CENTER })
                isClickable = true
                setOnClickListener { performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); key(k) }
            }
            grid.addView(cell, GridLayout.LayoutParams().apply {
                width = w; height = dp(62); setMargins(dp(4), dp(4), dp(4), dp(4))
            })
        }
    }

    private fun key(k: String) {
        when (k) {
            "CLR" -> { entry = ""; buf(false) }
            "DEL" -> { entry = entry.dropLast(1); buf(false) }
            else -> {
                if (entry.length >= len) return
                entry += k; say("DECRYPTING...", B); buf(false)
                if (entry.length == len) {
                    if (LockState.check(context, entry)) { onOpen(); return }      // opens instantly
                    attempts++; att.text = "ATTEMPTS $attempts"; say("ACCESS DENIED // RETRY", RED); buf(true)
                    postDelayed({ entry = ""; deal(); keypad(); buf(false) }, 380)
                }
            }
        }
    }

    private fun buf(bad: Boolean) {
        bufRow.removeAllViews()
        for (i in 0 until len) {
            val on = i < entry.length
            bufRow.addView(tv(16f, if (bad) RED else LIME, bold).apply {
                text = if (on) codes[entry[i].digitToInt()] else ""; gravity = Gravity.CENTER
                background = frame(if (bad) RED else if (on) LIME else Color.parseColor("#4A4630"), 0)
            }, LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
    }

    private fun say(t: String, color: Int) { msg.text = t; msg.setTextColor(color) }

    private fun tick() {
        val now = Date()
        time.text = SimpleDateFormat("h:mm", Locale.US).format(now)
        date.text = SimpleDateFormat("EEE MMM dd", Locale.US).format(now).uppercase() + "   PUEBLO // SECTOR 07"
        hex.text = "0x%04X".format((System.currentTimeMillis() / 997 % 65536).toInt())
        val i = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        if (lvl >= 0) bat.text = "${lvl * 100 / sc}%"
        val w = context.getSharedPreferences("lock", Context.MODE_PRIVATE).getString("atmos", null)
        status.text = "LINK ONLINE" + (if (w != null) "   //   $w" else "")
    }

    private fun tv(sp: Float, color: Int, tf: Typeface) = TextView(context).apply {
        textSize = sp; setTextColor(color); typeface = tf; includeFontPadding = false
    }

    private fun frame(stroke: Int, fill: Int) = GradientDrawable().apply {
        setColor(fill); setStroke(dp(1).coerceAtLeast(1), stroke)
    }

    // faint scanlines over everything
    private val scan = Paint().apply { color = Color.argb(10, 255, 255, 255) }
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        var y = 0f; while (y < height) { canvas.drawRect(0f, y, width.toFloat(), y + 1, scan); y += 3 * d }
    }
}
