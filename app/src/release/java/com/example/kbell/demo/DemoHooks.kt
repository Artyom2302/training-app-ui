package com.example.kbell.demo

import android.content.Context
import com.example.kbell.AppGraph

/** Release builds have no synthetic person: [install] does nothing. */
object DemoHooks {
    fun install(context: Context, graph: AppGraph) = Unit
}
