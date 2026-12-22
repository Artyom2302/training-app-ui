package com.example.kbell

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.kbell.data.SettingsRepository
import com.example.kbell.data.WorkoutRepository
import com.example.kbell.data.db.AppDatabase
import com.example.kbell.device.DebugStore
import com.example.kbell.device.PoseStream
import com.example.kbell.device.VoiceCoach
import com.example.kbell.ui.history.HistoryViewModel
import com.example.kbell.ui.home.HomeViewModel
import com.example.kbell.ui.pick.PickViewModel
import com.example.kbell.ui.settings.SettingsViewModel
import com.example.kbell.ui.summary.SummaryViewModel
import com.example.kbell.ui.teach.TeachViewModel
import com.example.kbell.ui.workout.WorkoutViewModel
import com.example.kbell.workout.WorkoutSessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Objects that live as long as the app. Wiring is done by hand: one place to see everything. */
class AppGraph(context: Context) {
    private companion object {
        const val TAG = "KbellCatalog"
    }

    private val appContext = context.applicationContext

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val database: AppDatabase = AppDatabase.build(appContext)
    val repository = WorkoutRepository(database)
    val settings = SettingsRepository(appContext)
    val voice = VoiceCoach(appContext)
    val poseStream = PoseStream()
    val debug = DebugStore(appContext)
    val session = WorkoutSessionManager()

    val viewModelFactory: ViewModelProvider.Factory = viewModelFactory {
        initializer { HomeViewModel(this@AppGraph) }
        initializer { PickViewModel(this@AppGraph) }
        initializer { WorkoutViewModel(this@AppGraph) }
        initializer { SummaryViewModel(this@AppGraph) }
        initializer { HistoryViewModel(this@AppGraph) }
        initializer { SettingsViewModel(this@AppGraph) }
        initializer { TeachViewModel(this@AppGraph) }
    }

    init {
        scope.launch {
            for (conflict in repository.ensureSeeded()) {
                Log.w(
                    TAG,
                    "Упражнение №${conflict.id} «${conflict.keptName}» показано вами и оставлено как есть; " +
                        "встроенное «${conflict.builtInName}» под этим номером недоступно.",
                )
            }
        }
    }

    /** Saves the workout in progress and clears it. Returns its id, or null if it was empty. */
    suspend fun saveCurrentWorkout(): Long? {
        val groups = session.groups.value
        if (groups.isEmpty()) return null
        val workoutId = repository.saveWorkout(groups, session.startedAtMs, System.currentTimeMillis())
        session.reset()
        return workoutId
    }
}
