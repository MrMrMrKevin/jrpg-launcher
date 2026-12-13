package dev.kevin.jrpglauncher

import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.tv.TvContract
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputFilter
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.EditText

class MainActivity : Activity() {
    private lateinit var repo: AppRepo
    private lateinit var info: Info
    private lateinit var view: LauncherView
    private val h = Handler(Looper.getMainLooper())
    private var longPressed = false
    private var swallowOkUp = false   // OK was handled on key-down (name entry); ignore its key-up

    // Next time each background fetch may run; a failure retries after a minute.
    @Volatile private var nextWeather = 0L
    @Volatile private var nextCalendar = 0L
    @Volatile private var weatherBusy = false
    @Volatile private var calendarBusy = false

    companion object { private var bootShown = false }

    private val screenOn = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { showTitle() }
    }

    override fun onDestroy() {
        try { unregisterReceiver(screenOn) } catch (e: Exception) { }
        super.onDestroy()
    }

    // ---------------- Title screen: CONTINUE / NEW GAME ----------------

    /** Shows the title screen, with CONTINUE pointing at whatever was on most recently. */
    private fun showTitle() {
        if (view.mode == Mode.RENAME) return
        view.continueTarget = continueTarget()
        view.titleSel = if (view.continueTarget != null) 0 else 1
        view.mode = Mode.BOOT
        view.invalidate()
    }

    /**
     * The most recent of: anything that played media (recorded in the background, however it was
     * opened), an app opened from the launcher, or an HDMI input switched to from the launcher.
     */
    private fun continueTarget(): ContinueTarget? {
        val media = WatchLog.all(this).filter { repo.canLaunch(it.first) }.maxByOrNull { it.second.at }
        val launched = repo.apps.filter { repo.lastOpened(it.pkg) > 0 }.maxByOrNull { repo.lastOpened(it.pkg) }
        val input = repo.lastInput()
        val cands = mutableListOf<ContinueTarget>()
        media?.let { (pkg, w) ->
            val tag = WatchLog.episodeTag(w.title)
            val title = listOfNotNull(tag?.first, tag?.second?.ifEmpty { null } ?: w.title).joinToString(" ")
            cands += ContinueTarget(pkg, null, repo.nameOf(pkg), title, w.at, Colors.forApp(pkg))
        }
        launched?.let { cands += ContinueTarget(it.pkg, null, it.label, "", repo.lastOpened(it.pkg), it.color) }
        input?.let { (id, at) ->
            val inp = info.inputs().firstOrNull { it.id == id }
            if (inp != null) cands += ContinueTarget(null, id, repo.customName(id) ?: inp.label, "HDMI input", at, Colors.BLUE)
        }
        return cands.maxByOrNull { it.at }
    }

    private fun titleChoose() {
        val ct = view.continueTarget
        view.mode = Mode.HOME
        view.goTo(Tab.FAV, 0)
        if (view.titleSel == 0 && ct != null) {
            when {
                ct.pkg != null -> if (!repo.launch(ct.pkg)) view.showToast("Couldn't open ${ct.name}")
                ct.inputId != null -> switchInput(ct.inputId, ct.name)
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (view.mode != Mode.BOOT) {
                view.nowPlaying = info.nowPlaying()
                view.net = info.network()
                view.audio = info.audioOutput()
            }
            val now = System.currentTimeMillis()
            if (now >= nextWeather && !weatherBusy) {
                weatherBusy = true
                Thread {
                    val ok = info.fetchWeather()
                    nextWeather = System.currentTimeMillis() + if (ok) 30 * 60_000L else 60_000L
                    weatherBusy = false
                    h.post { view.invalidate() }
                }.start()
            }
            if (now >= nextCalendar && !calendarBusy) {
                calendarBusy = true
                Thread {
                    val ok = info.fetchCalendar()
                    nextCalendar = System.currentTimeMillis() + if (ok) 15 * 60_000L else 60_000L
                    calendarBusy = false
                    h.post { view.invalidate() }
                }.start()
            }
            view.invalidate()
            h.postDelayed(this, 400)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        applyConfig(intent)
        repo = AppRepo(this)
        info = Info(this)
        view = LauncherView(this, repo, info)
        @Suppress("DEPRECATION")
        view.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        setContentView(view)
        repo.reload()
        view.inputs = info.inputs()
        // Start on the ★ FAV page, or on APPS until there are favorites.
        view.goTo(if (repo.favApps().isEmpty()) Tab.APPS else Tab.FAV, 0)
        if (!bootShown) { bootShown = true; showTitle() }
        else { view.mode = Mode.HOME; view.playIntro() }
        // The title screen comes back every time the TV wakes up from standby.
        val f = IntentFilter(Intent.ACTION_SCREEN_ON)
        if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(screenOn, f, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(screenOn, f)
    }

    // The ticker runs while the launcher is visible (even behind the TV's volume pop-up).
    override fun onStart() {
        super.onStart()
        h.removeCallbacks(tick)
        h.post(tick)
    }

    override fun onRestart() {
        super.onRestart()
        // Coming back from an app: replay the window-open transition.
        if (view.mode != Mode.BOOT) { view.mode = Mode.HOME; view.playIntro() }
    }

    override fun onStop() {
        super.onStop()
        h.removeCallbacks(tick)
    }

    override fun onResume() {
        super.onResume()
        repo.reload()
        view.inputs = info.inputs()
        view.clampSel()
        Thread { info.fetchUsage(); h.post { view.invalidate() } }.start()
    }

    // Home button (from an app or while already home): close any menu and jump to ★ FAV, first row.
    // configure.ps1's settings intents arrive here too, but without the HOME category, so they don't move you.
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        applyConfig(intent)
        if (view.mode != Mode.BOOT) {
            if (view.mode == Mode.MOVE) repo.saveOrder()
            view.mode = Mode.HOME
            if (intent?.hasCategory(Intent.CATEGORY_HOME) == true) view.goTo(Tab.FAV, 0)
        }
        view.invalidate()
    }

    /**
     * Settings sent by scripts/configure.ps1 over adb, e.g.
     * am start -n dev.kevin.jrpglauncher/.MainActivity --es ical '<url>' --es place 'Home' --es lat 1.2 --es lon 3.4
 * --es title 'LIVING ROOM' --es subtitle 'My TV'
     */
    private fun applyConfig(i: Intent?) {
        val extras = i?.extras ?: return
        val prefs = getSharedPreferences("launcher", Context.MODE_PRIVATE).edit()
        var changed = false
        for (k in listOf("ical", "place", "lat", "lon", "title", "subtitle")) {
            if (extras.containsKey(k)) {
                val v = extras.getString(k)?.trim().orEmpty()
                if (v.isEmpty()) prefs.remove(k) else prefs.putString(k, v)
                changed = true
            }
        }
        if (changed) {
            prefs.apply()
            nextWeather = 0L; nextCalendar = 0L
            if (::info.isInitialized) { info.quests = null }
        }
    }

    private fun isOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER ||
        k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (view.mode == Mode.RENAME) return renameKey(keyCode, event)
        if (isOk(keyCode)) {
            if (event.repeatCount == 0) { event.startTracking(); longPressed = false }
            return true
        }
        when (view.mode) {
            Mode.BOOT -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> if (view.continueTarget != null) view.titleSel = 0
                KeyEvent.KEYCODE_DPAD_DOWN -> view.titleSel = 1
                else -> return true
            }
            Mode.HOME -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> view.sel = view.sel - 1
                KeyEvent.KEYCODE_DPAD_DOWN -> view.sel = view.sel + 1
                KeyEvent.KEYCODE_DPAD_LEFT -> sideways(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> sideways(1)
                // Back jumps to the first favorite (or does nothing if already there).
                KeyEvent.KEYCODE_BACK -> if (view.tab != Tab.FAV || view.sel != 0) view.goTo(Tab.FAV, 0)
                KeyEvent.KEYCODE_MENU -> openMenu()
                else -> return super.onKeyDown(keyCode, event)
            }
            Mode.MOVE -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> moveBy(-1)
                KeyEvent.KEYCODE_DPAD_DOWN -> moveBy(1)
                KeyEvent.KEYCODE_BACK -> endMove()
                else -> return true
            }
            Mode.APP_MENU -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> view.menuSel = (view.menuSel - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> view.menuSel = (view.menuSel + 1).coerceAtMost(view.menuItems.size - 1)
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU -> view.mode = Mode.HOME
                else -> return true
            }
            Mode.RENAME -> {}
        }
        view.invalidate()
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode) && view.mode == Mode.HOME && openMenu()) {
            longPressed = true
            view.invalidate()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (swallowOkUp) { swallowOkUp = false; return true }
        if (longPressed) { longPressed = false; return true }
        if (event.isCanceled) return true
        when (view.mode) {
            Mode.BOOT -> titleChoose()
            Mode.HOME -> when (val row = view.current()) {
                is Row.App -> if (!repo.launch(row.app.pkg)) view.showToast("Couldn't open ${row.name}")
                is Row.Input -> switchInput(row)
                is Row.Sys -> systemAction(row.item)
                null -> {}
            }
            Mode.MOVE -> endMove()
            Mode.APP_MENU -> menuAction(view.menuItems.getOrNull(view.menuSel) ?: MenuAct.CANCEL)
            Mode.RENAME -> {}
        }
        view.invalidate()
        return true
    }

    // ---------------- Home actions ----------------

    /** Left/Right only turns the page. */
    private fun sideways(dir: Int) {
        view.switchTab(dir)
        if (view.tab == Tab.INPUTS) { view.inputs = info.inputs(); view.clampSel() }
    }

    private fun systemAction(item: SysItem) = when (item) {
        SysItem.COLOR -> cycleTheme(1)
        SysItem.SAVER -> toggleSaver()
        SysItem.SAVER_NOW -> try {
            startActivity(Intent(this, SaverActivity::class.java))
        } catch (e: Exception) { view.showToast("Couldn't start the screensaver") }
        SysItem.HIDDEN -> {
            val n = repo.hidden().size
            if (n == 0) view.showToast("No hidden apps")
            else { repo.unhideAll(); view.showToast("$n app${if (n == 1) "" else "s"} shown again") }
        }
        SysItem.SOUND -> openSettings(Settings.ACTION_SOUND_SETTINGS)
        SysItem.NETWORK -> openSettings(Settings.ACTION_WIFI_SETTINGS)
        SysItem.SETTINGS -> openSettings(Settings.ACTION_SETTINGS)
    }

    private fun switchInput(row: Row.Input) = switchInput(row.input.id, row.name)

    private fun switchInput(id: String, name: String) {
        val uri = TvContract.buildChannelUriForPassthroughInput(id)
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            repo.setLastInput(id)
        } catch (e: Exception) { view.showToast("Couldn't switch to $name") }
    }

    /** Opens the hold-OK menu for the selected row. Returns false if that row has no menu. */
    private fun openMenu(): Boolean {
        val row = view.current() ?: return false
        view.menuItems = when (row) {
            is Row.App -> listOfNotNull(MenuAct.FAV, MenuAct.RENAME,
                if (className(row.app.category, row.app.pkg) != "Music") MenuAct.SERIES else null,
                if (view.tab == Tab.FAV || view.tab == Tab.APPS) MenuAct.MOVE else null,
                MenuAct.HIDE, MenuAct.CANCEL)
            is Row.Input -> listOf(MenuAct.RENAME, MenuAct.ICON, MenuAct.CANCEL)
            is Row.Sys -> listOf(MenuAct.RENAME, MenuAct.MOVE, MenuAct.CANCEL)
        }
        view.menuRow = row
        view.menuSel = 0
        view.mode = Mode.APP_MENU
        return true
    }

    private fun menuAction(act: MenuAct) {
        val row = view.menuRow
        // Icon cycles PC / Game console / … and keeps the menu open so you can see each one.
        if (act == MenuAct.ICON) { if (row is Row.Input) repo.nextInputKind(row.input.id); return }
        view.mode = Mode.HOME
        when (act) {
            MenuAct.FAV -> if (row is Row.App) {
                val now = repo.toggleFav(row.app.pkg)
                view.showToast(if (now) "★ ${row.name} added to favorites" else "${row.name} removed from favorites")
            }
            MenuAct.RENAME -> when (row) {
                is Row.App -> startRename(row.app.pkg, row.app.original, row.name, row.color)
                is Row.Input -> startRename(row.input.id, row.input.label, row.name, row.color)
                is Row.Sys -> startRename("sys:${row.item.name}", row.item.label, row.name, row.color)
                null -> {}
            }
            MenuAct.SERIES -> if (row is Row.App) {
                view.name.start("series:${row.app.pkg}", "", repo.customName("series:${row.app.pkg}").orEmpty(), row.color,
                    "Series name for ${row.name} (empty = none)")
                view.mode = Mode.RENAME
            }
            MenuAct.ICON -> {}
            MenuAct.MOVE -> view.mode = Mode.MOVE
            MenuAct.HIDE -> if (row is Row.App) {
                repo.hide(row.app.pkg)
                view.showToast("${row.name} hidden")
            }
            MenuAct.CANCEL -> {}
        }
        view.clampSel()
    }

    /** Moves the selected app one row. FAV reorders favorites; APPS reorders within favorites or within the rest. */
    private fun moveBy(dir: Int) {
        val rows = view.rows()
        val sa = rows.getOrNull(view.sel) as? Row.Sys
        val sb = rows.getOrNull(view.sel + dir) as? Row.Sys
        if (sa != null) {
            if (sb == null) return
            repo.swapSys(sa.item, sb.item)
            view.sel = view.sel + dir
            return
        }
        val a = rows.getOrNull(view.sel) as? Row.App ?: return
        val b = rows.getOrNull(view.sel + dir) as? Row.App ?: return
        when {
            a.fav && b.fav -> repo.swapFav(a.app.pkg, b.app.pkg)
            !a.fav && !b.fav -> repo.swapApps(a.app.pkg, b.app.pkg)
            else -> { view.showToast("Favorites stay pinned on top"); return }
        }
        view.sel = view.sel + dir
    }

    private fun endMove() { repo.saveOrder(); view.mode = Mode.HOME }

    // ---------------- Name entry ----------------

    private fun startRename(key: String, original: String, current: String, color: Int) {
        view.name.start(key, original, current, color)
        view.mode = Mode.RENAME
    }

    private fun renameKey(keyCode: Int, event: KeyEvent): Boolean {
        val ne = view.name
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> ne.move(0, -1)
            KeyEvent.KEYCODE_DPAD_DOWN -> ne.move(0, 1)
            KeyEvent.KEYCODE_DPAD_LEFT -> ne.move(-1, 0)
            KeyEvent.KEYCODE_DPAD_RIGHT -> ne.move(1, 0)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                swallowOkUp = true
                if (event.repeatCount == 0 && ne.press()) finishRename()
            }
            // Back deletes a letter; on an empty name it leaves without saving.
            KeyEvent.KEYCODE_BACK -> if (!ne.delete()) view.mode = Mode.HOME
            KeyEvent.KEYCODE_DEL -> ne.delete()
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_SEARCH -> keyboardDialog()
            else -> {
                // A real keyboard can type directly.
                val ch = event.unicodeChar.toChar().uppercaseChar()
                if (ch == ' ' || ch in NameEntry.CHARS) ne.type(ch) else return super.onKeyDown(keyCode, event)
            }
        }
        view.invalidate()
        return true
    }

    private fun finishRename() {
        val ne = view.name
        val s = ne.text.toString().trim()
        val restore = s.isEmpty() || s == ne.original
        repo.setName(ne.key, if (restore) "" else s)
        view.showToast(when {
            ne.key.startsWith("series:") -> if (restore) "Series name cleared" else "Series name: $s"
            restore -> "Name restored: ${ne.original}"
            else -> "Renamed to $s"
        })
        view.mode = Mode.HOME
        view.clampSel()
    }

    /** Fallback: the TV's own on-screen keyboard in a plain dialog. */
    private fun keyboardDialog() {
        val ne = view.name
        val et = EditText(this).apply {
            setText(ne.text.toString())
            setSingleLine()
            filters = arrayOf(InputFilter.LengthFilter(NameEntry.MAX))
            imeOptions = EditorInfo.IME_ACTION_DONE
            setSelection(text.length)
        }
        fun save() { ne.text.clear(); ne.text.append(et.text.toString().take(NameEntry.MAX)); finishRename() }
        val dlg = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(ne.heading.ifEmpty { "Rename ${ne.original}" })
            .setMessage(if (ne.heading.isEmpty()) "Leave empty to restore the real name." else "Leave empty for none.")
            .setView(et)
            .setPositiveButton("Save") { _, _ -> save() }
            .setNegativeButton("Cancel", null)
            .create()
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_DONE) { save(); dlg.dismiss(); true } else false
        }
        dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        dlg.setOnDismissListener { view.invalidate() }
        dlg.show()
        et.requestFocus()
    }

    // ---------------- helpers ----------------

    private fun openSettings(action: String) {
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (e: Exception) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            catch (e2: Exception) { view.showToast("Settings not available") }
        }
    }

    private fun cycleTheme(dir: Int) {
        val n = Colors.THEMES.size
        repo.theme = ((repo.theme + dir) % n + n) % n
    }

    private fun toggleSaver() {
        repo.saver = if (repo.saver == "photos") "stars" else "photos"
        view.showToast(if (repo.saver == "photos") "Screensaver: Photos" else "Screensaver: Starfield")
    }
}
