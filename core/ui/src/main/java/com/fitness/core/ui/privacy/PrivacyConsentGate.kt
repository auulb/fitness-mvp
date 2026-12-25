package com.fitness.core.ui.privacy

/** 包装第三方 SDK 真实初始化动作的门面接口。 */
fun interface SdkInitializer {
    fun initialize()
}

/**
 * 隐私合规门控：保证第三方 SDK 仅在用户同意隐私政策后初始化，且单进程内最多初始化一次。
 */
class PrivacyConsentGate(
    private val store: PrivacyConsentStore,
    private val sdkInitializer: SdkInitializer,
) {
    private var initializedInProcess: Boolean = false

    fun isConsented(): Boolean = store.isConsented()

    @Synchronized
    fun initThirdPartySdksIfConsented(): Boolean {
        if (!store.isConsented()) return false
        if (initializedInProcess) return true
        sdkInitializer.initialize()
        initializedInProcess = true
        return true
    }

    @Synchronized
    fun onUserConsentGranted() {
        if (!store.isConsented()) {
            store.setConsented(true)
        }
        initThirdPartySdksIfConsented()
    }
}
