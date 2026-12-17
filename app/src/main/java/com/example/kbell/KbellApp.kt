package com.example.kbell

import android.app.Application
import com.example.kbell.demo.DemoHooks

class KbellApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        DemoHooks.install(this, graph)
    }
}
