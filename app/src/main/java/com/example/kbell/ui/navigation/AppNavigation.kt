package com.example.kbell.ui.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.kbell.ui.history.HistoryScreen
import com.example.kbell.ui.home.HomeScreen
import com.example.kbell.ui.pick.PickScreen
import com.example.kbell.ui.settings.SettingsScreen
import com.example.kbell.ui.summary.SummaryScreen
import com.example.kbell.ui.teach.TeachScreen
import com.example.kbell.ui.workout.WorkoutScreen

object Routes {
    const val HOME = "home"
    const val PICK = "pick"
    const val WORKOUT = "workout"
    const val HISTORY = "history"
    const val SETTINGS = "settings"
    const val TEACH = "teach"
    const val SUMMARY = "summary/{workoutId}"

    fun summary(workoutId: Long) = "summary/$workoutId"
}

/**
 * The whole flow: home → pick an exercise or a set of them → workout → the next exercise of the
 * set, the list, or the summary.
 * The summary of a past workout is the same screen, opened from the history. Showing a new
 * exercise opens from wherever an unknown movement turns up.
 */
@Composable
fun KbellNavigation() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            HomeScreen(
                onStartWorkout = { navController.navigate(Routes.PICK) },
                onContinueWorkout = { navController.navigate(Routes.PICK) },
                onFinishWorkout = { workoutId -> navController.openSummary(workoutId) },
                onHistory = { navController.navigate(Routes.HISTORY) },
                onSettings = { navController.navigate(Routes.SETTINGS) },
                onTeach = { navController.navigate(Routes.TEACH) },
                // The set proposed by the model goes straight to its first exercise; "back" from
                // there leads home.
                onStartProposed = { navController.navigate(Routes.WORKOUT) },
                onEditProposed = { navController.navigate(Routes.PICK) },
            )
        }

        composable(Routes.PICK) {
            PickScreen(
                onBack = { navController.popBackStack() },
                onNext = {
                    // The workout replaces the list: a list left underneath would come back stale
                    // on "back" from the next one, with a set that was already run.
                    navController.navigate(Routes.WORKOUT) {
                        popUpTo(Routes.PICK) { inclusive = true }
                    }
                },
            )
        }

        composable(Routes.WORKOUT) {
            WorkoutScreen(
                onAnotherExercise = {
                    // Replace the workout screen, so "back" from the pick screen leads home.
                    navController.navigate(Routes.PICK) {
                        popUpTo(Routes.WORKOUT) { inclusive = true }
                    }
                },
                onNextExercise = {
                    // The next exercise of the set replaces this screen; "back" from its framing leads home.
                    navController.navigate(Routes.WORKOUT) {
                        popUpTo(Routes.WORKOUT) { inclusive = true }
                    }
                },
                onWorkoutSaved = { workoutId -> navController.openSummary(workoutId) },
                onDiscard = { navController.popBackStack(route = Routes.HOME, inclusive = false) },
                onTeach = {
                    // The exercise being shown replaces the nameless one; "back" leads home.
                    navController.navigate(Routes.TEACH) {
                        popUpTo(Routes.WORKOUT) { inclusive = true }
                    }
                },
            )
        }

        composable(
            route = Routes.SUMMARY,
            arguments = listOf(navArgument("workoutId") { type = NavType.LongType }),
        ) { entry ->
            val workoutId = entry.arguments?.getLong("workoutId") ?: 0L
            SummaryScreen(
                workoutId = workoutId,
                onBack = { navController.popBackStack() },
                onTeach = { navController.navigate(Routes.TEACH) },
            )
        }

        composable(Routes.HISTORY) {
            HistoryScreen(
                onBack = { navController.popBackStack() },
                onOpen = { workoutId -> navController.navigate(Routes.summary(workoutId)) },
            )
        }

        composable(Routes.SETTINGS) {
            SettingsScreen(onBack = { navController.popBackStack() })
        }

        composable(Routes.TEACH) {
            TeachScreen(
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
            )
        }
    }
}

/** Leaves the workout flow and shows the summary; "back" from there returns home. */
private fun NavHostController.openSummary(workoutId: Long) {
    navigate(Routes.summary(workoutId)) {
        popUpTo(Routes.HOME) { inclusive = false }
        launchSingleTop = true
    }
}
