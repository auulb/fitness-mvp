// PROTOTYPE (throwaway): 增强跟练页交互原型入口（非生产页面）。
// 启动方式：adb shell am start -n com.fitness.mvp/com.fitness.app.prototype.PrototypeWorkoutActivity --es variant A
package com.fitness.app.prototype

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import com.fitness.core.ui.theme.FitnessBackground
import com.fitness.core.ui.theme.FitnessTheme

class PrototypeWorkoutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val initialVariant = intent.getStringExtra("variant")?.takeIf { it in listOf("A", "B", "C") } ?: "A"
        val initialMode = intent.getStringExtra("mode")
        setContent {
            FitnessTheme {
                val state = remember { ProtoSessionState() }
                var variant by remember { mutableStateOf(initialVariant) }

                remember(initialMode) {
                    when (initialMode) {
                        "minimized" -> state.minimized = true
                        "plates" -> state.showPlateSheet = true
                    }
                    true
                }

                Surface(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .onKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown) {
                                when (ev.key) {
                                    Key.DirectionLeft -> {
                                        variant = when (variant) { "A" -> "C"; "B" -> "A"; else -> "B" }
                                        true
                                    }
                                    Key.DirectionRight -> {
                                        variant = when (variant) { "A" -> "B"; "B" -> "C"; else -> "A" }
                                        true
                                    }
                                    else -> false
                                }
                            } else false
                        },
                    color = FitnessBackground,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .navigationBarsPadding()
                                .padding(bottom = 68.dp)
                        ) {
                            if (state.minimized) {
                                MinimizedSimulationView(state, modifier = Modifier.weight(1f))
                            } else {
                                when (variant) {
                                    "A" -> VariantA(state)
                                    "B" -> VariantB(state)
                                    else -> VariantC(state)
                                }
                            }
                        }
                        Box(
                            modifier = Modifier.align(Alignment.BottomCenter),
                        ) {
                            FloatingVariantSwitcher(current = variant, onSwitch = { variant = it })
                        }
                    }
                }

                PlateCalculatorSheet(state)
            }
        }
    }
}
