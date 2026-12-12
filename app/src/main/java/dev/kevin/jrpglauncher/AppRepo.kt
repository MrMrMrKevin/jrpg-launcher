package dev.kevin.jrpglauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

data class AppEntry(val pkg: String, val label: String, val color: Int)

/** Installed TV apps, plus the user's order, hidden list and open stats (SharedPreferences). */
class AppRepo(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val pm: PackageManager = ctx.packageManager

    var apps: MutableList<AppEntry> = mutableListOf()
        private set

    fun reload() {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val found = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != ctx.packageName }
            .distinctBy { it.first }
        val hidden = hidden()
        val order = prefs.getString("order", "")!!.split(',').filter { it.isNotEmpty() }
        val byPkg = found.toMap()
        val result = mutableListOf<AppEntry>()
        for (p in order) byPkg[p]?.let { if (p !in hidden) result.add(entry(p, it)) }
        for ((p, l) in found.sortedBy { it.second.lowercase() }) {
            if (p !in hidden && result.none { it.pkg == p }) result.add(entry(p, l))
        }
        apps = result
    }

    private fun entry(pkg: String, label: String) = AppEntry(pkg, label, Colors.forApp(pkg))

    fun saveOrder() = prefs.edit().putString("order", apps.joinToString(",") { it.pkg }).apply()

    fun swap(i: Int, j: Int) {
        if (i in apps.indices && j in apps.indices) {
            val t = apps[i]; apps[i] = apps[j]; apps[j] = t
        }
    }

    fun hidden(): Set<String> = prefs.getStringSet("hidden", emptySet())!!.toSet()
    fun hide(pkg: String) {
        prefs.edit().putStringSet("hidden", hidden() + pkg).apply()
        reload()
    }
    fun unhideAll() {
        prefs.edit().putStringSet("hidden", emptySet()).apply()
        reload()
    }

    fun launch(pkg: String): Boolean {
        val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            prefs.edit()
                .putInt("count_$pkg", opens(pkg) + 1)
                .putLong("last_$pkg", System.currentTimeMillis())
                .apply()
            true
        } catch (e: Exception) { false }
    }

    fun opens(pkg: String) = prefs.getInt("count_$pkg", 0)
    fun lastOpened(pkg: String) = prefs.getLong("last_$pkg", 0L)

    var theme: Int
        get() = prefs.getInt("theme", 0)
        set(v) = prefs.edit().putInt("theme", v).apply()
}
