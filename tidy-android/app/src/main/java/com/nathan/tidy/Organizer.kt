package com.nathan.tidy

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sqrt

class Group(val id: Int, var name: String, val apps: MutableList<String>, var custom: Boolean = false)

/** The current arrangement. Persisted so groups stay put between launches and only drift over time. */
class Layout {
    val groups = mutableListOf<Group>()
    val locked = HashMap<String, Int>()      // apps YOU moved by hand: pkg -> group id (never auto-moved)
    var builtAt = 0L
    var builtAtLaunches = 0
    var nextId = 1

    fun byId(id: Int) = groups.firstOrNull { it.id == id }
    fun groupOf(pkg: String) = groups.firstOrNull { pkg in it.apps }

    fun move(pkg: String, to: Group) {
        groups.forEach { it.apps.remove(pkg) }
        to.apps.add(pkg)
        locked[pkg] = to.id
    }

    fun newGroup(name: String): Group = Group(nextId++, name, mutableListOf(), custom = true).also { groups.add(it) }

    fun prune() = groups.removeAll { g -> g.apps.isEmpty() && locked.values.none { it == g.id } }

    fun save(file: File) {
        runCatching {
            val o = JSONObject()
            o.put("nextId", nextId); o.put("builtAt", builtAt); o.put("builtAtLaunches", builtAtLaunches)
            o.put("locked", JSONObject(locked as Map<*, *>))
            val arr = JSONArray()
            groups.forEach { g ->
                arr.put(JSONObject().put("id", g.id).put("name", g.name).put("custom", g.custom)
                    .put("apps", JSONArray(g.apps)))
            }
            o.put("groups", arr)
            val tmp = File(file.path + ".tmp")
            tmp.writeText(o.toString()); tmp.renameTo(file)
        }
    }

    companion object {
        fun load(file: File): Layout? = runCatching {
            if (!file.exists()) return null
            val o = JSONObject(file.readText())
            Layout().apply {
                nextId = o.optInt("nextId", 1); builtAt = o.optLong("builtAt"); builtAtLaunches = o.optInt("builtAtLaunches")
                o.optJSONObject("locked")?.let { l -> l.keys().forEach { locked[it] = l.getInt(it) } }
                val arr = o.getJSONArray("groups")
                for (i in 0 until arr.length()) {
                    val g = arr.getJSONObject(i)
                    val a = g.getJSONArray("apps")
                    groups.add(Group(g.getInt("id"), g.getString("name"),
                        MutableList(a.length()) { a.getString(it) }, g.optBoolean("custom")))
                }
            }
        }.getOrNull()
    }
}

/**
 * Turns your installed apps into groups. Nothing is predefined: apps are compared pairwise
 * (what they are + how you use them together) and merged bottom-up into clusters until a sensible
 * number of groups remain; each cluster is then named after what its members have in common.
 */
object Organizer {

    class Result(val layout: Layout, val moved: Int, val rebuilt: Boolean)

    private const val MORE = "More"

    fun organize(
        feats: Map<String, Map<String, Double>>,
        learner: Learner,
        old: Layout?,
        force: Boolean,
        now: Long,
    ): Result {
        val beta = (learner.total / 300.0).coerceAtMost(0.4)   // usage matters more as it learns
        fun cos(a: Map<String, Double>, b: Map<String, Double>): Double {
            val (s, l) = if (a.size <= b.size) a to b else b to a
            var t = 0.0
            for ((k, v) in s) l[k]?.let { t += v * it }
            return t
        }
        fun sim(a: String, b: String): Double {
            val fa = feats[a] ?: return 0.0
            val fb = feats[b] ?: return 0.0
            return (1 - beta) * cos(fa, fb) + beta * learner.coSim(a, b)
        }
        fun avgSim(p: String, members: Collection<String>): Double {
            val others = members.filter { it != p }
            if (others.isEmpty()) return 0.0
            return others.sumOf { sim(p, it) } / others.size
        }

        val needFull = old == null || old.groups.isEmpty() || force ||
            learner.total - old.builtAtLaunches >= 40 ||
            now - old.builtAt > 3L * 24 * 3600 * 1000

        // ---------- cheap path: keep the layout, just slot new apps in ----------
        if (!needFull) {
            val lay = old!!
            lay.groups.forEach { g -> g.apps.retainAll { it in feats } }
            lay.locked.keys.retainAll { it in feats }
            val placed = lay.groups.flatMap { it.apps }.toHashSet()
            for (p in feats.keys.filter { it !in placed }.sorted()) {
                val best = lay.groups.filter { it.apps.isNotEmpty() }.maxByOrNull { avgSim(p, it.apps) }
                val target = if (best != null && avgSim(p, best.apps) >= 0.05) best
                    else lay.groups.firstOrNull { it.name == MORE } ?: Group(lay.nextId++, MORE, mutableListOf()).also { lay.groups.add(it) }
                target.apps.add(p)
            }
            lay.prune()
            return Result(lay, 0, false)
        }

        // ---------- full re-cluster ----------
        val oldLocked = old?.locked?.filter { (p, g) -> p in feats && old.byId(g) != null } ?: emptyMap()
        val free = feats.keys.filter { it !in oldLocked }.sorted()
        val n = free.size

        val S = Array(n) { DoubleArray(n) }
        for (i in 0 until n) for (j in i + 1 until n) {
            val s = sim(free[i], free[j]); S[i][j] = s; S[j][i] = s
        }

        // average-linkage agglomerative clustering
        val members = Array(n) { mutableListOf(it) }
        val sums = Array(n) { S[it].copyOf() }
        val alive = BooleanArray(n) { true }
        var count = n
        val maxGroups = (sqrt(n.toDouble()) * 1.35).roundToInt().coerceIn(6, 14)
        while (count > 1) {
            var bi = -1; var bj = -1; var best = -1.0
            for (i in 0 until n) if (alive[i]) for (j in i + 1 until n) if (alive[j]) {
                val a = sums[i][j] / (members[i].size * members[j].size)
                if (a > best) { best = a; bi = i; bj = j }
            }
            if (bi < 0) break
            if (best < 0.3) break   // only merge apps that genuinely belong together
            members[bi].addAll(members[bj])
            for (m in 0 until n) if (alive[m] && m != bi) { sums[bi][m] += sums[bj][m]; sums[m][bi] = sums[bi][m] }
            alive[bj] = false; count--
        }

        fun avgIdx(a: List<Int>, b: List<Int>): Double {
            var t = 0.0; for (x in a) for (y in b) t += S[x][y]; return t / (a.size * b.size)
        }

        var clusters = (0 until n).filter { alive[it] }.map { members[it].toMutableList() }.toMutableList()
        val misc = mutableListOf<Int>()

        // a 2-app group survives only if the pair is tight; otherwise both go back to being singles
        clusters = clusters.flatMap { c ->
            if (c.size == 2 && S[c[0]][c[1]] < 0.4) listOf(mutableListOf(c[0]), mutableListOf(c[1])) else listOf(c)
        }.toMutableList()
        // singles join the group they're closest to, or land in "More"
        val singles = clusters.filter { it.size == 1 }.map { it[0] }
        clusters.removeAll { it.size == 1 }
        for (i in singles) {
            val home = clusters.maxByOrNull { avgIdx(listOf(i), it) }
            if (home != null && avgIdx(listOf(i), home) >= 0.1) home.add(i) else misc.add(i)
        }
        // too many groups for a clean drawer: fuse the most related pair that includes a small group
        while (clusters.size > maxGroups) {
            var bi = -1; var bj = -1; var best = -1.0
            for (i in clusters.indices) for (j in i + 1 until clusters.size) {
                if (minOf(clusters[i].size, clusters[j].size) > 4) continue
                val a = avgIdx(clusters[i], clusters[j])
                if (a > best) { best = a; bi = i; bj = j }
            }
            if (bi < 0) break
            clusters[bi].addAll(clusters[bj]); clusters.removeAt(bj)
        }
        if (misc.size == 1 && clusters.isNotEmpty()) {
            clusters.maxByOrNull { avgIdx(misc, it) }!!.addAll(misc); misc.clear()
        }

        var newGroups: List<MutableList<String>> = clusters.map { c -> c.map { free[it] }.toMutableList() }
        val miscPkgs = misc.map { free[it] }.toMutableList()

        // ---------- keep identities stable: match new clusters to old groups ----------
        val lay = Layout()
        lay.nextId = old?.nextId ?: 1
        val usedOld = HashSet<Int>()
        val oldGroups = old?.groups.orEmpty()
        newGroups = newGroups.sortedByDescending { it.size }
        val pending = ArrayList<Pair<Group, Boolean>>() // group, needsName
        for (c in newGroups) {
            val set = c.toHashSet()
            val match = oldGroups.filter { it.id !in usedOld && it.name != MORE }
                .maxByOrNull { g -> g.apps.count { it in set } }
            val overlap = match?.apps?.count { it in set } ?: 0
            if (match != null && overlap >= maxOf(1, ceil(0.3 * c.size).toInt())) {
                usedOld.add(match.id)
                val g = Group(match.id, match.name, c, match.custom)
                lay.groups.add(g); pending.add(g to !match.custom)
            } else {
                val g = Group(lay.nextId++, "", c)
                lay.groups.add(g); pending.add(g to true)
            }
        }
        if (miscPkgs.isNotEmpty()) {
            val oldMore = oldGroups.firstOrNull { it.name == MORE }
            lay.groups.add(Group(oldMore?.id ?: lay.nextId++, MORE, miscPkgs))
        }

        // ---------- gradual: an app only switches group if the new one is clearly better ----------
        val oldAssign = HashMap<String, Int>()
        oldGroups.forEach { g -> g.apps.forEach { oldAssign[it] = g.id } }
        for (g in lay.groups.toList()) {
            for (p in g.apps.toList()) {
                val prevId = oldAssign[p] ?: continue
                if (prevId == g.id) continue
                val prev = lay.byId(prevId) ?: continue
                if (avgSim(p, prev.apps) >= 0.85 * avgSim(p, g.apps)) {
                    g.apps.remove(p); prev.apps.add(p)
                }
            }
        }

        // ---------- your manual moves always win ----------
        for ((p, gid) in oldLocked) {
            val g = lay.byId(gid) ?: old!!.byId(gid)!!.let { o -> Group(o.id, o.name, mutableListOf(), o.custom).also { lay.groups.add(it) } }
            lay.groups.forEach { it.apps.remove(p) }
            g.apps.add(p)
            lay.locked[p] = gid
        }
        lay.prune()

        // ---------- names come from what each group's apps have in common ----------
        val df = HashMap<String, Int>()
        feats.values.forEach { f -> f.keys.forEach { df[it] = (df[it] ?: 0) + 1 } }
        val taken = HashSet<String>()
        lay.groups.filter { it.custom || it.name == MORE }.forEach { taken.add(it.name) }
        for ((g, needs) in pending.sortedByDescending { it.first.apps.size }) {
            if (g !in lay.groups || !needs) continue
            g.name = nameFor(g.apps, feats, df, feats.size, taken)
            taken.add(g.name)
        }

        var moved = 0
        lay.groups.forEach { g -> g.apps.forEach { p -> if (oldAssign[p] != null && oldAssign[p] != g.id) moved++ } }
        lay.builtAt = now
        lay.builtAtLaunches = learner.total
        return Result(lay, moved, true)
    }

    private fun nameFor(
        members: List<String>,
        feats: Map<String, Map<String, Double>>,
        df: Map<String, Int>,
        total: Int,
        taken: Set<String>,
    ): String {
        val size = members.size.toDouble()
        val cnt = HashMap<String, Int>()
        members.forEach { p -> feats[p]?.keys?.forEach { cnt[it] = (cnt[it] ?: 0) + 1 } }
        val scored = cnt.mapNotNull { (f, c) ->
            val cov = c / size
            if (f.startsWith("p:") || cov < 0.34) return@mapNotNull null
            if (!f.startsWith("t:") && c < 2) return@mapNotNull null
            val g = (df[f] ?: 1).toDouble() / total
            Triple(f, cov, cov * Knowledge.kindWeight(f) * sqrt(cov / maxOf(g, 0.03)))
        }.sortedByDescending { it.third }

        val candidates = ArrayList<String>()
        val tags = scored.filter { it.first.startsWith("t:") }.sortedByDescending { it.second }
        if (tags.size >= 2 && tags[0].second < 0.7 && tags[1].second >= 0.3) {
            candidates.add(Knowledge.displayName(tags[0].first) + " & " + Knowledge.displayName(tags[1].first))
        }
        scored.forEach { candidates.add(Knowledge.displayName(it.first)) }
        candidates.firstOrNull { it !in taken }?.let { return it }
        val base = candidates.firstOrNull() ?: "Mix"
        var i = 2
        while ("$base $i" in taken) i++
        return "$base $i"
    }
}
