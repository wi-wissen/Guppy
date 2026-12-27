package io.github.wi_wissen.goldfish

import android.app.Application
import android.content.Context

class GoldfishApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        graph.onProcessStart()
    }
}

val Context.graph: AppGraph get() = (applicationContext as GoldfishApp).graph
