package io.github.wi_wissen.goldfish

/** Taskbar and start menu on a connected monitor. The tablet itself keeps [HomeActivity]. */
class DesktopActivity : HomeActivity() {
    override val onMonitor = true
}
