package io.github.wi_wissen.goldfish

import android.app.Application
import android.content.Context
import io.github.wi_wissen.goldfish.classroom.ClassroomCrypto

open class GoldfishApp : Application() {
    open val graph: AppGraph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        ClassroomCrypto.install()
        graph.onProcessStart()
    }
}

val Context.graph: AppGraph get() = (applicationContext as GoldfishApp).graph
