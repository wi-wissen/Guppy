package io.github.wi_wissen.goldfish

import android.app.Application
import android.content.Context
import io.github.wi_wissen.goldfish.classroom.ClassroomCrypto

open class GoldfishApp : Application() {
    open val graph: AppGraph by lazy { AppGraph(this) }

    /**
     * Exchanges Android's cut-down Bouncy Castle before a second thread exists: Android starts the content
     * providers before onCreate, and TLS needs a key store of the old one or the new one at any moment.
     */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        ClassroomCrypto.install()
    }

    override fun onCreate() {
        super.onCreate()
        graph.onProcessStart()
    }
}

val Context.graph: AppGraph get() = (applicationContext as GoldfishApp).graph
