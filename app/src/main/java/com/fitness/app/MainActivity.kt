package com.fitness.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.fitness.app.backup.LocalPreferencesStore
import com.fitness.core.ui.theme.FitnessTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesStore: LocalPreferencesStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs by preferencesStore.preferences.collectAsStateWithLifecycle()
            FitnessTheme(themeMode = prefs.themeMode) {
                FitnessApp(preferencesStore = preferencesStore)
            }
        }
    }
}
