package com.fitness.core.ui.privacy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyConsentGateTest {

    /** 共享底层 map 模拟同一份持久化磁盘存储，创建新 Gate 实例模拟进程重启。 */
    private class FakePersistentStore(
        private val disk: MutableMap<String, Boolean>,
    ) : PrivacyConsentStore {
        override fun isConsented(): Boolean = disk["consented"] == true
        override fun setConsented(value: Boolean) {
            disk["consented"] = value
        }
    }

    private class SdkInitializerSpy : SdkInitializer {
        var count = 0
        override fun initialize() {
            count++
        }
    }

    @Test
    fun notConsented_initThirdPartySdks_neverInitializesSdk() {
        val disk = mutableMapOf<String, Boolean>()
        val spy = SdkInitializerSpy()
        val gate = PrivacyConsentGate(FakePersistentStore(disk), spy)

        assertFalse(gate.isConsented())
        gate.initThirdPartySdksIfConsented()
        gate.initThirdPartySdksIfConsented()

        assertEquals(0, spy.count)
        assertFalse(gate.isConsented())
    }

    @Test
    fun consentGranted_initializesExactlyOnce_persistsAndSurvivesNewInstance() {
        val disk = mutableMapOf<String, Boolean>()
        val spy = SdkInitializerSpy()
        val store = FakePersistentStore(disk)
        val gate = PrivacyConsentGate(store, spy)

        gate.onUserConsentGranted()
        assertTrue(gate.isConsented())
        assertTrue(disk["consented"] == true)
        assertEquals(1, spy.count)

        // 重复同意与重复初始化检查均不重复初始化（<=1）
        gate.onUserConsentGranted()
        gate.initThirdPartySdksIfConsented()
        assertEquals(1, spy.count)

        // 模拟进程重启：新 Gate + 新 Store 实例共享同一持久化存储
        val restartedGate = PrivacyConsentGate(FakePersistentStore(disk), spy)
        assertTrue(restartedGate.isConsented())
        // 新进程同意过，首次启动初始化一次（跨进程累计 2 次，当前进程内恰为 1 次）
        restartedGate.initThirdPartySdksIfConsented()
        restartedGate.initThirdPartySdksIfConsented()
        assertEquals(2, spy.count)
    }
}
