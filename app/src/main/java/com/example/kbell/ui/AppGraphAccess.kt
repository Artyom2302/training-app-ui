package com.example.kbell.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.example.kbell.AppGraph
import com.example.kbell.KbellApp

/** The app-wide object graph, reached through the Application. */
@Composable
fun appGraph(): AppGraph = (LocalContext.current.applicationContext as KbellApp).graph
