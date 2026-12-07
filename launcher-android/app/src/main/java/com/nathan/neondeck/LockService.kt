package com.nathan.neondeck

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import androidx.core.content.ContextCompat

/** Keeps a screen-off listener alive so the lock screen is already up when the phone wakes. */
class LockService : Service() {
    private var overlay: android.webkit.WebView? = null
    private val ui = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var ready = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF && LockState.enabled(c) && LockState.hasPin(c)) {
                LockState.setLocked(c, true)
                showOverlay()
            }
        }
    }

    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    fun showOverlay() {
        if (overlay != null) { overlay?.evaluateJavascript("window.onWake && onWake()", null); return }
        if (Build.VERSION.SDK_INT >= 23 && !Settings.canDrawOverlays(this)) { LockActivity.show(this); return }
        val wm = getSystemService(WINDOW_SERVICE) as android.view.WindowManager
        val loader = androidx.webkit.WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", androidx.webkit.WebViewAssetLoader.AssetsPathHandler(this)).build()
        val w = android.webkit.WebView(this)
        w.setBackgroundColor(0xFF050505.toInt())
        w.settings.javaScriptEnabled = true
        w.settings.domStorageEnabled = true
        w.addJavascriptInterface(Bridge(), "DeckLock")
        w.webViewClient = object : android.webkit.WebViewClient() {
            override fun shouldInterceptRequest(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): android.webkit.WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
        }
        val lp = android.view.WindowManager.LayoutParams(
            android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
            android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                or android.view.WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            android.graphics.PixelFormat.OPAQUE)
        if (Build.VERSION.SDK_INT >= 28) lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        ready = false
        try { wm.addView(w, lp); overlay = w } catch (e: Exception) { LockActivity.show(this); return }
        w.loadUrl("https://appassets.androidplatform.net/assets/lock.html")
        ui.postDelayed({ if (!ready) hideOverlay() }, 4000)   // failsafe: never trap the user
    }

    fun hideOverlay() {
        LockState.setLocked(this, false)
        val w = overlay ?: return
        overlay = null
        try { (getSystemService(WINDOW_SERVICE) as android.view.WindowManager).removeView(w) } catch (_: Exception) {}
        w.destroy()
        if (!LockState.enabled(this)) stopSelf()
    }

    inner class Bridge {
        @android.webkit.JavascriptInterface fun ready() { ready = true }
        @android.webkit.JavascriptInterface fun failed(why: String) {
            getSharedPreferences("lock", MODE_PRIVATE).edit().putString("lastError", why).apply()
            ui.post { if (!ready) hideOverlay() }
        }
        @android.webkit.JavascriptInterface fun check(pin: String): Boolean = LockState.check(this@LockService, pin)
        @android.webkit.JavascriptInterface fun unlock() { ui.post { hideOverlay() } }
        @android.webkit.JavascriptInterface fun hasPin(): Boolean = LockState.hasPin(this@LockService)
        @android.webkit.JavascriptInterface fun pinLength(): Int = LockState.pinLength(this@LockService)
        @android.webkit.JavascriptInterface fun insets(): String = "{\"top\":36,\"bottom\":24}"
        @android.webkit.JavascriptInterface fun battery(): String {
            val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val lvl = i?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val sc = i?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            return "{\"level\":" + (if (lvl >= 0) lvl * 100 / sc else -1) + "}"
        }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel("lock", "NEON//DECK lock", NotificationManager.IMPORTANCE_MIN))
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n: Notification = Notification.Builder(this, "lock").setContentTitle("NEON//DECK lock active")
            .setSmallIcon(R.drawable.ic_launcher).setContentIntent(pi).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) else startForeground(7, n)
        ContextCompat.registerReceiver(this, screen, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "preview") { LockState.setLocked(this, true); ui.post { showOverlay() } }
        return START_STICKY
    }
    override fun onDestroy() { try { unregisterReceiver(screen) } catch (_: Exception) {}; ui.post { hideOverlay() }; super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun preview(c: Context) {
            ContextCompat.startForegroundService(c, Intent(c, LockService::class.java).setAction("preview"))
        }
        fun sync(c: Context) {
            val i = Intent(c, LockService::class.java)
            if (LockState.enabled(c)) ContextCompat.startForegroundService(c, i) else c.stopService(i)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (LockState.enabled(c)) { LockState.setLocked(c, true); LockService.sync(c) }
    }
}
