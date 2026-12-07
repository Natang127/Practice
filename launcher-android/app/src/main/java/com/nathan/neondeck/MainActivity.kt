package com.nathan.neondeck

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.concurrent.ConcurrentHashMap

class MainActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private val main = Handler(Looper.getMainLooper())
    private val iconCache = ConcurrentHashMap<String, ByteArray>()
    @Volatile private var battery = JSONObject().put("level", -1).put("charging", false)
    @Volatile private var insets = JSONObject().put("top", 0).put("bottom", 0)

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            iconCache.clear()
            js("window.onAppsChanged && onAppsChanged()")
        }
    }
    private val batReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val temp = i?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1
            battery = JSONObject().put("level", if (lvl >= 0) lvl * 100 / scale else -1).put("temp", temp)
                .put("charging", st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL)
            js("window.onBattery && onBattery($battery)")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler("/icon/") { path -> iconResponse(path) }
            .build()

        web = WebView(this)
        web.setBackgroundColor(0xFF07060B.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)
        }
        setContentView(web)

        ViewCompat.setOnApplyWindowInsetsListener(web) { _, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars())
            val d = resources.displayMetrics.density
            insets = JSONObject().put("top", (b.top / d).toInt()).put("bottom", (b.bottom / d).toInt())
            js("window.onInsets && onInsets($insets)")
            ins
        }

        web.loadUrl("https://appassets.androidplatform.net/assets/index.html")

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { js("window.goBack && goBack()") }
        })

        ContextCompat.registerReceiver(this, pkgReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }, ContextCompat.RECEIVER_EXPORTED)
        LockState.firstRun(this); LockService.sync(this)
        ContextCompat.registerReceiver(this, batReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(pkgReceiver); unregisterReceiver(batReceiver) } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        js("window.goHome && goHome()")
    }

    override fun onResume() {
        super.onResume()
        js("window.onResumeApp && onResumeApp()")
    }
    override fun onPause() { super.onPause(); js("window.onPauseApp && onPauseApp()") }

    private fun js(code: String) { main.post { if (::web.isInitialized) web.evaluateJavascript(code, null) } }

    private fun loadIcon(key: String): ByteArray? {
        val parts = key.split("/", limit = 2)
        if (parts.size != 2) return null
        val d: Drawable = try {
            packageManager.getActivityIcon(ComponentName(parts[0], parts[1]))
        } catch (_: Exception) {
            try { packageManager.getApplicationIcon(parts[0]) } catch (_: Exception) { return null }
        }
        return toPng(d)
    }

    private fun iconResponse(path: String): WebResourceResponse? {
        val key = Uri.decode(path.removeSuffix(".png"))
        val bytes = iconCache[key] ?: loadIcon(key)?.also { iconCache[key] = it } ?: return null
        return WebResourceResponse("image/png", null, ByteArrayInputStream(bytes))
    }

    private fun toPng(d: Drawable): ByteArray {
        val size = 144
        val bmp = if (d is BitmapDrawable && d.bitmap != null) Bitmap.createScaledBitmap(d.bitmap, size, size, true)
        else Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also {
            val c = Canvas(it); d.setBounds(0, 0, size, size); d.draw(c)
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        return out.toByteArray()
    }

    private fun start(i: Intent): Boolean = try {
        startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
    } catch (_: Exception) { false }

    inner class Bridge {
        @JavascriptInterface
        fun apps(): String {
            val pm = packageManager
            val res = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            val arr = JSONArray()
            res.filter { it.activityInfo.packageName != packageName }
                .map { Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name) }
                .sortedBy { it.first.lowercase() }
                .forEach { arr.put(JSONObject().put("label", it.first).put("pkg", it.second).put("cls", it.third)) }
            return arr.toString()
        }

        @JavascriptInterface fun battery(): String = battery.toString()
        @JavascriptInterface fun insets(): String = insets.toString()
        // ---- most-used apps (needs "Usage access" turned on for this app)
        @JavascriptInterface fun usageOk(): Boolean = try {
            val ao = getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
            @Suppress("DEPRECATION")
            ao.checkOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), packageName) == android.app.AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) { false }
        @JavascriptInterface fun requestUsage() { main.post {
            try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$packageName"))) }
            catch (_: Exception) { try { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } catch (_: Exception) {} }
        } }
        /** Packages sorted by time on screen over the last 14 days, most used first. */
        @JavascriptInterface fun topApps(): String {
            val arr = JSONArray()
            try {
                val um = getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
                val now = System.currentTimeMillis()
                um.queryAndAggregateUsageStats(now - 14L * 86_400_000L, now).values
                    .filter { it.totalTimeInForeground > 60_000 && it.packageName != packageName }
                    .sortedByDescending { it.totalTimeInForeground }
                    .forEach { arr.put(it.packageName) }
            } catch (_: Exception) {}
            return arr.toString()
        }
        // ---- own lock screen
        @JavascriptInterface fun lockEnabled(): Boolean = LockState.enabled(this@MainActivity)
        @JavascriptInterface fun lockHasPin(): Boolean = LockState.hasPin(this@MainActivity)
        @JavascriptInterface fun lockError(): String = getSharedPreferences("lock", MODE_PRIVATE).getString("lastError", "") ?: ""
        @JavascriptInterface fun overlayOk(): Boolean = Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(this@MainActivity)
        @JavascriptInterface fun requestOverlay() { start(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        @JavascriptInterface fun setLockEnabled(on: Boolean): Boolean {
            if (on && !LockState.hasPin(this@MainActivity)) return false
            LockState.setEnabled(this@MainActivity, on); main.post { LockService.sync(this@MainActivity) }; return true
        }
        @JavascriptInterface fun setLockPin(pin: String): Boolean {
            if (!Regex("^\\d{4,8}$").matches(pin)) return false
            LockState.setPin(this@MainActivity, pin); return true
        }
        @JavascriptInterface fun previewLock() { main.post { LockService.preview(this@MainActivity) } }
        @JavascriptInterface fun uptime(): Long = android.os.SystemClock.elapsedRealtime()

        // sets the LOCK screen wallpaper to a frame the page just painted (base64 JPEG)
        @JavascriptInterface
        fun setLockWallpaperB64(b64: String) {
            Thread {
                val ok = try {
                    val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                    android.app.WallpaperManager.getInstance(this@MainActivity)
                        .setStream(ByteArrayInputStream(bytes), null, true, android.app.WallpaperManager.FLAG_LOCK or android.app.WallpaperManager.FLAG_SYSTEM)
                    true
                } catch (_: Exception) { false }
                js("window.onLockSet && onLockSet($ok)")
            }.start()
        }

        @JavascriptInterface
        fun launch(pkg: String, cls: String): Boolean = start(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(ComponentName(pkg, cls))
                .addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        )

        @JavascriptInterface
        fun appInfo(pkg: String) { start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))) }

        @JavascriptInterface
        fun uninstall(pkg: String) { start(Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg"))) }

        @JavascriptInterface
        fun open(what: String): Boolean = when (what) {
            "settings" -> start(Intent(Settings.ACTION_SETTINGS))
            "home" -> start(Intent(Settings.ACTION_HOME_SETTINGS))
            "alarms" -> start(Intent("android.intent.action.SHOW_ALARMS"))
            "calendar" -> start(Intent(Intent.ACTION_VIEW).setData(Uri.parse("content://com.android.calendar/time")))
            "wallpaper" -> start(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
            "battery" -> start(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            "wifi" -> start(Intent(Settings.ACTION_WIFI_SETTINGS))
            "bluetooth" -> start(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            else -> false
        }

        @JavascriptInterface
        fun web(q: String) { start(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))) }

        @SuppressLint("WrongConstant")
        @JavascriptInterface
        fun notifications() {
            main.post {
                try {
                    val sbs = getSystemService("statusbar")
                    Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sbs)
                } catch (_: Exception) {}
            }
        }

        @JavascriptInterface
        fun buzz(strong: Boolean) {
            main.post {
                web.performHapticFeedback(if (strong) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.VIRTUAL_KEY)
            }
        }
    }
}
