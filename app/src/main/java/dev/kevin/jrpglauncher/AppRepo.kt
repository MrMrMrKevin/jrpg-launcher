package dev.kevin.jrpglauncher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color

/** label = what we show (custom name if set); original = the app's real label. category = ApplicationInfo.category. */
data class AppEntry(val pkg: String, val label: String, val color: Int, val original: String, val category: Int)

/** Installed TV apps, plus the user's order, favorites, custom names, hidden list and open stats (SharedPreferences). */
class AppRepo(private val ctx: Context) {
    private val prefs = ctx.getSharedPreferences("launcher", Context.MODE_PRIVATE)
    private val pm: PackageManager = ctx.packageManager

    var apps: MutableList<AppEntry> = mutableListOf()
        private set

    private val iconCache = HashMap<String, Bitmap?>()

    /** The app's real icon (or banner, for TV-only apps) shrunk to 28x28 with a reduced palette: instant pixel art. */
    fun pixelIcon(pkg: String): Bitmap? = iconCache.getOrPut(pkg) { makePixelIcon(pkg) }

    private fun makePixelIcon(pkg: String): Bitmap? = try {
        val ai = pm.getApplicationInfo(pkg, 0)
        val useIcon = ai.icon != 0
        val dr = (if (useIcon) pm.getApplicationIcon(ai) else pm.getApplicationBanner(ai))
        if (dr == null) null else {
            val n = 112
            val src = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888)
            val c = Canvas(src)
            val iw = dr.intrinsicWidth; val ih = dr.intrinsicHeight
            if (!useIcon && iw > 0 && ih > 0 && iw > ih) {
                val w = n * iw / ih            // banner: center-crop a square
                dr.setBounds(-(w - n) / 2, 0, n + (w - n) / 2, n)
            } else dr.setBounds(0, 0, n, n)
            dr.draw(c)
            val half = Bitmap.createScaledBitmap(src, 56, 56, true)
            val small = Bitmap.createScaledBitmap(half, 28, 28, true)
            val px = IntArray(28 * 28)
            small.getPixels(px, 0, 28, 0, 0, 28, 28)
            // 6 levels per channel (216 colors) and hard-edged transparency
            fun q(v: Int) = Math.round(v / 51f) * 51
            for (i in px.indices) {
                val p = px[i]
                px[i] = if (Color.alpha(p) < 128) Color.TRANSPARENT
                    else Color.rgb(q(Color.red(p)), q(Color.green(p)), q(Color.blue(p)))
            }
            small.setPixels(px, 0, 28, 0, 0, 28, 28)
            small
        }
    } catch (e: Exception) { null }

    fun reload() {
        iconCache.clear()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
        val found = pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .distinctBy { it.activityInfo.packageName }
        val cats = found.associate { it.activityInfo.packageName to it.activityInfo.applicationInfo.category }
        val labeled = found.map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
        val hidden = hidden()
        val order = prefs.getString("order", "")!!.split(',').filter { it.isNotEmpty() }
        val byPkg = labeled.toMap()
        val result = mutableListOf<AppEntry>()
        fun entry(p: String, l: String) = AppEntry(p, customName(p) ?: l, Colors.forApp(p), l, cats[p] ?: -1)
        for (p in order) byPkg[p]?.let { if (p !in hidden) result.add(entry(p, it)) }
        for ((p, l) in labeled.sortedBy { it.second.lowercase() }) {
            if (p !in hidden && result.none { it.pkg == p }) result.add(entry(p, l))
        }
        apps = result
    }

    fun saveOrder() = prefs.edit().putString("order", apps.joinToString(",") { it.pkg }).apply()

    fun swap(i: Int, j: Int) {
        if (i in apps.indices && j in apps.indices) {
            val t = apps[i]; apps[i] = apps[j]; apps[j] = t
        }
    }

    /** Swaps two apps in the user's order (they need not be next to each other in [apps]). */
    fun swapApps(a: String, b: String) = swap(apps.indexOfFirst { it.pkg == a }, apps.indexOfFirst { it.pkg == b })

    // ---------------- Favorites (ordered) ----------------
    fun favorites(): List<String> = prefs.getString("favs", "")!!.split(',').filter { it.isNotEmpty() }
    private fun saveFavs(f: List<String>) = prefs.edit().putString("favs", f.joinToString(",")).apply()
    fun isFav(pkg: String) = pkg in favorites()
    /** Visible favorite apps, in the user's favorite order. */
    fun favApps(): List<AppEntry> = favorites().mapNotNull { p -> apps.firstOrNull { it.pkg == p } }

    /** Returns true if the app is now a favorite. */
    fun toggleFav(pkg: String): Boolean {
        val f = favorites().toMutableList()
        val now = if (pkg in f) { f.remove(pkg); false } else { f.add(pkg); true }
        saveFavs(f)
        return now
    }

    fun swapFav(a: String, b: String) {
        val f = favorites().toMutableList()
        val i = f.indexOf(a); val j = f.indexOf(b)
        if (i >= 0 && j >= 0) { f[i] = b; f[j] = a; saveFavs(f) }
    }

    // ---------------- Last HDMI input switched to from the launcher (for CONTINUE) ----------------
    fun setLastInput(id: String) =
        prefs.edit().putString("last_input", id).putLong("last_input_at", System.currentTimeMillis()).apply()
    fun lastInput(): Pair<String, Long>? =
        prefs.getString("last_input", null)?.let { it to prefs.getLong("last_input_at", 0L) }

    /** Display name for any installed package (custom name first). */
    fun nameOf(pkg: String): String = apps.firstOrNull { it.pkg == pkg }?.label ?: try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) { pkg }

    fun canLaunch(pkg: String) =
        pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null

    // ---------------- HDMI input icons ----------------
    fun inputKind(id: String): InputKind =
        InputKind.values().firstOrNull { it.name == prefs.getString("icon_$id", null) } ?: InputKind.HDMI

    fun nextInputKind(id: String) {
        val n = InputKind.values().size
        prefs.edit().putString("icon_$id", InputKind.values()[(inputKind(id).ordinal + 1) % n].name).apply()
    }

    // ---------------- SYSTEM page order ----------------
    fun sysOrder(): List<SysItem> {
        val saved = prefs.getString("sys_order", "")!!.split(',')
            .mapNotNull { n -> SysItem.values().firstOrNull { it.name == n } }
        return saved + SysItem.values().filter { it !in saved }
    }

    fun swapSys(a: SysItem, b: SysItem) {
        val l = sysOrder().toMutableList()
        val i = l.indexOf(a); val j = l.indexOf(b)
        if (i >= 0 && j >= 0) { l[i] = b; l[j] = a }
        prefs.edit().putString("sys_order", l.joinToString(",") { it.name }).apply()
    }

    // ---------------- Custom names (key = package name or TV input id) ----------------
    fun customName(key: String): String? = prefs.getString("name_$key", null)?.takeIf { it.isNotBlank() }

    /** An empty name restores the original. */
    fun setName(key: String, name: String) {
        if (name.isBlank()) prefs.edit().remove("name_$key").apply()
        else prefs.edit().putString("name_$key", name.trim()).apply()
        reload()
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

    /** Screensaver mode: "photos" (falls back to the starfield if there are none) or "stars". */
    var saver: String
        get() = prefs.getString("saver", "photos")!!
        set(v) = prefs.edit().putString("saver", v).apply()

    /** Boot title card text (configure.ps1 -Title / -Subtitle). */
    val bootTitle: String get() = prefs.getString("title", null) ?: "LIVING ROOM"
    val bootSubtitle: String get() = prefs.getString("subtitle", null) ?: "Kevin's TV"

    var theme: Int
        get() = prefs.getInt("theme", 0)
        set(v) = prefs.edit().putInt("theme", v).apply()
}
