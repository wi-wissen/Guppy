package io.github.wi_wissen.goldfish

import android.app.Application
import android.content.Context
import android.webkit.WebView
import io.github.wi_wissen.goldfish.classroom.ClassroomCrypto
import io.github.wi_wissen.goldfish.webapp.WebAppWindows

open class GoldfishApp : Application() {
    open val graph: AppGraph by lazy { AppGraph(this) }

    /** The internet block, the windows of websites and the decoder of their icons have processes of their own. */
    private val isMain get() = ':' !in getProcessName()

    /**
     * Exchanges Android's cut-down Bouncy Castle before a second thread exists: Android starts the content
     * providers before onCreate, and TLS needs a key store of the old one or the new one at any moment.
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        if (isMain) ClassroomCrypto.install()
        // Must come before the first WebView. The reset deletes this folder.
        if (getProcessName().endsWith(WebAppWindows.PROCESS)) WebView.setDataDirectorySuffix(WebAppWindows.FOLDER)
    }

    override fun onCreate() {
        super.onCreate()
        if (isMain) graph.onProcessStart()
    }
}

val Context.graph: AppGraph get() = (applicationContext as GoldfishApp).graph
