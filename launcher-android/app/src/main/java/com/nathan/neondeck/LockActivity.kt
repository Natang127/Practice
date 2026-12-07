package com.nathan.neondeck

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject

/** NEON//DECK's own lock screen (cosmetic — not a replacement for Android's secure lock). */
class LockActivity : AppCompatActivity() {
    private lateinit var web: WebView
    @Volatile private var insets = JSONObject().put("top", 28).put("bottom", 20)
    @Volatile private var pageReady = false
    private val failsafe = Runnable { if (!pageReady) open() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web = WebView(this)
        web.setBackgroundColor(0xFF050505.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.addJavascriptInterface(Bridge(), "DeckLock")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
        }
        setContentView(web)
        ViewCompat.setOnApplyWindowInsetsListener(web) { _, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars()); val d = resources.displayMetrics.density
            insets = JSONObject().put("top", (b.top / d).toInt()).put("bottom", (b.bottom / d).toInt()); ins
        }
        web.webChromeClient = android.webkit.WebChromeClient()
        web.loadUrl("https://appassets.androidplatform.net/assets/lock.html")
        web.postDelayed(failsafe, 4000)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() {} })
    }

    override fun onResume() {
        super.onResume()
        if (!LockState.locked(this)) { finish(); return }
        web.evaluateJavascript("window.onWake && onWake()", null)
    }

    private fun open() {
        LockState.setLocked(this, false)
        finish()
        @Suppress("DEPRECATION") overridePendingTransition(0, 0)   // opens instantly
    }

    inner class Bridge {
        @JavascriptInterface fun ready() { pageReady = true }
        @JavascriptInterface fun failed(why: String) {
            getSharedPreferences("lock", MODE_PRIVATE).edit().putString("lastError", why).apply()
            runOnUiThread { if (!pageReady) open() }
        }
        @JavascriptInterface fun check(pin: String): Boolean = LockState.check(this@LockActivity, pin)
        @JavascriptInterface fun unlock() { runOnUiThread { open() } }
        @JavascriptInterface fun hasPin(): Boolean = LockState.hasPin(this@LockActivity)
        @JavascriptInterface fun pinLength(): Int = LockState.pinLength(this@LockActivity)
        @JavascriptInterface fun insets(): String = insets.toString()
        @JavascriptInterface fun battery(): String {
            val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val sc = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            return JSONObject().put("level", if (lvl >= 0) lvl * 100 / sc else -1)
                .put("charging", st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL).toString()
        }
    }

    companion object {
        fun show(c: Context) {
            c.startActivity(Intent(c, LockActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
    }
}
