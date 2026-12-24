package com.fitness.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.fitness.core.ui.theme.FitnessTheme
import com.fitness.feature.billing.data.EntitlementSyncer
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var entitlementSyncer: EntitlementSyncer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 冷启动：已登录时同步后端真实权益到本地缓存（同时触发后端 48h 未完结订单后台查单补偿）
        lifecycleScope.launch {
            entitlementSyncer.refreshFromServer()
        }
        setContent {
            FitnessTheme {
                FitnessApp()
            }
        }
    }
}
