package dev.kevin.jrpglauncher

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager

class MainActivity : Activity() {
    private lateinit var repo: AppRepo
    private lateinit var info: Info
    private lateinit var view: LauncherView
    private val h = Handler(Looper.getMainLooper())
    private var longPressed = false
    private var lastWeather = 0L

    companion object { private var bootShown = false }

    private val tick = object : Runnable {
        override fun run() {
            if (view.mode != Mode.BOOT) {
                view.nowPlaying = info.nowPlaying()
                view.wifiBars = info.wifiBars()
                view.audio = info.audioOutput()
            }
            if (System.currentTimeMillis() - lastWeather > 30 * 60_000L) {
                lastWeather = System.currentTimeMillis()
                Thread { info.fetchWeather(); h.post { view.invalidate() } }.start()
            }
            view.invalidate()
            h.postDelayed(this, 400)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
        repo = AppRepo(this)
        info = Info(this)
        view = LauncherView(this, repo, info)
        @Suppress("DEPRECATION")
        view.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        setContentView(view)
        repo.reload()
        if (!bootShown) {
            bootShown = true
            view.mode = Mode.BOOT
            h.postDelayed({ if (view.mode == Mode.BOOT) view.mode = Mode.HOME }, 3000)
        } else view.mode = Mode.HOME
    }

    override fun onResume() {
        super.onResume()
        repo.reload()
        if (view.sel >= repo.apps.size) view.sel = 0
        h.removeCallbacks(tick)
        h.post(tick)
    }

    override fun onPause() {
        super.onPause()
        h.removeCallbacks(tick)
    }

    // Pressing Home while already home: just close any menu.
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (view.mode != Mode.BOOT) view.mode = Mode.HOME
        view.invalidate()
    }

    private fun isOk(k: Int) = k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER ||
        k == KeyEvent.KEYCODE_NUMPAD_ENTER || k == KeyEvent.KEYCODE_BUTTON_A

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val n = repo.apps.size
        if (isOk(keyCode)) {
            if (event.repeatCount == 0) { event.startTracking(); longPressed = false }
            return true
        }
        when (view.mode) {
            Mode.BOOT -> { view.mode = Mode.HOME }
            Mode.HOME -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> if (n > 0) view.sel = (view.sel - 1 + n) % n
                KeyEvent.KEYCODE_DPAD_DOWN -> if (n > 0) view.sel = (view.sel + 1) % n
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU -> { view.menuSel = 0; view.mode = Mode.QUICK }
                else -> return super.onKeyDown(keyCode, event)
            }
            Mode.MOVE -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> if (view.sel > 0) { repo.swap(view.sel, view.sel - 1); view.sel-- }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (view.sel < n - 1) { repo.swap(view.sel, view.sel + 1); view.sel++ }
                KeyEvent.KEYCODE_BACK -> { repo.saveOrder(); view.mode = Mode.HOME }
                else -> return true
            }
            Mode.APP_MENU -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> view.menuSel = (view.menuSel - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> view.menuSel = (view.menuSel + 1).coerceAtMost(view.appMenu.size - 1)
                KeyEvent.KEYCODE_BACK -> view.mode = Mode.HOME
                else -> return true
            }
            Mode.QUICK -> when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> view.menuSel = (view.menuSel - 1).coerceAtLeast(0)
                KeyEvent.KEYCODE_DPAD_DOWN -> view.menuSel = (view.menuSel + 1).coerceAtMost(view.quickItems.size - 1)
                KeyEvent.KEYCODE_DPAD_LEFT -> if (view.menuSel == 0) cycleTheme(-1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> if (view.menuSel == 0) cycleTheme(1)
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_MENU -> view.mode = Mode.HOME
                else -> return true
            }
        }
        view.invalidate()
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent): Boolean {
        if (isOk(keyCode) && view.mode == Mode.HOME && repo.apps.isNotEmpty()) {
            longPressed = true
            view.menuSel = 0
            view.mode = Mode.APP_MENU
            view.invalidate()
            return true
        }
        return super.onKeyLongPress(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isOk(keyCode)) return super.onKeyUp(keyCode, event)
        if (longPressed) { longPressed = false; return true }
        if (event.isCanceled) return true
        when (view.mode) {
            Mode.BOOT -> view.mode = Mode.HOME
            Mode.HOME -> repo.apps.getOrNull(view.sel)?.let {
                if (!repo.launch(it.pkg)) view.showToast("Couldn't open ${it.label}")
            }
            Mode.MOVE -> { repo.saveOrder(); view.mode = Mode.HOME }
            Mode.APP_MENU -> {
                val app = repo.apps.getOrNull(view.sel)
                when (view.menuSel) {
                    0 -> view.mode = Mode.MOVE
                    1 -> {
                        if (app != null) {
                            repo.hide(app.pkg)
                            view.showToast("${app.label} hidden")
                        }
                        if (view.sel >= repo.apps.size) view.sel = (repo.apps.size - 1).coerceAtLeast(0)
                        view.mode = Mode.HOME
                    }
                    else -> view.mode = Mode.HOME
                }
            }
            Mode.QUICK -> when (view.menuSel) {
                0 -> cycleTheme(1)
                1 -> { repo.unhideAll(); view.showToast("All apps shown"); view.mode = Mode.HOME }
                2 -> {
                    view.mode = Mode.HOME
                    try { startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    catch (e: Exception) { view.showToast("Settings not available") }
                }
                else -> view.mode = Mode.HOME
            }
        }
        view.invalidate()
        return true
    }

    private fun cycleTheme(dir: Int) {
        val n = Colors.THEMES.size
        repo.theme = ((repo.theme + dir) % n + n) % n
    }
}
