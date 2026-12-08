package nl.constantdynamics.powerbooster.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import kotlinx.coroutines.flow.Flow

/** One day's plan, stored whole as JSON: the planner's own model, so nothing gets lost in translation. */
@Entity(tableName = "day_plan")
data class DayPlanEntity(
    @PrimaryKey val date: String,
    val json: String,
    val updatedAt: Long,
)

/** What happened with one moment on one day; the basis for learning. */
@Entity(tableName = "moment_log", primaryKeys = ["date", "slot"])
data class LogEntity(
    val date: String,
    val slot: String,
    val json: String,
)

@Entity(tableName = "exercise_pref")
data class ExercisePrefEntity(
    @PrimaryKey val id: String,
    val favorite: Boolean,
    val excluded: Boolean,
)

@Dao
interface PlanDao {
    @Query("SELECT * FROM day_plan WHERE date = :date")
    suspend fun get(date: String): DayPlanEntity?

    @Query("SELECT * FROM day_plan WHERE date BETWEEN :from AND :to ORDER BY date")
    suspend fun between(from: String, to: String): List<DayPlanEntity>

    @Query("SELECT * FROM day_plan ORDER BY date")
    suspend fun all(): List<DayPlanEntity>

    @Upsert
    suspend fun upsert(e: DayPlanEntity)

    @Upsert
    suspend fun upsertAll(e: List<DayPlanEntity>)

    @Query("DELETE FROM day_plan WHERE date < :before")
    suspend fun deleteBefore(before: String)

    @Query("DELETE FROM day_plan")
    suspend fun deleteAll()
}

@Dao
interface LogDao {
    @Upsert
    suspend fun upsertAll(e: List<LogEntity>)

    @Query("SELECT * FROM moment_log WHERE date >= :from ORDER BY date")
    suspend fun since(from: String): List<LogEntity>

    @Query("SELECT * FROM moment_log ORDER BY date")
    suspend fun all(): List<LogEntity>

    @Query("DELETE FROM moment_log")
    suspend fun deleteAll()
}

@Dao
interface PrefDao {
    @Query("SELECT * FROM exercise_pref")
    fun observe(): Flow<List<ExercisePrefEntity>>

    @Query("SELECT * FROM exercise_pref")
    suspend fun all(): List<ExercisePrefEntity>

    @Upsert
    suspend fun upsert(e: ExercisePrefEntity)

    @Upsert
    suspend fun upsertAll(e: List<ExercisePrefEntity>)

    @Query("DELETE FROM exercise_pref")
    suspend fun deleteAll()
}

@Database(
    entities = [DayPlanEntity::class, LogEntity::class, ExercisePrefEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDb : RoomDatabase() {
    abstract fun plans(): PlanDao
    abstract fun log(): LogDao
    abstract fun prefs(): PrefDao

    companion object {
        /** Schema changes get a migration here, from the first version on; the schemas are in app/schemas. */
        val MIGRATIONS: Array<Migration> = emptyArray()

        fun open(context: Context, name: String = "powerbooster.db"): AppDb =
            Room.databaseBuilder(context, AppDb::class.java, name)
                .addMigrations(*MIGRATIONS)
                .build()
    }
}
