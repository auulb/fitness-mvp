package com.fitness.core.ui.privacy

import android.content.Context
import android.content.SharedPreferences

/** 隐私同意状态持久化存储（consented 布尔值）。 */
interface PrivacyConsentStore {
    fun isConsented(): Boolean
    fun setConsented(value: Boolean)
}

/** 基于 SharedPreferences 的持久化实现；setConsented 同步 commit 确保持久化完成。 */
class SharedPreferencesPrivacyConsentStore(
    context: Context,
) : PrivacyConsentStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun isConsented(): Boolean = prefs.getBoolean(KEY_CONSENTED, false)

    override fun setConsented(value: Boolean) {
        prefs.edit().putBoolean(KEY_CONSENTED, value).commit()
    }

    companion object {
        const val PREFS_NAME: String = "privacy_consent"
        const val KEY_CONSENTED: String = "consented"
    }
}
