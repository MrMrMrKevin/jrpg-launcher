package dev.kevin.jrpglauncher

import android.content.pm.ApplicationInfo

/** Pages of the home list, switched with Left/Right. */
enum class Tab(val label: String) { FAV("★ FAV"), APPS("APPS"), RECENT("RECENT"), INPUTS("INPUTS"), SYSTEM("SYSTEM") }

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

/** Hold-OK menu actions. */
enum class MenuAct { FAV, RENAME, MOVE, HIDE, CANCEL }

/** One row of the home list. */
sealed class Row(val name: String, val color: Int) {
    class App(val app: AppEntry, val fav: Boolean) : Row(app.label, app.color)
    class Input(val input: TvIn, name: String) : Row(name, if (input.passthrough) Colors.BLUE else Colors.GREEN)
    class Sys(val item: SysItem) : Row(item.label, Colors.YELLOW)
}

fun className(category: Int) = when (category) {
    ApplicationInfo.CATEGORY_VIDEO -> "Video"
    ApplicationInfo.CATEGORY_AUDIO -> "Music"
    ApplicationInfo.CATEGORY_GAME -> "Game"
    else -> "Other"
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
    var color = Colors.YELLOW
    val text = StringBuilder()
    var row = 0
    var col = 0

    val letterRows = (CHARS.size + COLS - 1) / COLS
    val buttonRow get() = letterRows

    fun start(key: String, original: String, current: String, color: Int) {
        this.key = key; this.original = original; this.color = color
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
