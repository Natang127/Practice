package com.nathan.tidy

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Learns from every app you open:
 *  - score: how much you use it, fading with a 10-day half-life (so habits shift gradually)
 *  - hours: when in the day you open it (drives "Right now" suggestions)
 *  - co:    which apps you open within 10 minutes of each other (pulls them into the same group)
 * Only touched from the single background thread.
 */
class Learner(private val file: File) {

    class Stat(var score: Double = 0.0, var t: Long = 0L, val hours: DoubleArray = DoubleArray(24))

    val stats = HashMap<String, Stat>()
    private val co = HashMap<String, Double>()
    private val coTotal = HashMap<String, Double>()
    var total = 0
    var lastSync = 0L
    private var lastPkg: String? = null
    private var lastTs = 0L

    private val halfLife = 10.0 * 24 * 3600 * 1000
    private fun decay(dt: Long) = 0.5.pow(dt.coerceAtLeast(0) / halfLife)
    private fun pair(a: String, b: String) = if (a < b) "$a|$b" else "$b|$a"
    private val cal = Calendar.getInstance()

    fun record(pkg: String, ts: Long) {
        // the same app reopened within 5 min (e.g. bounced off home) is one visit
        if (pkg == lastPkg && ts - lastTs < 5 * 60_000) { lastTs = ts; return }
        val s = stats.getOrPut(pkg) { Stat() }
        val f = if (s.t == 0L) 1.0 else decay(ts - s.t)
        s.score = s.score * f + 1.0
        for (i in 0 until 24) s.hours[i] *= f
        cal.timeInMillis = ts
        s.hours[cal.get(Calendar.HOUR_OF_DAY)] += 1.0
        s.t = maxOf(s.t, ts)

        val prev = lastPkg
        if (prev != null && prev != pkg && ts - lastTs < 10 * 60_000) {
            val k = pair(prev, pkg)
            co[k] = (co[k] ?: 0.0) + 1.0
            coTotal[prev] = (coTotal[prev] ?: 0.0) + 1.0
            coTotal[pkg] = (coTotal[pkg] ?: 0.0) + 1.0
        }
        lastPkg = pkg; lastTs = ts; total++
    }

    fun score(pkg: String, now: Long): Double = stats[pkg]?.let { it.score * decay(now - it.t) } ?: 0.0

    fun hourScore(pkg: String, now: Long): Double {
        val s = stats[pkg] ?: return 0.0
        cal.timeInMillis = now
        val h = cal.get(Calendar.HOUR_OF_DAY)
        return (s.hours[h] + 0.5 * (s.hours[(h + 23) % 24] + s.hours[(h + 1) % 24])) * decay(now - s.t)
    }

    /** 0..1 — how strongly two apps get used back to back. */
    fun coSim(a: String, b: String): Double {
        val w = co[pair(a, b)] ?: return 0.0
        val ta = coTotal[a] ?: return 0.0
        val tb = coTotal[b] ?: return 0.0
        return (w / sqrt(ta * tb)).coerceAtMost(1.0)
    }

    fun clear() {
        stats.clear(); co.clear(); coTotal.clear(); total = 0; lastPkg = null; lastTs = 0
        lastSync = System.currentTimeMillis()
    }

    // ---------- persistence ----------
    fun load() {
        runCatching {
            if (!file.exists()) return
            val o = JSONObject(file.readText())
            total = o.optInt("total"); lastSync = o.optLong("lastSync")
            lastPkg = o.optString("lastPkg").ifEmpty { null }; lastTs = o.optLong("lastTs")
            o.optJSONObject("stats")?.let { st ->
                st.keys().forEach { k ->
                    val a = st.getJSONArray(k)
                    val s = Stat(a.getDouble(0), a.getLong(1))
                    for (i in 0 until 24) s.hours[i] = a.optDouble(2 + i, 0.0)
                    stats[k] = s
                }
            }
            o.optJSONObject("co")?.let { c -> c.keys().forEach { co[it] = c.getDouble(it) } }
            o.optJSONObject("coTotal")?.let { c -> c.keys().forEach { coTotal[it] = c.getDouble(it) } }
        }
    }

    fun save() {
        runCatching {
            val o = JSONObject()
            o.put("total", total); o.put("lastSync", lastSync)
            o.put("lastPkg", lastPkg ?: ""); o.put("lastTs", lastTs)
            val st = JSONObject()
            stats.forEach { (k, s) ->
                val a = JSONArray().put(s.score).put(s.t)
                s.hours.forEach { a.put(Math.round(it * 1000) / 1000.0) }
                st.put(k, a)
            }
            o.put("stats", st)
            o.put("co", JSONObject(co as Map<*, *>))
            o.put("coTotal", JSONObject(coTotal as Map<*, *>))
            val tmp = File(file.path + ".tmp")
            tmp.writeText(o.toString()); tmp.renameTo(file)
        }
    }
}
