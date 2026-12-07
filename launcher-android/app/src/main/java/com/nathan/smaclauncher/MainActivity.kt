package com.nathan.smaclauncher

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors
import kotlin.math.abs

data class App(val label: String, val pkg: String, val cls: String, val icon: Drawable) {
    val key get() = "$pkg/$cls"
}

class MainActivity : AppCompatActivity() {

    private val accents = listOf(
        "Vermilion" to 0xFFFF4A1C.toInt(), "Ice" to 0xFF9FD8FF.toInt(), "Lime" to 0xFFB6F23A.toInt(),
        "Gold" to 0xFFFFC83D.toInt(), "Pink" to 0xFFFF5FA2.toInt(), "White" to 0xFFFFFFFF.toInt()
    )

    private lateinit var prefs: SharedPreferences
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var all: List<App> = emptyList()
    private lateinit var root: FrameLayout
    private lateinit var home: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var clock: TextClock
    private lateinit var date: TextClock
    private lateinit var battery: TextView
    private lateinit var pinnedGrid: RecyclerView
    private lateinit var dock: LinearLayout
    private lateinit var search: EditText
    private lateinit var drawerGrid: RecyclerView
    private lateinit var pinnedAdapter: AppAdapter
    private lateinit var drawerAdapter: AppAdapter
    private lateinit var gestures: GestureDetector
    private var drawerOpen = false
    private var showHidden = false

    private val accent get() = prefs.getInt("accent", accents[0].second)
    private val cols get() = prefs.getInt("cols", 4)
    private fun list(k: String) = prefs.getString(k, "")!!.split("|").filter { it.isNotBlank() }
    private fun saveList(k: String, v: List<String>) = prefs.edit().putString(k, v.joinToString("|")).apply()

    private val dp = { v: Int -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt() }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = loadApps()
    }
    private val batReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            val lvl = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val st = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
            if (lvl >= 0) battery.text = "${lvl * 100 / scale}%" + if (charging) "  ⚡" else ""
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("smac", MODE_PRIVATE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, ins ->
            val b = ins.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = ins.getInsets(WindowInsetsCompat.Type.ime())
            home.setPadding(dp(22), b.top + dp(28), dp(22), b.bottom + dp(14))
            drawer.setPadding(dp(14), b.top + dp(14), dp(14), maxOf(b.bottom, ime.bottom) + dp(8))
            ins
        }
        gestures = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val dy = e2.y - (e1?.y ?: e2.y)
                val dx = e2.x - (e1?.x ?: e2.x)
                if (abs(dy) < abs(dx) || abs(dy) < dp(60)) return false
                if (!drawerOpen) {
                    if (dy < 0) openDrawer() else expandNotifications()
                    return true
                } else if (dy > 0 && !drawerGrid.canScrollVertically(-1)) {
                    closeDrawer(); return true
                }
                return false
            }
        })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (drawerOpen) closeDrawer() }
        })
        ContextCompat.registerReceiver(this, pkgReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED); addDataScheme("package")
        }, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(this, batReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        loadApps()
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(pkgReceiver); unregisterReceiver(batReceiver) } catch (_: Exception) {}
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (drawerOpen) closeDrawer()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (::gestures.isInitialized && gestures.onTouchEvent(ev)) {
            ev.action = MotionEvent.ACTION_CANCEL
            super.dispatchTouchEvent(ev)
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    // ---------- UI ----------
    @SuppressLint("ClickableViewAccessibility")
    private fun buildUi() {
        root = FrameLayout(this)

        home = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x66000000, 0x00000000, 0x00000000, 0x88000000.toInt()))
        }
        clock = TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            setTextColor(Color.WHITE); textSize = 76f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            setShadowLayer(12f, 0f, 2f, 0x66000000)
            setOnClickListener { launchIntent(Intent("android.intent.action.SHOW_ALARMS")) }
        }
        date = TextClock(this).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, MMMM d"
            textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            setShadowLayer(8f, 0f, 1f, 0x66000000)
            setOnClickListener {
                launchIntent(Intent(Intent.ACTION_VIEW).setData(Uri.parse("content://com.android.calendar/time")))
            }
        }
        battery = TextView(this).apply {
            setTextColor(0xCCFFFFFF.toInt()); textSize = 14f
            setShadowLayer(8f, 0f, 1f, 0x66000000)
        }
        home.addView(clock); home.addView(date); home.addView(battery)

        pinnedAdapter = AppAdapter(true)
        pinnedGrid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, cols)
            adapter = pinnedAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        home.addView(pinnedGrid, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(28) })

        val swipeHint = TextView(this).apply {
            text = "swipe up for apps  ·  long-press for settings"
            setTextColor(0x99FFFFFF.toInt()); textSize = 12f; gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, dp(10))
        }
        home.addView(swipeHint)

        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(28).toFloat(); setColor(0x40FFFFFF) }
        }
        home.addView(dock, LinearLayout.LayoutParams(-1, -2))
        home.setOnLongClickListener { homeMenu(it); true }
        // long-press on empty space inside the pinned grid opens the home menu too
        val emptyPress = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onLongPress(e: MotionEvent) {
                if (pinnedGrid.findChildViewUnder(e.x, e.y) == null) homeMenu(pinnedGrid)
            }
        })
        pinnedGrid.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean { emptyPress.onTouchEvent(e); return false }
        })

        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEE0D0F14.toInt())
            visibility = View.GONE
        }
        search = EditText(this).apply {
            hint = "Search apps"
            setHintTextColor(0x88FFFFFF.toInt()); setTextColor(Color.WHITE); textSize = 17f
            isSingleLine = true; imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(18), dp(14), dp(18), dp(14))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) = refreshDrawer()
            })
            setOnEditorActionListener { _, id, ev ->
                if (id == EditorInfo.IME_ACTION_GO || ev?.keyCode == KeyEvent.KEYCODE_ENTER) {
                    drawerAdapter.items.firstOrNull()?.let { launch(it) } ?: webSearch(text.toString())
                    true
                } else false
            }
        }
        drawer.addView(search, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        drawerAdapter = AppAdapter(false)
        drawerGrid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, cols)
            adapter = drawerAdapter
        }
        drawer.addView(drawerGrid, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(home, FrameLayout.LayoutParams(-1, -1))
        root.addView(drawer, FrameLayout.LayoutParams(-1, -1))
        applyAccent()
    }

    private fun applyAccent() {
        date.setTextColor(accent)
        search.background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat(); setColor(0x22FFFFFF); setStroke(dp(2), accent)
        }
        search.highlightColor = accent
    }

    // ---------- Data ----------
    private fun loadApps() {
        io.execute {
            val pm = packageManager
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val res = pm.queryIntentActivities(intent, 0)
                .filter { it.activityInfo.packageName != packageName }
                .map { App(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name, it.loadIcon(pm)) }
                .sortedBy { it.label.lowercase() }
            main.post {
                all = res
                if (!prefs.contains("dock")) seedDefaults()
                refreshAll()
            }
        }
    }

    private fun seedDefaults() {
        fun find(vararg words: String) = all.firstOrNull { a -> words.any { a.label.equals(it, true) } }?.key
        val d = listOfNotNull(find("Phone"), find("Messages"), find("Chrome", "Internet", "Samsung Internet"), find("Camera"))
        saveList("dock", d)
        val p = listOfNotNull(find("Claude"), find("Pleco"), find("Spotify"), find("Instagram"), find("YouTube"), find("Settings"))
        saveList("pinned", p)
    }

    private fun byKey(k: String) = all.firstOrNull { it.key == k }

    private fun refreshAll() {
        (pinnedGrid.layoutManager as GridLayoutManager).spanCount = cols
        (drawerGrid.layoutManager as GridLayoutManager).spanCount = cols
        pinnedAdapter.items = list("pinned").mapNotNull { byKey(it) }
        pinnedAdapter.notifyDataSetChanged()
        buildDock()
        refreshDrawer()
    }

    private fun refreshDrawer() {
        val q = search.text.toString().trim().lowercase()
        val hidden = list("hidden").toSet()
        var items = all.filter { showHidden || it.key !in hidden }
        if (q.isNotEmpty()) {
            items = items.filter { it.label.lowercase().contains(q) || initials(it.label).startsWith(q) }
                .sortedBy { if (it.label.lowercase().startsWith(q)) 0 else 1 }
        }
        drawerAdapter.items = items
        drawerAdapter.notifyDataSetChanged()
    }

    private fun initials(s: String) = s.split(" ", "-").filter { it.isNotEmpty() }.joinToString("") { it.first().lowercase() }

    private fun buildDock() {
        dock.removeAllViews()
        val apps = list("dock").mapNotNull { byKey(it) }
        if (apps.isEmpty()) {
            dock.addView(TextView(this).apply {
                text = "Long-press any app → Add to dock"; setTextColor(0xAAFFFFFF.toInt()); textSize = 13f
                setPadding(dp(8), dp(14), dp(8), dp(14))
            })
            return
        }
        apps.forEach { a ->
            val iv = ImageView(this).apply {
                setImageDrawable(a.icon)
                contentDescription = a.label
                setPadding(dp(6), dp(6), dp(6), dp(6))
                setOnClickListener { launch(a) }
                setOnLongClickListener { appMenu(it, a, "dock"); true }
            }
            dock.addView(iv, LinearLayout.LayoutParams(0, dp(62), 1f))
        }
    }

    // ---------- Actions ----------
    private fun launch(a: App) {
        try {
            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(ComponentName(a.pkg, a.cls))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
            bump(a.key)
        } catch (e: Exception) {
            toast("Couldn't open ${a.label}")
        }
        if (drawerOpen) main.postDelayed({ closeDrawer() }, 300)
    }

    private fun bump(k: String) {
        prefs.edit().putInt("use:$k", prefs.getInt("use:$k", 0) + 1).apply()
    }

    private fun launchIntent(i: Intent) {
        try { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { toast("No app for that") }
    }

    private fun webSearch(q: String) {
        if (q.isBlank()) return
        launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))))
        closeDrawer()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    @SuppressLint("WrongConstant")
    private fun expandNotifications() {
        try {
            val sbs = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sbs)
        } catch (_: Exception) {}
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        search.setText("")
        drawer.visibility = View.VISIBLE
        drawer.translationY = root.height * 0.25f
        drawer.alpha = 0f
        drawer.animate().translationY(0f).alpha(1f).setDuration(200).start()
        drawerGrid.scrollToPosition(0)
        if (prefs.getBoolean("autoKb", false)) {
            search.requestFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search, 0)
        }
    }

    private fun closeDrawer() {
        if (!drawerOpen) return
        drawerOpen = false
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
        drawer.animate().translationY(root.height * 0.25f).alpha(0f).setDuration(180)
            .withEndAction { drawer.visibility = View.GONE }.start()
    }

    private fun appMenu(anchor: View, a: App, where: String) {
        val pm = PopupMenu(this, anchor)
        val pinned = list("pinned"); val docked = list("dock"); val hidden = list("hidden")
        val m = pm.menu
        if (a.key in pinned) m.add(0, 1, 0, "Remove from home") else m.add(0, 2, 0, "Pin to home")
        if (a.key in docked) m.add(0, 3, 0, "Remove from dock") else if (docked.size < 5) m.add(0, 4, 0, "Add to dock")
        if (where == "home" && pinned.indexOf(a.key) > 0) m.add(0, 9, 0, "Move left")
        if (where == "home" && pinned.indexOf(a.key) in 0 until pinned.size - 1) m.add(0, 10, 0, "Move right")
        if (where == "drawer") { if (a.key in hidden) m.add(0, 5, 0, "Unhide") else m.add(0, 6, 0, "Hide from drawer") }
        m.add(0, 7, 0, "App info")
        m.add(0, 8, 0, "Uninstall")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> saveList("pinned", pinned - a.key)
                2 -> saveList("pinned", pinned + a.key)
                3 -> saveList("dock", docked - a.key)
                4 -> saveList("dock", docked + a.key)
                5 -> saveList("hidden", hidden - a.key)
                6 -> saveList("hidden", hidden + a.key)
                7 -> launchIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${a.pkg}")))
                8 -> launchIntent(Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}")))
                9, 10 -> {
                    val l = pinned.toMutableList(); val i = l.indexOf(a.key); val j = if (it.itemId == 9) i - 1 else i + 1
                    l[i] = l[j].also { l[j] = l[i] }; saveList("pinned", l)
                }
            }
            refreshAll(); true
        }
        pm.show()
    }

    private fun homeMenu(anchor: View) {
        val pm = PopupMenu(this, anchor, Gravity.CENTER)
        val m = pm.menu
        val name = accents.firstOrNull { it.second == accent }?.first ?: "Custom"
        m.add(0, 1, 0, "Accent color: $name")
        m.add(0, 2, 0, "Grid: $cols columns (tap to switch)")
        m.add(0, 3, 0, if (prefs.getBoolean("autoKb", false)) "Keyboard on swipe-up: ON" else "Keyboard on swipe-up: OFF")
        m.add(0, 4, 0, if (showHidden) "Hide hidden apps" else "Show hidden apps")
        m.add(0, 5, 0, "Change wallpaper")
        m.add(0, 6, 0, "Set as default home app")
        m.add(0, 7, 0, "Phone settings")
        pm.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> {
                    val i = accents.indexOfFirst { a -> a.second == accent }
                    prefs.edit().putInt("accent", accents[(i + 1) % accents.size].second).apply(); applyAccent()
                }
                2 -> { prefs.edit().putInt("cols", if (cols == 4) 5 else 4).apply(); refreshAll() }
                3 -> prefs.edit().putBoolean("autoKb", !prefs.getBoolean("autoKb", false)).apply()
                4 -> { showHidden = !showHidden; refreshDrawer() }
                5 -> launchIntent(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper"))
                6 -> launchIntent(Intent(Settings.ACTION_HOME_SETTINGS))
                7 -> launchIntent(Intent(Settings.ACTION_SETTINGS))
            }
            true
        }
        pm.show()
    }

    // ---------- Adapter ----------
    inner class AppAdapter(private val isHome: Boolean) : RecyclerView.Adapter<AppAdapter.VH>() {
        var items: List<App> = emptyList()

        inner class VH(val box: LinearLayout, val icon: ImageView, val label: TextView) : RecyclerView.ViewHolder(box)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val box = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                isClickable = true; isFocusable = true
                val ta = parent.context.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless))
                background = ta.getDrawable(0); ta.recycle()
            }
            val iv = ImageView(parent.context)
            box.addView(iv, LinearLayout.LayoutParams(dp(54), dp(54)))
            val tv = TextView(parent.context).apply {
                setTextColor(Color.WHITE); textSize = 12f; maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                setShadowLayer(6f, 0f, 1f, 0xAA000000.toInt())
                setPadding(0, dp(6), 0, 0)
            }
            box.addView(tv, LinearLayout.LayoutParams(-1, -2))
            return VH(box, iv, tv)
        }

        override fun onBindViewHolder(h: VH, pos: Int) {
            val a = items[pos]
            h.icon.setImageDrawable(a.icon)
            h.label.text = a.label
            h.box.alpha = if (!isHome && a.key in list("hidden")) 0.45f else 1f
            h.box.setOnClickListener { launch(a) }
            h.box.setOnLongClickListener { appMenu(it, a, if (isHome) "home" else "drawer"); true }
        }

        override fun getItemCount() = items.size
    }
}
