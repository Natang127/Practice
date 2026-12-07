package com.nathan.tidy

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.math.abs

class AppEntry(
    val key: String,
    val pkg: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val info: ApplicationInfo,
) {
    var icon: Drawable? = null
    var score = 0.0
}

class GroupView(val id: Int, val name: String, val color: Int, val apps: List<AppEntry>)

class Snapshot(
    val groups: List<GroupView>,
    val dock: List<AppEntry>,
    val suggested: List<AppEntry>,
    val opens: Int,
)

sealed class Row {
    class Header(val id: String, val title: String, val count: Int, val color: Int,
                 val collapsed: Boolean, val collapsible: Boolean, val groupId: Int? = null) : Row()
    class App(val e: AppEntry) : Row()
    class Folder(val g: GroupView) : Row()
    class Back(val g: GroupView) : Row()
    class Note(val text: String, val action: (() -> Unit)?) : Row()
}

class SquareFrame(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

class MainActivity : Activity() {

    companion object {
        const val SURFACE = 0xFF141518.toInt()
        const val SURFACE2 = 0xFF1C1E22.toInt()
        const val TEXT = 0xFFEDEDED.toInt()
        const val SUB = 0xFF8A8F98.toInt()
        const val ACCENT = 0xFF7CE7FF.toInt()
        const val DIALOG = android.R.style.Theme_DeviceDefault_Dialog_Alert
        val PALETTE = intArrayOf(
            0xFFFF5C8A.toInt(), 0xFF7CE7FF.toInt(), 0xFFFFC94A.toInt(), 0xFF4ADE80.toInt(),
            0xFFB57BFF.toInt(), 0xFFFF9F43.toInt(), 0xFF5B9DFF.toInt(), 0xFF3DDC97.toInt(),
            0xFFF472B6.toInt(), 0xFF38BDF8.toInt(), 0xFFFF6B4A.toInt(), 0xFF9EF0C9.toInt(),
        )
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var la: LauncherApps
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val iconCache = ConcurrentHashMap<String, Drawable>()
    private val collator: Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

    // background-thread state
    private lateinit var learner: Learner
    private var layout: Layout? = null
    private val featCache = HashMap<String, Map<String, Double>>()
    private val layoutFile by lazy { File(filesDir, "layout.json") }

    // main-thread state
    private var apps: List<AppEntry> = emptyList()
    private var snap = Snapshot(emptyList(), emptyList(), emptyList(), 0)
    private var loaded = false
    private var usageGranted = false
    private var openFolder: Int? = null
    private var query = ""
    private var drawerOpen = false
    private var firstLoad = true
    private val headerPos = HashMap<String, Int>()

    // views
    private lateinit var root: FrameLayout
    private lateinit var homeLayer: LinearLayout
    private lateinit var setupBox: LinearLayout
    private lateinit var suggestLabel: TextView
    private lateinit var suggestRow: LinearLayout
    private lateinit var dock: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var list: RecyclerView
    private lateinit var glm: GridLayoutManager
    private lateinit var adapter: Adapter
    private lateinit var search: EditText
    private lateinit var subtitle: TextView
    private lateinit var modeBtn: TextView
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var chipRow: LinearLayout
    private var insetTop = 0
    private var insetBottom = 0

    // ---------- prefs ----------
    private val sortUsage get() = prefs.getString("sort", "usage") == "usage"
    private val folders get() = prefs.getBoolean("folders", false)
    private val cols get() = prefs.getInt("cols", 4)
    private val allOnHome get() = prefs.getBoolean("allOnHome", false)
    private val hidden: Set<String> get() = prefs.getStringSet("hidden", emptySet())!!.toSet()
    private val collapsed: Set<String> get() = prefs.getStringSet("collapsed", emptySet())!!.toSet()
    private val pinned: List<String> get() = prefs.getString("pinned", "")!!.split(',').filter { it.isNotEmpty() }

    private fun dp(v: Number) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun rounded(color: Int, radius: Number, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)
    private fun ripple(radius: Number) = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, rounded(0xFFFFFFFF.toInt(), radius))
    private fun TextView.shadow() = setShadowLayer(10f, 0f, 1f, 0xAA000000.toInt())

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String, u: UserHandle) = changed(p)
        override fun onPackageAdded(p: String, u: UserHandle) = changed(p)
        override fun onPackageChanged(p: String, u: UserHandle) = changed(p)
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = p.forEach { changed(it) }
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = p.forEach { changed(it) }
    }

    private fun changed(pkg: String) {
        iconCache.keys.removeAll { it.startsWith("$pkg/") }
        exec.execute { featCache.remove(pkg) }
        refresh()
    }

    // ---------- lifecycle ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("tidy", MODE_PRIVATE)
        la = getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps
        learner = Learner(File(filesDir, "learner.json"))
        exec.execute { learner.load(); layout = Layout.load(layoutFile) }

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION

        buildUi()
        la.registerCallback(callback, main)
        applyHomeMode(animate = false)
        rebuild()
    }

    override fun onDestroy() {
        la.unregisterCallback(callback)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onStop() {
        super.onStop()
        // coming back to the launcher should land on home, not a half-scrolled drawer
        if (query.isNotEmpty()) search.setText("")
        openFolder = null
        if (!allOnHome && drawerOpen) closeDrawer(animate = false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            if (query.isNotEmpty()) search.setText("")
            openFolder = null
            hideKeyboard()
            if (!allOnHome && drawerOpen) closeDrawer(animate = true) else { rebuild(); list.scrollToPosition(0) }
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            query.isNotEmpty() -> search.setText("")
            openFolder != null -> { openFolder = null; rebuild(); list.scrollToPosition(0) }
            drawerOpen && !allOnHome -> closeDrawer(animate = true)
            else -> list.smoothScrollToPosition(0)  // we're the home screen: nowhere to go back to
        }
    }

    // ---------- gestures: swipe up = all apps, swipe down = close / notifications ----------
    private var listAtTopOnDown = true
    private val gestures by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                val start = e1 ?: return false
                val dy = e2.rawY - start.rawY
                if (abs(vy) < abs(vx) * 1.2f) return false
                if (!drawerOpen && vy < -700 && dy < -dp(50)) { openDrawer(); return true }
                if (drawerOpen && !allOnHome && vy > 700 && dy > dp(70) && listAtTopOnDown) { closeDrawer(true); return true }
                if (!drawerOpen && vy > 700 && dy > dp(50)) { expandNotifications(); return true }
                return false
            }

            override fun onLongPress(e: MotionEvent) {
                if (!drawerOpen && e.rawY < resources.displayMetrics.heightPixels * 0.7f) showMenu()
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) listAtTopOnDown = !list.canScrollVertically(-1)
        gestures.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    private fun expandNotifications() {
        runCatching {
            @Suppress("WrongConstant")
            val sb = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
        }
    }

    private fun openDrawer() {
        if (drawerOpen) return
        drawerOpen = true
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = root.height * 0.12f
        drawer.animate().alpha(1f).translationY(0f).setDuration(230).start()
        homeLayer.animate().alpha(0f).setDuration(160).start()
        list.scrollToPosition(0)
    }

    private fun closeDrawer(animate: Boolean) {
        if (!drawerOpen) return
        drawerOpen = false
        hideKeyboard()
        if (animate) {
            drawer.animate().alpha(0f).translationY(root.height * 0.12f).setDuration(200)
                .withEndAction { if (!drawerOpen) drawer.visibility = View.GONE }.start()
            homeLayer.animate().alpha(1f).setDuration(220).start()
        } else {
            drawer.animate().cancel(); homeLayer.animate().cancel()
            drawer.visibility = View.GONE; homeLayer.alpha = 1f
        }
    }

    private fun applyHomeMode(animate: Boolean) {
        if (allOnHome) {
            drawerOpen = true
            drawer.visibility = View.VISIBLE; drawer.alpha = 1f; drawer.translationY = 0f
            drawer.setBackgroundColor(0xC8000000.toInt())
            homeLayer.visibility = View.GONE
        } else {
            homeLayer.visibility = View.VISIBLE
            drawer.setBackgroundColor(0xF2050506.toInt())
            drawerOpen = true; closeDrawer(animate)
        }
    }

    // ---------- UI ----------
    private fun buildUi() {
        root = FrameLayout(this)

        // ===== home layer: clock, suggestions, learned dock =====
        homeLayer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val clock = TextClock(this).apply {
            format12Hour = "h:mm"; format24Hour = "HH:mm"
            setTextColor(0xFFFFFFFF.toInt()); textSize = 64f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); shadow()
            setOnClickListener { runCatching { startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) } }
        }
        val date = TextClock(this).apply {
            format12Hour = "EEEE, MMMM d"; format24Hour = "EEEE, MMMM d"
            setTextColor(0xDDFFFFFF.toInt()); textSize = 15f; shadow()
            setPadding(dp(4), 0, 0, 0)
        }
        homeLayer.addView(clock); homeLayer.addView(date)
        setupBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(18), 0, 0) }
        homeLayer.addView(setupBox)
        homeLayer.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        suggestLabel = TextView(this).apply {
            text = "RIGHT NOW"; setTextColor(0xCCFFFFFF.toInt()); textSize = 11f; letterSpacing = 0.14f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); shadow()
            setPadding(dp(6), 0, 0, dp(6))
        }
        homeLayer.addView(suggestLabel)
        suggestRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        homeLayer.addView(suggestRow)
        dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(0x55000000, 28)
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        homeLayer.addView(dock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(16) })
        homeLayer.addView(TextView(this).apply {
            text = "︿"; gravity = Gravity.CENTER; setTextColor(0xAAFFFFFF.toInt()); textSize = 16f; shadow()
            setPadding(0, dp(8), 0, 0)
            setOnClickListener { openDrawer() }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(homeLayer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // ===== drawer: everything, organized =====
        drawer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(14), dp(12), dp(6))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "Apps"; setTextColor(TEXT); textSize = 30f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD); letterSpacing = -0.02f
        })
        subtitle = TextView(this).apply { setTextColor(SUB); textSize = 12.5f; text = "Looking at your apps…" }
        titles.addView(subtitle)
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        modeBtn = iconButton("▦") {
            prefs.edit().putBoolean("folders", !folders).apply()
            openFolder = null; rebuild(); list.scrollToPosition(0)
        }
        top.addView(modeBtn)
        top.addView(iconButton("⋯") { showMenu() })
        drawer.addView(top)

        search = EditText(this).apply {
            hint = "Search apps"
            setHintTextColor(SUB); setTextColor(TEXT); textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = rounded(SURFACE, 16)
            setPadding(dp(18), dp(13), dp(18), dp(13))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    rebuild(); list.scrollToPosition(0)
                }
            })
            setOnEditorActionListener { _, _, _ ->
                (adapter.rows.firstOrNull { it is Row.App } as? Row.App)?.let { launch(it.e) }
                true
            }
        }
        drawer.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(10), dp(16), dp(4))
        })

        chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
        chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(chipRow) }
        drawer.addView(chipScroll)

        adapter = Adapter()
        glm = GridLayoutManager(this, cols * 3)
        glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = when (adapter.rows.getOrNull(position)) {
                is Row.App -> 3
                is Row.Folder -> cols
                else -> glm.spanCount
            }
        }
        list = RecyclerView(this).apply {
            layoutManager = glm
            adapter = this@MainActivity.adapter
            clipToPadding = false
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
                }
            })
        }
        drawer.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        root.setOnApplyWindowInsetsListener { _, ins ->
            @Suppress("DEPRECATION")
            run { insetTop = ins.systemWindowInsetTop; insetBottom = ins.systemWindowInsetBottom }
            homeLayer.setPadding(dp(20), insetTop + dp(40), dp(20), insetBottom + dp(14))
            drawer.setPadding(0, insetTop, 0, 0)
            list.setPadding(dp(8), dp(4), dp(8), insetBottom + dp(28))
            ins
        }
        setContentView(root)
    }

    private fun iconButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label; setTextColor(TEXT); textSize = 20f
        gravity = Gravity.CENTER
        background = rounded(SURFACE, 14)
        layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) }
        setOnClickListener { onClick() }
    }

    private fun hideKeyboard() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    // ---------- home rendering ----------
    private fun homeCell(e: AppEntry, label: Boolean) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = ripple(18)
        setPadding(dp(2), dp(6), dp(2), dp(6))
        addView(ImageView(this@MainActivity).apply { setImageDrawable(e.icon) }, LinearLayout.LayoutParams(dp(54), dp(54)))
        if (label) addView(TextView(this@MainActivity).apply {
            text = e.label; setTextColor(0xFFFFFFFF.toInt()); textSize = 11.5f; shadow()
            gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(6), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setOnClickListener { launch(e) }
        setOnLongClickListener { appMenu(e); true }
    }

    private fun setupCard(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; setTextColor(TEXT); textSize = 13.5f
        background = rounded(0xCC111214.toInt(), 16, alpha(ACCENT, 0x66))
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(10) }
        setOnClickListener { onClick() }
    }

    private fun isDefaultHome() = packageManager.resolveActivity(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
    )?.activityInfo?.packageName == packageName

    private fun renderHome() {
        setupBox.removeAllViews()
        if (!isDefaultHome()) setupBox.addView(setupCard("Make Tidy your home app → then swipe up anywhere for your organized apps") { openHomeSettings() })
        if (!usageGranted) setupBox.addView(setupCard("Let Tidy learn from what you open (Usage access) → it reorganizes itself around your habits") { openUsageSettings() })

        suggestRow.removeAllViews()
        val sug = snap.suggested.take(cols)
        suggestLabel.visibility = if (sug.isEmpty()) View.GONE else View.VISIBLE
        sug.forEach { suggestRow.addView(homeCell(it, true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
        repeat(cols - sug.size) { if (sug.isNotEmpty()) suggestRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f)) }

        dock.removeAllViews()
        val d = snap.dock.take(cols)
        dock.visibility = if (d.isEmpty()) View.GONE else View.VISIBLE
        d.forEach { dock.addView(homeCell(it, false), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)) }
    }

    // ---------- data (background thread) ----------
    private fun refresh(force: Boolean = false, mutate: ((Layout) -> Unit)? = null) {
        exec.execute {
            val granted = hasUsageAccess()
            val list = runCatching { loadApps() }.getOrNull() ?: return@execute
            if (granted) runCatching { syncUsage(list) }
            val now = System.currentTimeMillis()
            list.forEach { it.score = learner.score(it.pkg, now) }

            val feats = HashMap<String, Map<String, Double>>()
            list.forEach { e -> feats.getOrPut(e.pkg) { featCache.getOrPut(e.pkg) { Knowledge.features(e.pkg, e.label, e.info) } } }

            layout?.let { lay -> mutate?.invoke(lay) }
            val res = Organizer.organize(feats, learner, layout, force, now)
            layout = res.layout
            res.layout.save(layoutFile)
            learner.save()
            val s = buildSnapshot(list, res.layout, now, granted)

            main.post {
                apps = list; usageGranted = granted; snap = s
                val wasFirst = firstLoad
                loaded = true; firstLoad = false
                rebuild(); renderHome()
                if (force) Toast.makeText(this, "Reorganized — ${res.moved} apps moved", Toast.LENGTH_SHORT).show()
                else if (res.rebuilt && res.moved > 0 && !wasFirst)
                    Toast.makeText(this, "Tidy adapted to your habits — ${res.moved} apps regrouped", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadApps(): List<AppEntry> {
        val me = packageName
        val out = ArrayList<AppEntry>()
        for (user in la.profiles) {
            for (lai in la.getActivityList(null, user)) {
                val cn = lai.componentName
                if (cn.packageName == me) continue
                val key = cn.flattenToShortString() + "@" + user.hashCode()
                val label = lai.label?.toString()?.trim().orEmpty().ifEmpty { cn.packageName }
                val e = AppEntry(key, cn.packageName, label, cn, user, lai.applicationInfo)
                e.icon = iconCache.getOrPut(key) { lai.getBadgedIcon(0) }
                out.add(e)
            }
        }
        return out
    }

    /** Pulls in every app you opened (from anywhere, not just Tidy) since the last check. */
    private fun syncUsage(list: List<AppEntry>) {
        val usm = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val from = if (learner.lastSync == 0L) now - 14L * 24 * 3600 * 1000 else learner.lastSync
        val pkgs = list.map { it.pkg }.toHashSet()
        val events = usm.queryEvents(from, now)
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == 1 /* ACTIVITY_RESUMED */ && e.packageName in pkgs) learner.record(e.packageName, e.timeStamp)
        }
        learner.lastSync = now
    }

    private fun hasUsageAccess(): Boolean = runCatching {
        val ops = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private fun buildSnapshot(list: List<AppEntry>, lay: Layout, now: Long, granted: Boolean): Snapshot {
        val hid = hidden
        val col = Collator.getInstance().apply { strength = Collator.PRIMARY }
        val byPkg = list.groupBy { it.pkg }
        val learned = learner.total > 0
        val az = Comparator<AppEntry> { a, b -> col.compare(a.label, b.label) }
        val inGroup = if (sortUsage && learned) compareByDescending<AppEntry> { it.score }.then(az) else az

        var groups = lay.groups.map { g ->
            GroupView(g.id, g.name, PALETTE[g.id % PALETTE.size],
                g.apps.flatMap { byPkg[it].orEmpty() }.filter { it.pkg !in hid }.sortedWith(inGroup))
        }.filter { it.apps.isNotEmpty() }
        // most-used groups float up; "More" always sinks to the bottom
        if (learned) groups = groups.sortedByDescending { g -> g.apps.sumOf { it.score } }
        groups = groups.sortedBy { if (it.name == "More") 1 else 0 }

        val visible = list.filter { it.pkg !in hid }.distinctBy { it.pkg }
        val vByPkg = visible.associateBy { it.pkg }
        val n = cols
        val dockList = ArrayList<AppEntry>()
        pinned.mapNotNull { vByPkg[it] }.forEach { if (dockList.size < n) dockList.add(it) }
        visible.filter { it.score > 0.3 && it !in dockList }.sortedByDescending { it.score }
            .forEach { if (dockList.size < n) dockList.add(it) }
        if (dockList.size < n) {
            listOf(
                Intent(Intent.ACTION_DIAL),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_GALLERY),
            ).forEach { i ->
                val p = runCatching { packageManager.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName }.getOrNull()
                val e = p?.let { vByPkg[it] }
                if (e != null && e !in dockList && dockList.size < n) dockList.add(e)
            }
        }

        val suggested = visible.filter { it !in dockList }
            .map { it to learner.hourScore(it.pkg, now) }
            .filter { it.second > 0.6 }
            .sortedByDescending { it.second }
            .take(n).map { it.first }

        return Snapshot(groups, dockList, suggested, learner.total)
    }

    private fun groupNameOf(pkg: String) = snap.groups.firstOrNull { g -> g.apps.any { it.pkg == pkg } }?.name

    private fun searchApps(q: String): List<AppEntry> {
        val needle = q.lowercase().trim()
        val gName = HashMap<String, String>()
        snap.groups.forEach { g -> g.apps.forEach { gName[it.pkg] = g.name.lowercase() } }
        fun score(e: AppEntry): Int {
            val l = e.label.lowercase()
            val words = l.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            return when {
                l == needle -> 0
                l.startsWith(needle) -> 1
                words.any { it.startsWith(needle) } -> 2
                l.contains(needle) -> 3
                words.size > 1 && words.joinToString("") { it.take(1) }.startsWith(needle) -> 4
                gName[e.pkg]?.startsWith(needle) == true -> 5
                e.pkg.lowercase().contains(needle) -> 6
                else -> 99
            }
        }
        return apps.map { it to score(it) }.filter { it.second < 99 }
            .sortedWith(compareBy<Pair<AppEntry, Int>> { it.second }.thenByDescending { it.first.score }
                .thenComparator { a, b -> collator.compare(a.first.label, b.first.label) })
            .map { it.first }
    }

    // ---------- drawer rows ----------
    private fun rebuild() {
        val rows = ArrayList<Row>()
        headerPos.clear()
        val q = query.trim()
        val col = collapsed
        modeBtn.text = if (folders) "☰" else "▦"
        if (glm.spanCount != cols * 3) glm.spanCount = cols * 3

        fun section(id: String, title: String, items: List<AppEntry>, color: Int, gid: Int? = null) {
            val isCol = id in col
            headerPos[id] = rows.size
            rows += Row.Header(id, title, items.size, color, isCol, true, gid)
            if (!isCol) items.forEach { rows += Row.App(it) }
        }

        val groups = snap.groups
        when {
            !loaded -> rows += Row.Note("Looking at your apps…", null)
            q.isNotEmpty() -> {
                val res = searchApps(q)
                rows += Row.Header("results", if (res.isEmpty()) "No matches" else "Results", res.size, ACCENT, false, false)
                res.forEach { rows += Row.App(it) }
            }
            else -> {
                if (!usageGranted && snap.opens < 30)
                    rows += Row.Note("Allow usage access so Tidy can learn from everything you open  →") { openUsageSettings() }
                val f = openFolder?.let { id -> groups.firstOrNull { it.id == id } }
                if (f != null) {
                    rows += Row.Back(f)
                    f.apps.forEach { rows += Row.App(it) }
                } else {
                    openFolder = null
                    if (allOnHome && snap.suggested.isNotEmpty()) section("now", "Right now", snap.suggested, 0xFFFFFFFF.toInt())
                    if (folders) {
                        if (rows.any { it is Row.Header }) rows += Row.Header("groups", "Groups", groups.size, SUB, false, false)
                        groups.forEach { rows += Row.Folder(it) }
                    } else {
                        groups.forEach { g -> section("g${g.id}", g.name, g.apps, g.color, g.id) }
                    }
                }
            }
        }

        val hidCount = apps.count { it.pkg in hidden }
        val vis = apps.size - hidCount
        subtitle.text = when {
            !loaded -> "Looking at your apps…"
            else -> buildString {
                append("$vis apps · ${groups.size} groups")
                if (snap.opens > 0) append(" · learned from ${snap.opens} opens")
                if (hidCount > 0) append(" · $hidCount hidden")
            }
        }

        chipRow.removeAllViews()
        val showChips = loaded && q.isEmpty() && !folders && openFolder == null && groups.isNotEmpty()
        chipScroll.visibility = if (showChips) View.VISIBLE else View.GONE
        if (showChips) groups.forEach { g ->
            chipRow.addView(TextView(this).apply {
                text = g.name; textSize = 12.5f; setTextColor(TEXT)
                background = rounded(SURFACE, 20, alpha(g.color, 0x66))
                setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(8) }
                setOnClickListener {
                    val id = "g${g.id}"
                    if (id in collapsed) toggleCollapsed(id)
                    headerPos[id]?.let { glm.scrollToPositionWithOffset(it, 0) }
                }
            })
        }

        adapter.rows = rows
        @Suppress("NotifyDataSetChanged")
        adapter.notifyDataSetChanged()
    }

    private fun toggleCollapsed(id: String) {
        val s = collapsed.toMutableSet()
        if (!s.remove(id)) s.add(id)
        prefs.edit().putStringSet("collapsed", s).apply()
        rebuild()
    }

    // ---------- actions ----------
    private fun launch(e: AppEntry) {
        try {
            la.startMainActivity(e.component, e.user, null, null)
        } catch (t: Throwable) {
            Toast.makeText(this, "Couldn't open ${e.label}", Toast.LENGTH_SHORT).show()
            return
        }
        // without usage access, Tidy still learns from the opens that go through it
        if (!usageGranted) {
            val now = System.currentTimeMillis()
            exec.execute { learner.record(e.pkg, now); learner.save() }
        }
    }

    private fun openUsageSettings() { runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) } }
    private fun openHomeSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    private fun appMenu(e: AppEntry) {
        val isPinned = e.pkg in pinned
        val opts = listOf(
            if (isPinned) "Unpin from dock" else "Pin to dock",
            "Move to group…  (now: ${groupNameOf(e.pkg) ?: "—"})",
            "Hide from drawer",
            "App info",
            "Uninstall",
        )
        AlertDialog.Builder(this, DIALOG)
            .setTitle(e.label)
            .setItems(opts.toTypedArray()) { _, which ->
                when (which) {
                    0 -> {
                        val p = pinned.toMutableList()
                        if (isPinned) p.remove(e.pkg) else p.add(e.pkg)
                        prefs.edit().putString("pinned", p.joinToString(",")).apply(); refresh()
                    }
                    1 -> moveDialog(e)
                    2 -> {
                        prefs.edit().putStringSet("hidden", hidden + e.pkg).apply(); refresh()
                        Toast.makeText(this, "${e.label} hidden — still findable in search", Toast.LENGTH_SHORT).show()
                    }
                    3 -> runCatching { la.startAppDetailsActivity(e.component, e.user, null, null) }
                    4 -> runCatching { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}"))) }
                }
            }.show()
    }

    private fun moveDialog(e: AppEntry) {
        val groups = snap.groups
        val names = groups.map { it.name } + listOf("＋ New group…", "↺ Let Tidy decide")
        AlertDialog.Builder(this, DIALOG)
            .setTitle("Move ${e.label} to")
            .setItems(names.toTypedArray()) { _, which ->
                when {
                    which < groups.size -> {
                        val gid = groups[which].id
                        refresh(mutate = { lay -> lay.byId(gid)?.let { lay.move(e.pkg, it) } })
                    }
                    which == groups.size -> askText("New group name", "") { name ->
                        refresh(mutate = { lay -> lay.move(e.pkg, lay.newGroup(name)) })
                    }
                    else -> refresh(force = true, mutate = { lay -> lay.locked.remove(e.pkg) })
                }
            }.show()
    }

    private fun groupMenu(gid: Int) {
        val g = snap.groups.firstOrNull { it.id == gid } ?: return
        AlertDialog.Builder(this, DIALOG)
            .setTitle(g.name)
            .setItems(arrayOf("Rename", "Reorganize everything now")) { _, which ->
                when (which) {
                    0 -> askText("Rename group", g.name) { newName ->
                        refresh(mutate = { lay -> lay.byId(gid)?.let { it.name = newName; it.custom = true } })
                    }
                    1 -> refresh(force = true)
                }
            }.show()
    }

    private fun askText(title: String, initial: String, onOk: (String) -> Unit) {
        val input = EditText(this).apply {
            setText(initial); setSelection(initial.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setTextColor(TEXT)
        }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(input) }
        AlertDialog.Builder(this, DIALOG)
            .setTitle(title).setView(box)
            .setPositiveButton("OK") { _, _ -> input.text.toString().trim().takeIf { it.isNotEmpty() }?.let(onOk) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMenu() {
        hideKeyboard()
        val hidCount = apps.count { it.pkg in hidden }
        val items = listOf(
            "Reorganize now (re-learn groups)",
            "Sort inside groups:  " + if (sortUsage) "Most used" else "A → Z",
            "Drawer layout:  " + if (folders) "Folders" else "Sections",
            "Home screen:  " + if (allOnHome) "All apps on home" else "Clean (swipe up for apps)",
            "Columns:  $cols",
            "Hidden apps ($hidCount)",
            "Usage access:  " + if (usageGranted) "Allowed" else "Tap to allow",
            "Default home app:  " + if (isDefaultHome()) "Tidy ✓" else "Tap to set",
            "Expand all groups",
            "Reset learning",
        )
        AlertDialog.Builder(this, DIALOG)
            .setTitle("Tidy")
            .setItems(items.toTypedArray()) { _, which ->
                val ed = prefs.edit()
                when (which) {
                    0 -> refresh(force = true)
                    1 -> { ed.putString("sort", if (sortUsage) "az" else "usage").apply(); refresh() }
                    2 -> { ed.putBoolean("folders", !folders).apply(); openFolder = null; rebuild() }
                    3 -> { ed.putBoolean("allOnHome", !allOnHome).apply(); applyHomeMode(true); rebuild() }
                    4 -> { ed.putInt("cols", if (cols == 4) 5 else 4).apply(); refresh() }
                    5 -> hiddenDialog()
                    6 -> openUsageSettings()
                    7 -> openHomeSettings()
                    8 -> { ed.remove("collapsed").apply(); rebuild() }
                    9 -> AlertDialog.Builder(this, DIALOG)
                        .setTitle("Reset learning?")
                        .setMessage("Forgets your usage history and rebuilds the groups from scratch. Your hidden and pinned apps stay.")
                        .setPositiveButton("Reset") { _, _ ->
                            exec.execute { learner.clear(); learner.save(); layout = null; layoutFile.delete() }
                            refresh(force = true)
                        }
                        .setNegativeButton("Cancel", null).show()
                }
            }.show()
    }

    private fun hiddenDialog() {
        val hid = hidden
        val list = apps.filter { it.pkg in hid }.distinctBy { it.pkg }.sortedWith { a, b -> collator.compare(a.label, b.label) }
        if (list.isEmpty()) {
            Toast.makeText(this, "No hidden apps. Long-press any app to hide it.", Toast.LENGTH_SHORT).show(); return
        }
        AlertDialog.Builder(this, DIALOG)
            .setTitle("Tap to unhide")
            .setItems(list.map { it.label }.toTypedArray()) { _, which ->
                prefs.edit().putStringSet("hidden", hid - list[which].pkg).apply(); refresh()
            }.show()
    }

    // ---------- adapter ----------
    private class VH(v: View) : RecyclerView.ViewHolder(v)

    private inner class Adapter : RecyclerView.Adapter<VH>() {
        var rows: List<Row> = emptyList()
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = when (rows[position]) {
            is Row.Header -> 0
            is Row.App -> 1
            is Row.Folder -> 2
            is Row.Back -> 3
            is Row.Note -> 4
        }
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = VH(when (viewType) {
            0 -> makeHeader()
            1 -> makeApp()
            2 -> makeFolder()
            3 -> makeBack()
            else -> makeNote()
        })
        override fun onBindViewHolder(h: VH, position: Int) {
            when (val r = rows[position]) {
                is Row.Header -> bindHeader(h.itemView as LinearLayout, r)
                is Row.App -> bindApp(h.itemView as LinearLayout, r.e)
                is Row.Folder -> bindFolder(h.itemView as LinearLayout, r.g)
                is Row.Back -> bindBack(h.itemView as LinearLayout, r.g)
                is Row.Note -> bindNote(h.itemView as TextView, r)
            }
        }
    }

    private fun lp(h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)

    private fun makeHeader() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = lp()
        setPadding(dp(14), dp(20), dp(14), dp(8))
        addView(View(this@MainActivity), LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(10) })
        addView(TextView(this@MainActivity).apply {
            setTextColor(TEXT); textSize = 12f; letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        addView(TextView(this@MainActivity).apply { setTextColor(SUB); textSize = 12f; setPadding(dp(8), 0, 0, 0) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(TextView(this@MainActivity).apply { setTextColor(SUB); textSize = 14f })
    }

    private fun bindHeader(v: LinearLayout, r: Row.Header) {
        v.getChildAt(0).background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(r.color) }
        (v.getChildAt(1) as TextView).text = r.title.uppercase()
        (v.getChildAt(2) as TextView).text = if (r.count > 0) r.count.toString() else ""
        (v.getChildAt(3) as TextView).text = if (!r.collapsible) "" else if (r.collapsed) "▸" else "▾"
        if (r.collapsible) v.setOnClickListener { toggleCollapsed(r.id) } else v.setOnClickListener(null)
        val gid = r.groupId
        if (gid != null) v.setOnLongClickListener { groupMenu(gid); true } else v.setOnLongClickListener(null)
        v.isClickable = r.collapsible
    }

    private fun makeApp() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = lp()
        setPadding(dp(4), dp(10), dp(4), dp(10))
        background = ripple(16)
        addView(ImageView(this@MainActivity), LinearLayout.LayoutParams(dp(54), dp(54)))
        addView(TextView(this@MainActivity).apply {
            setTextColor(TEXT); gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(7), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun bindApp(v: LinearLayout, e: AppEntry) {
        val iv = v.getChildAt(0) as ImageView
        val size = dp(if (cols >= 5) 48 else 54)
        iv.layoutParams = (iv.layoutParams as LinearLayout.LayoutParams).apply { width = size; height = size }
        iv.setImageDrawable(e.icon)
        (v.getChildAt(1) as TextView).apply { text = e.label; textSize = if (cols >= 5) 11f else 11.5f }
        v.setOnClickListener { launch(e) }
        v.setOnLongClickListener { appMenu(e); true }
    }

    private fun makeFolder() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = lp()
        setPadding(dp(8), dp(8), dp(8), dp(12))
        val sq = SquareFrame(this@MainActivity)
        val grid = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }
        repeat(2) {
            val row = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
            repeat(2) {
                row.addView(ImageView(this@MainActivity).apply { adjustViewBounds = true },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        sq.addView(grid, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(sq, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(TextView(this@MainActivity).apply {
            setTextColor(TEXT); textSize = 13f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setPadding(dp(4), dp(8), 0, 0)
        })
        addView(TextView(this@MainActivity).apply { setTextColor(SUB); textSize = 11.5f; setPadding(dp(4), dp(1), 0, 0) })
    }

    private fun bindFolder(v: LinearLayout, g: GroupView) {
        val sq = v.getChildAt(0) as FrameLayout
        sq.background = rounded(SURFACE, 24, alpha(g.color, 0x55))
        val grid = sq.getChildAt(0) as LinearLayout
        var i = 0
        for (rr in 0 until 2) {
            val row = grid.getChildAt(rr) as LinearLayout
            for (cc in 0 until 2) {
                val iv = row.getChildAt(cc) as ImageView
                val app = g.apps.getOrNull(i++)
                iv.setImageDrawable(app?.icon)
                iv.visibility = if (app != null) View.VISIBLE else View.INVISIBLE
            }
        }
        (v.getChildAt(1) as TextView).text = g.name
        (v.getChildAt(2) as TextView).text = "${g.apps.size} app" + if (g.apps.size == 1) "" else "s"
        v.setOnClickListener { openFolder = g.id; rebuild(); list.scrollToPosition(0) }
        v.setOnLongClickListener { groupMenu(g.id); true }
    }

    private fun makeBack() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = lp()
        setPadding(dp(10), dp(14), dp(14), dp(10))
        addView(TextView(this@MainActivity).apply { text = "‹"; textSize = 26f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(36), dp(40)))
        addView(TextView(this@MainActivity).apply {
            setTextColor(TEXT); textSize = 20f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        addView(TextView(this@MainActivity).apply { setTextColor(SUB); textSize = 14f; setPadding(dp(10), 0, 0, 0) })
    }

    private fun bindBack(v: LinearLayout, g: GroupView) {
        (v.getChildAt(0) as TextView).setTextColor(g.color)
        (v.getChildAt(1) as TextView).text = g.name
        (v.getChildAt(2) as TextView).text = g.apps.size.toString()
        v.setOnClickListener { openFolder = null; rebuild(); list.scrollToPosition(0) }
        v.setOnLongClickListener { groupMenu(g.id); true }
    }

    private fun makeNote() = TextView(this).apply {
        layoutParams = lp().apply { setMargins(dp(8), dp(10), dp(8), dp(4)) }
        textSize = 13f
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(SURFACE2, 14)
    }

    private fun bindNote(v: TextView, r: Row.Note) {
        v.text = r.text
        v.setTextColor(if (r.action != null) ACCENT else SUB)
        val a = r.action
        if (a != null) v.setOnClickListener { a() } else v.setOnClickListener(null)
    }
}
