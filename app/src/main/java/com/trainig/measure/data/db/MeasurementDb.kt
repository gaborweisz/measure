package com.trainig.measure.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * A saved measurement. The full result (contours, fits) lives in a JSON file next to the
 * image, because contours can exceed what fits comfortably in a database row.
 */
@Entity(tableName = "measurements")
data class MeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    val imagePath: String,
    val thumbPath: String,
    val resultPath: String,
    /** Main values in mm, for the list (e.g. "40.0 × 40.0 · Ø 12.4"). Rendered per unit at display time. */
    val summaryJson: String,
)

@Dao
interface MeasurementDao {
    @Query("SELECT * FROM measurements ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MeasurementEntity>>

    @Query("SELECT * FROM measurements ORDER BY createdAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<MeasurementEntity>>

    @Query("SELECT * FROM measurements WHERE id = :id")
    suspend fun get(id: Long): MeasurementEntity?

    @Query("SELECT * FROM measurements ORDER BY createdAt DESC")
    suspend fun all(): List<MeasurementEntity>

    @Insert
    suspend fun insert(e: MeasurementEntity): Long

    @Update
    suspend fun update(e: MeasurementEntity)

    @Query("UPDATE measurements SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM measurements WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [MeasurementEntity::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun measurements(): MeasurementDao
}
