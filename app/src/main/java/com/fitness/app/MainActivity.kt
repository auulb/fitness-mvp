package com.fitness.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.ui.theme.FitnessTheme
import com.fitness.feature.history.HistoryRepository
import com.fitness.feature.workout.timer.ActiveWorkoutTracker
import com.fitness.feature.workout.ui.logger.WorkoutLoggerRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesStore: LocalPreferencesStore

    @Inject
    lateinit var activeWorkoutTracker: ActiveWorkoutTracker

    @Inject
    lateinit var workoutLoggerRepository: WorkoutLoggerRepository

    @Inject
    lateinit var historyRepository: HistoryRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by preferencesStore.preferences.collectAsStateWithLifecycle()
            FitnessTheme(themeMode = prefs.themeMode) {
                FitnessApp(
                    preferencesStore = preferencesStore,
                    activeWorkoutTracker = activeWorkoutTracker,
                    workoutLoggerRepository = workoutLoggerRepository,
                    historyRepository = historyRepository,
                )
            }
        }
    }
}
