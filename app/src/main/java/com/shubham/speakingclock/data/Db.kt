package com.shubham.speakingclock.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.util.Locale

@Entity(tableName = "locations", indices = [Index("timeMillis")])
data class LocationRecord(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Time of the actual fix (not of the request). */
    val timeMillis: Long,
    /** Local date/time at the moment of recording, e.g. 18-12-2026 / 06:00 AM. */
    val date: String,
    val time: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyM: Float,
    val provider: String,
    val mapsLink: String,
) {
    companion object {
        fun link(lat: Double, lon: Double): String =
            String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", lat, lon)
    }
}

@Entity(tableName = "recipients")
data class Recipient(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val phone: String,
    val enabled: Boolean = true,
)

/** A wrong PIN entered on the lock screen. [photoFile] is an encrypted file in private storage, if captured. */
@Entity(tableName = "failed_attempts", indices = [Index("timeMillis")])
data class FailedAttempt(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMillis: Long,
    /** Consecutive wrong attempts at that moment (1 = first). */
    val attemptNo: Int,
    val photoFile: String? = null,
    /** Capture outcome, e.g. "Photo captured", "Camera unavailable – app in background". Empty = capture off. */
    val captureNote: String = "",
)

@Dao
interface FailedAttemptDao {
    @Insert suspend fun insert(a: FailedAttempt): Long
    @Update suspend fun update(a: FailedAttempt)
    @Query("SELECT * FROM failed_attempts ORDER BY timeMillis DESC LIMIT 200")
    fun observeAll(): Flow<List<FailedAttempt>>
    @Query("SELECT * FROM failed_attempts WHERE timeMillis > :after ORDER BY timeMillis DESC")
    suspend fun after(after: Long): List<FailedAttempt>
    @Query("SELECT * FROM failed_attempts WHERE photoFile IS NOT NULL ORDER BY timeMillis ASC")
    suspend fun withPhotos(): List<FailedAttempt>
    @Query("UPDATE failed_attempts SET photoFile = NULL, captureNote = 'Photo deleted' WHERE photoFile IS NOT NULL")
    suspend fun clearPhotoRefs()
    @Query("DELETE FROM failed_attempts") suspend fun deleteAll()
}

/** A to-do with a date and time; spoken (and notified) at [dueMillis]. */
@Entity(tableName = "tasks", indices = [Index("dueMillis")])
data class TaskItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val note: String = "",
    val dueMillis: Long,
    /** True once the reminder has been given (spoken or notified), so it is never repeated. */
    val announced: Boolean = false,
    val done: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Dao
interface TaskDao {
    @Query("SELECT * FROM tasks ORDER BY done ASC, dueMillis ASC") fun observeAll(): Flow<List<TaskItem>>
    @Query("SELECT * FROM tasks ORDER BY dueMillis ASC") suspend fun all(): List<TaskItem>
    @Query("SELECT * FROM tasks WHERE announced = 0 AND done = 0 ORDER BY dueMillis ASC LIMIT 1") suspend fun nextPending(): TaskItem?
    @Query("SELECT * FROM tasks WHERE announced = 0 AND done = 0 AND dueMillis <= :until ORDER BY dueMillis ASC")
    suspend fun dueBy(until: Long): List<TaskItem>
    @Insert suspend fun insert(t: TaskItem): Long
    @Update suspend fun update(t: TaskItem)
    @Query("UPDATE tasks SET announced = 1 WHERE id = :id") suspend fun markAnnounced(id: Long)
    @Query("DELETE FROM tasks WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM tasks WHERE done = 1") suspend fun deleteCompleted(): Int
    @Query("DELETE FROM tasks") suspend fun deleteAll()
}

/** A photo taken by an SMS "photo" command or by lost mode; [file] is encrypted in private storage. */
@Entity(tableName = "captured_photos", indices = [Index("timeMillis")])
data class CapturedPhoto(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timeMillis: Long,
    val source: String,          // e.g. "SMS photo (front)", "Lost mode"
    val file: String?,           // null when the capture failed
    val note: String = "",
)

@Dao
interface CapturedPhotoDao {
    @Insert suspend fun insert(p: CapturedPhoto): Long
    @Query("SELECT * FROM captured_photos ORDER BY timeMillis DESC LIMIT 200") fun observeAll(): Flow<List<CapturedPhoto>>
    @Query("SELECT * FROM captured_photos WHERE file IS NOT NULL ORDER BY timeMillis ASC") suspend fun withFiles(): List<CapturedPhoto>
    @Query("UPDATE captured_photos SET file = NULL, note = 'Photo deleted' WHERE file IS NOT NULL") suspend fun clearFiles()
    @Query("DELETE FROM captured_photos") suspend fun deleteAll()
}

/** A file locked in S-Prime's encrypted vault (media lock). [file] is the encrypted blob in private storage. */
@Entity(tableName = "vault_items", indices = [Index("addedAt")])
data class VaultItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val mime: String,
    val sizeBytes: Long,
    val file: String,
    val isImage: Boolean,
    val addedAt: Long = System.currentTimeMillis(),
)

@Dao
interface VaultDao {
    @Insert suspend fun insert(v: VaultItem): Long
    @Query("SELECT * FROM vault_items ORDER BY addedAt DESC") fun observeAll(): Flow<List<VaultItem>>
    @Query("SELECT * FROM vault_items ORDER BY addedAt DESC") suspend fun all(): List<VaultItem>
    @Query("SELECT * FROM vault_items WHERE id = :id") suspend fun get(id: Long): VaultItem?
    @Query("DELETE FROM vault_items WHERE id = :id") suspend fun delete(id: Long)
}

/** Free-text note for the notepad. */
@Entity(tableName = "notes", indices = [Index("updatedAt")])
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val body: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC") fun observeAll(): Flow<List<Note>>
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC") suspend fun all(): List<Note>
    @Insert suspend fun insert(n: Note): Long
    @Update suspend fun update(n: Note)
    @Query("DELETE FROM notes WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM notes") suspend fun deleteAll()
}

@Dao
interface LocationDao {
    @Insert suspend fun insert(r: LocationRecord): Long
    @Query("SELECT * FROM locations ORDER BY timeMillis DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<LocationRecord>>
    @Query("SELECT * FROM locations ORDER BY timeMillis DESC LIMIT 1")
    fun observeLast(): Flow<LocationRecord?>
    @Query("SELECT * FROM locations ORDER BY timeMillis DESC LIMIT 1")
    suspend fun last(): LocationRecord?
    @Query("SELECT * FROM locations WHERE timeMillis >= :from AND timeMillis < :to ORDER BY timeMillis ASC")
    suspend fun between(from: Long, to: Long): List<LocationRecord>
    @Query("SELECT COUNT(*) FROM locations") fun observeCount(): Flow<Int>
    @Query("DELETE FROM locations WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM locations WHERE timeMillis < :before") suspend fun deleteOlderThan(before: Long): Int
    @Query("DELETE FROM locations") suspend fun deleteAll()
}

@Dao
interface RecipientDao {
    @Query("SELECT * FROM recipients ORDER BY id") fun observeAll(): Flow<List<Recipient>>
    @Query("SELECT * FROM recipients ORDER BY id") suspend fun all(): List<Recipient>
    @Query("SELECT * FROM recipients WHERE enabled = 1 ORDER BY id") suspend fun enabled(): List<Recipient>
    @Query("SELECT COUNT(*) FROM recipients") suspend fun count(): Int
    @Insert suspend fun insert(r: Recipient): Long
    @Update suspend fun update(r: Recipient)
    @Delete suspend fun delete(r: Recipient)
    @Query("DELETE FROM recipients") suspend fun deleteAll()
}

/**
 * v2 adds failed_attempts, v3 adds tasks and notes. Migrations only create new tables, so existing
 * location history and recipients are always kept.
 */
@Database(
    entities = [LocationRecord::class, Recipient::class, FailedAttempt::class, TaskItem::class, Note::class, CapturedPhoto::class, VaultItem::class],
    version = 5, exportSchema = true,
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun locations(): LocationDao
    abstract fun recipients(): RecipientDao
    abstract fun failedAttempts(): FailedAttemptDao
    abstract fun tasks(): TaskDao
    abstract fun notes(): NoteDao
    abstract fun capturedPhotos(): CapturedPhotoDao
    abstract fun vault(): VaultDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "speaking_clock.db").build()
    }
}
