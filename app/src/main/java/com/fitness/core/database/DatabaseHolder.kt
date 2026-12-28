package com.fitness.core.database

import android.content.Context
import androidx.room.Room
import com.fitness.core.database.seed.ExerciseSeedCallback
import com.fitness.core.database.seed.PlanSeedCallback
import java.io.File

/**
 * 可重开的 Room 数据库持有者（供 Ticket 11 整库 SQLite .db 原子导出/恢复使用）。
 * - 常规业务通过 Hilt 注入 DAO（每次从当前活跃实例获取）；
 * - 恢复流程执行 checkpoint -> close -> 原子替换文件（含清理 -wal/-shm）-> reopen。
 */
class DatabaseHolder(
    private val context: Context,
    private val databaseName: String = DEFAULT_DB_NAME,
    private val builderFactory: () -> FitnessDatabase = { buildDefaultDatabase(context, databaseName) },
) {
    @Volatile
    private var currentDb: FitnessDatabase? = null

    val dbFile: File
        get() = context.getDatabasePath(databaseName)

    @Synchronized
    fun get(): FitnessDatabase {
        return currentDb ?: builderFactory().also { currentDb = it }
    }

    @Synchronized
    fun checkpoint() {
        val db = currentDb ?: return
        if (db.isOpen) {
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use { cursor ->
                cursor.moveToFirst()
            }
        }
    }

    @Synchronized
    fun close() {
        currentDb?.let { db ->
            if (db.isOpen) {
                db.close()
            }
        }
        currentDb = null
    }

    @Synchronized
    fun reopen(): FitnessDatabase {
        close()
        return builderFactory().also { currentDb = it }
    }

    companion object {
        const val DEFAULT_DB_NAME = "fitness.db"

        fun buildDefaultDatabase(context: Context, name: String = DEFAULT_DB_NAME): FitnessDatabase =
            Room.databaseBuilder(context, FitnessDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .addCallback(ExerciseSeedCallback(context))
                .addCallback(PlanSeedCallback(context))
                .build()
    }
}
