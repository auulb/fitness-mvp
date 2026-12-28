package com.fitness.core.database.seed

import android.content.Context
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 首次建库或老库升级后首次打开时原子导入 16 套预制训练计划（幂等：仅当表为空时写入）。
 * v0.04 起为预制计划赋予稳定 uuid（builtin-plan-{id}）。
 */
class PlanSeedCallback(
    private val context: Context,
) : RoomDatabase.Callback() {

    override fun onCreate(db: SupportSQLiteDatabase) {
        super.onCreate(db)
        seedIfEmpty(db)
    }

    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        seedIfEmpty(db)
    }

    private fun seedIfEmpty(db: SupportSQLiteDatabase) {
        val count = db.query("SELECT COUNT(*) FROM training_plans").use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
        if (count > 0L) return

        val jsonText = context.assets.open(SEED_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val array = Json.parseToJsonElement(jsonText).jsonArray
        val sql = """
            INSERT OR REPLACE INTO training_plans (
                id, slug, name, goal, location, difficulty,
                duration_weeks, sessions_per_week, estimated_minutes,
                target_audience, required_tier, days_json,
                uuid, is_custom, updated_at
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """.trimIndent()

        db.beginTransaction()
        try {
            db.compileStatement(sql).use { statement ->
                for (element in array) {
                    val obj = element.jsonObject
                    val id = obj.getValue("id").jsonPrimitive.int.toLong()
                    statement.bindLong(1, id)
                    statement.bindString(2, obj.getValue("slug").jsonPrimitive.content)
                    statement.bindString(3, obj.getValue("name").jsonPrimitive.content)
                    statement.bindString(4, obj.getValue("goal").jsonPrimitive.content)
                    statement.bindString(5, obj.getValue("location").jsonPrimitive.content)
                    statement.bindString(6, obj.getValue("difficulty").jsonPrimitive.content)
                    statement.bindLong(7, obj.getValue("duration_weeks").jsonPrimitive.int.toLong())
                    statement.bindLong(8, obj.getValue("sessions_per_week").jsonPrimitive.int.toLong())
                    statement.bindLong(9, obj.getValue("estimated_minutes").jsonPrimitive.int.toLong())
                    statement.bindString(10, obj.getValue("target_audience").jsonPrimitive.content)
                    statement.bindString(11, obj.getValue("required_tier").jsonPrimitive.content)
                    statement.bindString(12, obj.getValue("days").jsonArray.toString())
                    statement.bindString(13, "builtin-plan-$id")
                    statement.bindLong(14, 0L)
                    statement.bindLong(15, 0L)
                    statement.executeInsert()
                    statement.clearBindings()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        const val SEED_ASSET: String = "seed/plans.json"
    }
}
