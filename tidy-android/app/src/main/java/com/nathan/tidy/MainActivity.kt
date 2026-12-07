package com.nathan.tidy

import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class AppEntry(
    val key: String,
    val pkg: String,
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    val info: ApplicationInfo,
    val auto: Cat,
) {
    var icon: Drawable? = null
    var usage: Long = 0
}

sealed class Row {
    class Header(val id: String, val title: String, val count: Int, val color: Int,
                 val collapsed: Boolean, val collapsible: Boolean) : Row()
    class App(val e: AppEntry) : Row()
    class Folder(val cat: Cat, val apps: List<AppEntry>) : Row()
    class Back(val cat: Cat, val count: Int) : Row()
    class Note(val text: String, val action: (() -> Unit)?) : Row()
}

class SquareFrame(ctx: Context) : FrameLayout(ctx) {
    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, w)
}

class MainActivity : Activity() {

    companion object {
        const val BG = 0xFF000000.toInt()
        const val SURFACE = 0xFF111214.toInt()
        const val SURFACE2 = 0xFF1A1C20.toInt()
        const val TEXT = 0xFFEDEDED.toInt()
        const val SUB = 0xFF8A8F98.toInt()
        const val ACCENT = 0xFF7CE7FF.toInt()
        const val DIALOG = android.R.style.Theme_DeviceDefault_Dialog_Alert
    }

    private lateinit var prefs: SharedPreferences
    private lateinit var la: LauncherApps
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val iconCache = ConcurrentHashMap<String, Drawable>()
    private val collator: Collator = Collator.getInstance().apply { strength = Collator.PRIMARY }

    private var apps: List<AppEntry> = emptyList()
    private var loaded = false
    private var usageGranted = false
    private var openFolder: Cat? = null
    private var query = ""
    private var isHome = false
    private val headerPos = HashMap<String, Int>()

    private lateinit var list: RecyclerView
    private lateinit var glm: GridLayoutManager
    private lateinit var adapter: Adapter
    private lateinit var search: EditText
    private lateinit var subtitle: TextView
    private lateinit var modeBtn: TextView
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var chipRow: LinearLayout

    // ---------- prefs ----------
    private val sortUsage get() = prefs.getString("sort", "usage") == "usage"
    private val folders get() = prefs.getBoolean("folders", false)
    private val cols get() = prefs.getInt("cols", 4)
    private val merge get() = prefs.getBoolean("merge", true)
    private val hidden: Set<String> get() = prefs.getStringSet("hidden", emptySet())!!.toSet()
    private val collapsed: Set<String> get() = prefs.getStringSet("collapsed", emptySet())!!.toSet()
    private val pinned: List<String> get() = prefs.getString("pinned", "")!!.split(',').filter { it.isNotEmpty() }
    private fun override(pkg: String): Cat? =
        prefs.getString("cat:$pkg", null)?.let { runCatching { Cat.valueOf(it) }.getOrNull() }
    private fun cat(e: AppEntry) = override(e.pkg) ?: e.auto

    private fun dp(v: Number) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
    private fun rounded(color: Int, radius: Number, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(p: String, u: UserHandle) = changed(p)
        override fun onPackageAdded(p: String, u: UserHandle) = changed(p)
        override fun onPackageChanged(p: String, u: UserHandle) = changed(p)
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) = p.forEach { changed(it) }
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) = p.forEach { changed(it) }
    }

    private fun changed(pkg: String) {
        iconCache.keys.removeAll { it.startsWith("$pkg/") }
        reload()
    }

    // ---------- lifecycle ----------
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("tidy", MODE_PRIVATE)
        la = getSystemService(LAUNCHER_APPS_SERVICE) as LauncherApps
        isHome = intent?.hasCategory(Intent.CATEGORY_HOME) == true
        buildUi()
        la.registerCallback(callback, main)
        rebuild()
    }

    override fun onDestroy() {
        la.unregisterCallback(callback)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        reload()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            isHome = true
            resetView()
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            query.isNotEmpty() -> search.setText("")
            openFolder != null -> { openFolder = null; rebuild(); list.scrollToPosition(0) }
            isHome -> list.smoothScrollToPosition(0)
            else -> super.onBackPressed()
        }
    }

    private fun resetView() {
        if (query.isNotEmpty()) search.setText("")
        openFolder = null
        hideKeyboard()
        rebuild()
        list.scrollToPosition(0)
    }

    // ---------- UI ----------
    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(22), dp(20), dp(12), dp(6))
        }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(this).apply {
            text = "Apps"; setTextColor(TEXT); textSize = 30f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            letterSpacing = -0.02f
        })
        subtitle = TextView(this).apply { setTextColor(SUB); textSize = 12.5f; text = "Organizing…" }
        titles.addView(subtitle)
        top.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        modeBtn = iconButton("") {
            prefs.edit().putBoolean("folders", !folders).apply()
            openFolder = null; rebuild(); list.scrollToPosition(0)
        }
        top.addView(modeBtn)
        top.addView(iconButton("⋯") { showMenu() })
        root.addView(top)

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
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(10), dp(16), dp(4))
        })

        chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(14), dp(8), dp(14), dp(4))
        }
        chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        root.addView(chipScroll)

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
            setPadding(dp(8), dp(4), dp(8), dp(32))
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                    if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
                }
            })
        }
        root.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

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

    // ---------- data ----------
    private fun reload() {
        exec.execute {
            val granted = hasUsageAccess()
            val result = runCatching { loadApps(granted) }.getOrDefault(apps)
            main.post {
                usageGranted = granted
                apps = result
                loaded = true
                rebuild()
            }
        }
    }

    private fun loadApps(granted: Boolean): List<AppEntry> {
        val me = packageName
        val out = ArrayList<AppEntry>()
        for (user in la.profiles) {
            for (lai in la.getActivityList(null, user)) {
                val cn = lai.componentName
                if (cn.packageName == me) continue
                val key = cn.flattenToShortString() + "@" + user.hashCode()
                val label = lai.label?.toString()?.trim().orEmpty().ifEmpty { cn.packageName }
                val e = AppEntry(key, cn.packageName, label, cn, user, lai.applicationInfo,
                    Categorizer.categorize(cn.packageName, label, lai.applicationInfo))
                e.icon = iconCache.getOrPut(key) { lai.getBadgedIcon(0) }
                out.add(e)
            }
        }
        if (granted) {
            runCatching {
                val usm = getSystemService(USAGE_STATS_SERVICE) as UsageStatsManager
                val now = System.currentTimeMillis()
                val stats = usm.queryAndAggregateUsageStats(now - 14L * 24 * 3600 * 1000, now)
                out.forEach { it.usage = stats[it.pkg]?.totalTimeInForeground ?: 0 }
            }
        }
        return out
    }

    private fun hasUsageAccess(): Boolean = runCatching {
        val ops = getSystemService(APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName)
        mode == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private val order: Comparator<AppEntry>
        get() {
            val az = Comparator<AppEntry> { a, b -> collator.compare(a.label, b.label) }
            return if (sortUsage && usageGranted) compareByDescending<AppEntry> { it.usage }.then(az) else az
        }

    /** Every visible app, bucketed into groups, tiny groups folded into their parent, each sorted. */
    private fun grouped(): LinkedHashMap<Cat, MutableList<AppEntry>> {
        val hid = hidden
        val map = LinkedHashMap<Cat, MutableList<AppEntry>>()
        Cat.values().forEach { map[it] = mutableListOf() }
        apps.filter { it.pkg !in hid }.forEach { map[cat(it)]!!.add(it) }

        if (merge) {
            for (c in Cat.values()) {
                val parent = c.parent ?: continue
                val l = map[c]!!
                if (l.size == 1 && override(l[0].pkg) == null) {
                    map[parent]!!.addAll(l); l.clear()
                }
            }
        }
        val cmp = order
        map.values.forEach { it.sortWith(cmp) }
        map.entries.removeAll { it.value.isEmpty() }
        return map
    }

    private fun searchApps(q: String): List<AppEntry> {
        val needle = q.lowercase().trim()
        fun score(e: AppEntry): Int {
            val l = e.label.lowercase()
            val words = l.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            return when {
                l == needle -> 0
                l.startsWith(needle) -> 1
                words.any { it.startsWith(needle) } -> 2
                l.contains(needle) -> 3
                words.size > 1 && words.joinToString("") { it.take(1) }.startsWith(needle) -> 4
                cat(e).title.lowercase().startsWith(needle) -> 5
                e.pkg.lowercase().contains(needle) -> 6
                else -> 99
            }
        }
        val cmp = order
        return apps.map { it to score(it) }.filter { it.second < 99 }
            .sortedWith(compareBy<Pair<AppEntry, Int>> { it.second }.thenComparator { a, b -> cmp.compare(a.first, b.first) })
            .map { it.first }
    }

    // ---------- build the screen ----------
    private fun rebuild() {
        val rows = ArrayList<Row>()
        headerPos.clear()
        val q = query.trim()
        val col = collapsed
        modeBtn.text = if (folders) "☰" else "▦"

        if (glm.spanCount != cols * 3) glm.spanCount = cols * 3

        fun section(id: String, title: String, items: List<AppEntry>, color: Int) {
            val isCol = id in col
            headerPos[id] = rows.size
            rows += Row.Header(id, title, items.size, color, isCol, true)
            if (!isCol) items.forEach { rows += Row.App(it) }
        }

        var groups: LinkedHashMap<Cat, MutableList<AppEntry>>? = null

        when {
            !loaded -> rows += Row.Note("Organizing your apps…", null)

            q.isNotEmpty() -> {
                val res = searchApps(q)
                rows += Row.Header("results", if (res.isEmpty()) "No matches" else "Results", res.size, ACCENT, false, false)
                res.forEach { rows += Row.App(it) }
            }

            else -> {
                val g = grouped(); groups = g
                if (sortUsage && !usageGranted)
                    rows += Row.Note("Allow usage access so each group puts what you use most first  →") { openUsageSettings() }

                val f = openFolder
                if (f != null && g[f] != null) {
                    rows += Row.Back(f, g[f]!!.size)
                    g[f]!!.forEach { rows += Row.App(it) }
                } else {
                    openFolder = null
                    val hid = hidden
                    val byPkg = apps.filter { it.pkg !in hid }.groupBy { it.pkg }
                    val pins = pinned.mapNotNull { byPkg[it]?.first() }
                    if (pins.isNotEmpty()) section("pinned", "Pinned", pins, ACCENT)

                    if (usageGranted && sortUsage) {
                        val pinSet = pins.map { it.pkg }.toSet()
                        val freq = apps.filter { it.pkg !in hid && it.pkg !in pinSet && it.usage > 60_000 }
                            .sortedByDescending { it.usage }.take(cols)
                        if (freq.isNotEmpty()) section("frequent", "Frequent", freq, 0xFFFFFFFF.toInt())
                    }

                    if (folders) {
                        if (rows.any { it is Row.Header })
                            rows += Row.Header("groups", "Groups", g.size, SUB, false, false)
                        g.forEach { (c, l) -> rows += Row.Folder(c, l) }
                    } else {
                        g.forEach { (c, l) -> section(c.name, c.title, l, c.color) }
                    }
                }
            }
        }

        // subtitle + quick-jump chips
        val hidCount = apps.count { it.pkg in hidden }
        val vis = apps.size - hidCount
        subtitle.text = when {
            !loaded -> "Organizing…"
            groups != null -> "$vis apps · ${groups.size} groups" + if (hidCount > 0) " · $hidCount hidden" else ""
            else -> "$vis apps"
        }
        chipRow.removeAllViews()
        val showChips = loaded && q.isEmpty() && !folders && openFolder == null && groups != null
        chipScroll.visibility = if (showChips) View.VISIBLE else View.GONE
        if (showChips) groups!!.keys.forEach { c ->
            chipRow.addView(TextView(this).apply {
                text = c.title; textSize = 12.5f; setTextColor(TEXT)
                background = rounded(SURFACE, 20, alpha(c.color, 0x55))
                setPadding(dp(14), dp(7), dp(14), dp(7))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    .apply { marginEnd = dp(8) }
                setOnClickListener {
                    if (c.name in collapsed) toggleCollapsed(c.name)
                    headerPos[c.name]?.let { glm.scrollToPositionWithOffset(it, 0) }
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
        }
        if (query.isNotEmpty()) main.postDelayed({ search.setText(""); hideKeyboard() }, 400)
    }

    private fun openUsageSettings() {
        runCatching { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
    }

    private fun appMenu(e: AppEntry) {
        val isPinned = e.pkg in pinned
        val opts = listOf(
            if (isPinned) "Unpin" else "Pin to top",
            "Move to group…  (now: ${cat(e).title})",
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
                        prefs.edit().putString("pinned", p.joinToString(",")).apply(); rebuild()
                    }
                    1 -> moveDialog(e)
                    2 -> {
                        prefs.edit().putStringSet("hidden", hidden + e.pkg).apply(); rebuild()
                        Toast.makeText(this, "${e.label} hidden — still findable in search", Toast.LENGTH_SHORT).show()
                    }
                    3 -> runCatching { la.startAppDetailsActivity(e.component, e.user, null, null) }
                    4 -> runCatching { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${e.pkg}"))) }
                }
            }.show()
    }

    private fun moveDialog(e: AppEntry) {
        val cats = Cat.values()
        val names = listOf("Auto  (${e.auto.title})") + cats.map { it.title }
        val current = override(e.pkg)?.let { it.ordinal + 1 } ?: 0
        AlertDialog.Builder(this, DIALOG)
            .setTitle("Move ${e.label} to")
            .setSingleChoiceItems(names.toTypedArray(), current) { d, which ->
                val ed = prefs.edit()
                if (which == 0) ed.remove("cat:${e.pkg}") else ed.putString("cat:${e.pkg}", cats[which - 1].name)
                ed.apply(); d.dismiss(); rebuild()
            }.show()
    }

    private fun homeAlias() = ComponentName(this, "$packageName.HomeAlias")
    private fun homeEnabled() =
        packageManager.getComponentEnabledSetting(homeAlias()) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    private fun showMenu() {
        hideKeyboard()
        val home = homeEnabled()
        val hidCount = apps.count { it.pkg in hidden }
        val items = listOf(
            "Sort inside groups:  " + if (sortUsage) "Most used" else "A → Z",
            "Layout:  " + if (folders) "Folders" else "Sections",
            "Columns:  $cols",
            "Fold 1-app groups into a parent:  " + if (merge) "On" else "Off",
            "Hidden apps ($hidCount)",
            "Usage access:  " + if (usageGranted) "Allowed" else "Tap to allow",
            "Use as home screen:  " + if (home) "On" else "Off",
            "Expand all groups",
            "Reset my custom groups",
        )
        AlertDialog.Builder(this, DIALOG)
            .setTitle("Tidy")
            .setItems(items.toTypedArray()) { _, which ->
                val ed = prefs.edit()
                when (which) {
                    0 -> ed.putString("sort", if (sortUsage) "az" else "usage")
                    1 -> { ed.putBoolean("folders", !folders); openFolder = null }
                    2 -> ed.putInt("cols", if (cols == 4) 5 else 4)
                    3 -> ed.putBoolean("merge", !merge)
                    4 -> hiddenDialog()
                    5 -> openUsageSettings()
                    6 -> {
                        packageManager.setComponentEnabledSetting(homeAlias(),
                            if (home) PackageManager.COMPONENT_ENABLED_STATE_DISABLED else PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                            PackageManager.DONT_KILL_APP)
                        if (!home) {
                            Toast.makeText(this, "Pick Tidy as your home app", Toast.LENGTH_LONG).show()
                            runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
                        }
                    }
                    7 -> ed.remove("collapsed")
                    8 -> prefs.all.keys.filter { it.startsWith("cat:") }.forEach { ed.remove(it) }
                }
                ed.apply()
                rebuild()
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
                prefs.edit().putStringSet("hidden", hid - list[which].pkg).apply(); rebuild()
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
                is Row.Folder -> bindFolder(h.itemView as LinearLayout, r)
                is Row.Back -> bindBack(h.itemView as LinearLayout, r)
                is Row.Note -> bindNote(h.itemView as TextView, r)
            }
        }
    }

    private fun lp(h: Int = ViewGroup.LayoutParams.WRAP_CONTENT) =
        RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h)

    // header: ● SOCIAL  12 ............ ▾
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
        v.isClickable = r.collapsible
    }

    private fun makeApp() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        layoutParams = lp()
        setPadding(dp(4), dp(10), dp(4), dp(10))
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, rounded(0xFFFFFFFF.toInt(), 16))
        val size = if (cols >= 5) 48 else 54
        addView(ImageView(this@MainActivity), LinearLayout.LayoutParams(dp(size), dp(size)))
        addView(TextView(this@MainActivity).apply {
            setTextColor(TEXT); textSize = if (cols >= 5) 11f else 11.5f
            gravity = Gravity.CENTER; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(7), 0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun bindApp(v: LinearLayout, e: AppEntry) {
        val iv = v.getChildAt(0) as ImageView
        val size = dp(if (cols >= 5) 48 else 54)
        iv.layoutParams = (iv.layoutParams as LinearLayout.LayoutParams).apply { width = size; height = size }
        iv.setImageDrawable(e.icon)
        (v.getChildAt(1) as TextView).text = e.label
        v.setOnClickListener { launch(e) }
        v.setOnLongClickListener { appMenu(e); true }
    }

    // folder tile: rounded square with a 2×2 icon preview, name + count under it
    private fun makeFolder() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = lp()
        setPadding(dp(8), dp(8), dp(8), dp(12))
        val sq = SquareFrame(this@MainActivity)
        val grid = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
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

    private fun bindFolder(v: LinearLayout, r: Row.Folder) {
        val sq = v.getChildAt(0) as FrameLayout
        sq.background = rounded(SURFACE, 24, alpha(r.cat.color, 0x40))
        val grid = sq.getChildAt(0) as LinearLayout
        var i = 0
        for (rr in 0 until 2) {
            val row = grid.getChildAt(rr) as LinearLayout
            for (cc in 0 until 2) {
                val iv = row.getChildAt(cc) as ImageView
                val app = r.apps.getOrNull(i++)
                iv.setImageDrawable(app?.icon)
                iv.visibility = if (app != null) View.VISIBLE else View.INVISIBLE
            }
        }
        (v.getChildAt(1) as TextView).text = r.cat.title
        (v.getChildAt(2) as TextView).text = "${r.apps.size} app" + if (r.apps.size == 1) "" else "s"
        v.setOnClickListener {
            openFolder = r.cat; rebuild(); list.scrollToPosition(0)
        }
        v.setOnLongClickListener {
            // long-press a folder: jump straight into its first app
            r.apps.firstOrNull()?.let { launch(it) }; true
        }
    }

    // ‹  SOCIAL  12   (inside a folder)
    private fun makeBack() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = lp()
        setPadding(dp(10), dp(14), dp(14), dp(10))
        addView(TextView(this@MainActivity).apply {
            text = "‹"; setTextColor(TEXT); textSize = 26f; gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(36), dp(40)))
        addView(TextView(this@MainActivity).apply {
            setTextColor(TEXT); textSize = 20f; typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        })
        addView(TextView(this@MainActivity).apply { setTextColor(SUB); textSize = 14f; setPadding(dp(10), 0, 0, 0) })
    }

    private fun bindBack(v: LinearLayout, r: Row.Back) {
        (v.getChildAt(0) as TextView).setTextColor(r.cat.color)
        (v.getChildAt(1) as TextView).text = r.cat.title
        (v.getChildAt(2) as TextView).text = r.count.toString()
        v.setOnClickListener { openFolder = null; rebuild(); list.scrollToPosition(0) }
    }

    private fun makeNote() = TextView(this).apply {
        layoutParams = lp().apply { setMargins(dp(8), dp(10), dp(8), dp(4)) }
        setTextColor(SUB); textSize = 13f
        setPadding(dp(16), dp(14), dp(16), dp(14))
        background = rounded(SURFACE2, 14)
    }

    private fun bindNote(v: TextView, r: Row.Note) {
        v.text = r.text
        v.setTextColor(if (r.action != null) ACCENT else SUB)
        if (r.action != null) v.setOnClickListener { r.action.invoke() } else v.setOnClickListener(null)
    }
}
