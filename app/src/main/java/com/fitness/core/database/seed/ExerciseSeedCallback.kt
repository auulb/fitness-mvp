package com.fitness.core.database.seed

import android.content.Context
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * 首次安装（或首次建库）时在 Room onCreate 事务中原子导入 80 个预置动作。
 * 与数据库同生命周期执行，不阻塞主线程且不产生半导入状态。
 */
class ExerciseSeedCallback(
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
        val count = db.query("SELECT COUNT(*) FROM exercises").use { cursor ->
            if (cursor.moveToFirst()) cursor.getLong(0) else 0L
        }
        if (count == 0L) seedInto(db)
    }

    private fun seedInto(db: SupportSQLiteDatabase) {
        val jsonText = context.assets.open(SEED_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        val array = Json.parseToJsonElement(jsonText).jsonArray
        val sql = """
            INSERT INTO exercises (
                id, slug, name_zh, body_part, equipment, difficulty, is_free,
                default_sets, default_reps, rest_seconds,
                steps_json, mistakes_json, breathing_tip,
                lottie_asset, thumbnail_asset, substitution_ids_json, secondary_muscles_json
            ) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """.trimIndent()

        db.beginTransaction()
        try {
            db.compileStatement(sql).use { statement ->
            for (element in array) {
                val obj = element.jsonObject
                statement.bindLong(1, obj.getValue("id").jsonPrimitive.long)
                statement.bindString(2, obj.getValue("slug").jsonPrimitive.content)
                statement.bindString(3, obj.getValue("name_zh").jsonPrimitive.content)
                statement.bindString(4, obj.getValue("body_part").jsonPrimitive.content)
                statement.bindString(5, obj.getValue("equipment").jsonPrimitive.content)
                statement.bindLong(6, obj.getValue("difficulty").jsonPrimitive.int.toLong())
                statement.bindLong(7, if (obj.getValue("is_free").jsonPrimitive.boolean) 1L else 0L)
                statement.bindLong(8, obj.getValue("default_sets").jsonPrimitive.int.toLong())
                statement.bindLong(9, obj.getValue("default_reps").jsonPrimitive.int.toLong())
                statement.bindLong(10, obj.getValue("rest_seconds").jsonPrimitive.int.toLong())
                statement.bindString(11, obj.getValue("steps_json").jsonPrimitive.content)
                statement.bindString(12, obj.getValue("mistakes_json").jsonPrimitive.content)
                statement.bindString(13, obj.getValue("breathing_tip").jsonPrimitive.content)
                statement.bindString(14, obj.getValue("lottie_asset").jsonPrimitive.content)
                statement.bindString(15, obj.getValue("thumbnail_asset").jsonPrimitive.content)
                statement.bindString(16, obj.getValue("substitution_ids_json").jsonPrimitive.content)
                statement.bindString(17, obj.getValue("secondary_muscles_json").jsonPrimitive.content)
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
        const val SEED_ASSET: String = "seed/exercises.json"
    }
}
