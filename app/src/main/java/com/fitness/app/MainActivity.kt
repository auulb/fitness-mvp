package com.fitness.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.fitness.app.privacy.PrivacyConsentHost
import com.fitness.core.ui.privacy.PrivacyConsentGate
import com.fitness.core.ui.theme.FitnessTheme
import com.fitness.feature.billing.data.EntitlementSyncer
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var entitlementSyncer: EntitlementSyncer

    @Inject
    lateinit var privacyConsentGate: PrivacyConsentGate

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 已同意过隐私政策才在启动阶段初始化第三方 SDK；未同意时严格 0 初始化
        privacyConsentGate.initThirdPartySdksIfConsented()
        if (privacyConsentGate.isConsented()) {
            lifecycleScope.launch { entitlementSyncer.refreshFromServer() }
        }

        setContent {
            FitnessTheme {
                PrivacyConsentHost(
                    gate = privacyConsentGate,
                    onExit = { finish() },
                    onConsented = {
                        lifecycleScope.launch { entitlementSyncer.refreshFromServer() }
                    },
                ) {
                    FitnessApp()
                }
            }
        }
    }
}
