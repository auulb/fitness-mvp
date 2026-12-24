package com.fitness.feature.billing.data

import android.content.Context
import androidx.core.content.edit
import com.fitness.core.database.FitnessDatabase
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 账号注销后清理本地设备数据（保留预置动作/计划种子表）。 */
interface AccountLocalCleaner {
    suspend fun clearLocalData()
}

@Singleton
class DefaultAccountLocalCleaner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: FitnessDatabase,
) : AccountLocalCleaner {

    override suspend fun clearLocalData(): Unit = withContext(Dispatchers.IO) {
        database.workoutRecordDao().deleteAll()
        database.sessionDraftDao().clearActiveDraft()

        // 清理自选离线包标记、会话自定义覆盖、自适应计划缓存等本地个性化偏好
        listOf(
            OfflinePlanStore.PREFS_NAME,
            "session_overrides",
            "fitness_adaptive_plan_store",
        ).forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit { clear() }
        }

        // 清理离线临时/图片缓存目录
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        context.externalCacheDir?.listFiles()?.forEach { it.deleteRecursively() }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class AccountLocalCleanerModule {
    @Binds
    @Singleton
    abstract fun bindAccountLocalCleaner(impl: DefaultAccountLocalCleaner): AccountLocalCleaner
}
