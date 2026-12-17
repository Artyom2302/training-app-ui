package com.example.kbell

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.example.kbell.data.ScreenOrientation
import com.example.kbell.ui.navigation.KbellNavigation
import com.example.kbell.ui.theme.KbellTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Turning the screen does not recreate the activity (see the manifest), so a workout in
        // progress keeps its state.
        val graph = (application as KbellApp).graph
        lifecycleScope.launch {
            graph.settings.settings.collect { requestedOrientation = it.screenOrientation.android }
        }
        setContent {
            KbellTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    KbellNavigation()
                }
            }
        }
    }
}

private val ScreenOrientation.android: Int
    get() = when (this) {
        ScreenOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        // Either way round: the phone may lie on either of its long sides, and the picture must stay upright.
        ScreenOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }
