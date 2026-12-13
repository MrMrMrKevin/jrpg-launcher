package dev.kevin.jrpglauncher

import android.content.pm.ApplicationInfo

/** Pages of the home list, switched with Left/Right. */
enum class Tab(val label: String) { FAV("★ FAV"), APPS("APPS"), INPUTS("INPUTS"), SYSTEM("SYSTEM") }

/** Rows of the SYSTEM page (the old quick-settings items). */
enum class SysItem(val label: String) {
    COLOR("Window color"),
    SAVER("Screensaver"),
    SAVER_NOW("Screensaver now"),
    HIDDEN("Show hidden apps"),
    SOUND("Sound settings"),
    NETWORK("Network settings"),
    SETTINGS("TV settings"),
}

/** Icon for each SYSTEM row. */
val SysItem.icon: Array<String> get() = when (this) {
    SysItem.COLOR -> PixelIcons.PALETTE
    SysItem.SAVER -> PixelIcons.MOON
    SysItem.SAVER_NOW -> PixelIcons.PLAY
    SysItem.HIDDEN -> PixelIcons.EYE
    SysItem.SOUND -> PixelIcons.SPEAKER
    SysItem.NETWORK -> PixelIcons.WIFI
    SysItem.SETTINGS -> PixelIcons.GEAR
}

/** What's plugged into an HDMI port; picked in the hold-OK menu, only changes the icon. */
enum class InputKind(val label: String, val icon: Array<String>) {
    HDMI("HDMI", PixelIcons.HDMI),
    PC("PC", PixelIcons.PC),
    CONSOLE("Game console", PixelIcons.CONSOLE),
    TVBOX("TV box", PixelIcons.TVBOX),
    DISC("Disc player", PixelIcons.DISC),
}

/** What CONTINUE on the title screen opens: an app ([pkg]) or an HDMI input ([inputId]). */
data class ContinueTarget(val pkg: String?, val inputId: String?, val name: String, val detail: String,
                          val at: Long, val color: Int)

/** Hold-OK menu actions. */
enum class MenuAct { FAV, RENAME, SERIES, ICON, MOVE, HIDE, CANCEL }

/** One row of the home list. */
sealed class Row(val name: String, val color: Int) {
    class App(val app: AppEntry, val fav: Boolean) : Row(app.label, app.color)
    class Input(val input: TvIn, name: String) : Row(name, Colors.BLUE)
    class Sys(val item: SysItem, name: String) : Row(name, Colors.YELLOW)
}

private val VIDEO_HINTS = listOf("crunchyroll", "netflix", "youtube", "twitch", "peacock", "amazonvideo", "disney",
    "hulu", "hbo", "max", "paramount", "plex", "jellyfin", "kodi", "appletv", "videos", "pluto", "tubi")
private val MUSIC_HINTS = listOf("spotify", "music", "pandora", "tidal", "deezer", "soundcloud")

/** From ApplicationInfo.category; many TV apps don't set it, so well-known packages are guessed. */
fun className(category: Int, pkg: String = "") = when (category) {
    ApplicationInfo.CATEGORY_VIDEO -> "Video"
    ApplicationInfo.CATEGORY_AUDIO -> "Music"
    ApplicationInfo.CATEGORY_GAME -> "Game"
    else -> pkg.lowercase().let { p ->
        when {
            MUSIC_HINTS.any { it in p } -> "Music"
            VIDEO_HINTS.any { it in p } -> "Video"
            else -> "Other"
        }
    }
}

/** State of the JRPG name-entry screen: a 7-column letter grid plus SPACE / DELETE / DONE. */
class NameEntry {
    companion object {
        const val COLS = 7
        const val MAX = 16
        val CHARS: List<Char> = ('A'..'Z') + ('0'..'9')
        val BUTTONS = listOf("SPACE", "DELETE", "DONE")
        /** Grid column each button lines up with, for Up/Down. */
        private val BUTTON_COL = intArrayOf(1, 3, 5)
    }

    var key = ""          // package name or TV input id
    var original = ""     // the real label
    var heading = ""      // shown top-right instead of "Real name: …" if set
    var color = Colors.YELLOW
    val text = StringBuilder()
    var row = 0
    var col = 0

    val letterRows = (CHARS.size + COLS - 1) / COLS
    val buttonRow get() = letterRows

    fun start(key: String, original: String, current: String, color: Int, heading: String = "") {
        this.key = key; this.original = original; this.color = color; this.heading = heading
        text.clear(); text.append(current.take(MAX))
        row = 0; col = 0
    }

    fun rowLen(r: Int) = if (r == buttonRow) BUTTONS.size else minOf(COLS, CHARS.size - r * COLS)

    private fun lastRowFor(c: Int): Int { var r = letterRows - 1; while (c >= rowLen(r)) r--; return r }
    private fun buttonFor(c: Int) = minOf(BUTTONS.size - 1, c * BUTTONS.size / COLS)

    fun move(dx: Int, dy: Int) {
        if (dx != 0) { val n = rowLen(row); col = ((col + dx) % n + n) % n }
        if (dy > 0) when {
            row == buttonRow -> { col = BUTTON_COL[col]; row = 0 }
            row + 1 < letterRows && col < rowLen(row + 1) -> row++
            else -> { col = buttonFor(col); row = buttonRow }
        }
        if (dy < 0) when {
            row == buttonRow -> { val c = BUTTON_COL[col]; row = lastRowFor(c); col = c }
            row == 0 -> { col = buttonFor(col); row = buttonRow }
            else -> row--
        }
    }

    /** OK on the selected cell. Returns true when DONE was pressed. */
    fun press(): Boolean {
        if (row == buttonRow) when (col) {
            0 -> type(' ')
            1 -> delete()
            else -> return true
        } else type(CHARS[row * COLS + col])
        return false
    }

    fun type(ch: Char) { if (text.length < MAX) text.append(ch) }

    /** Returns false if there was nothing to delete. */
    fun delete(): Boolean {
        if (text.isEmpty()) return false
        text.deleteCharAt(text.length - 1)
        return true
    }
}
