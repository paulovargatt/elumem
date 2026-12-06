package com.paulo.elumem.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** One "say" act waiting for the server's answer. Sent strictly in [seq] order. */
@Entity(tableName = "acts", indices = [Index(value = ["id"], unique = true), Index(value = ["recording"])])
internal data class ActRow(
    @PrimaryKey(autoGenerate = true) val seq: Long = 0,
    val id: String, // the act id (UUID): the same on every resend, so the server never logs it twice
    val kind: String, // "text" | "voice"
    val text: String?, // null while a voice note is still being transcribed
    val images: String = "", // absolute paths of the copied images, '\n'-separated, in order
    val recording: String? = null,
    val createdAt: Long,
    val attempts: Int = 0,
    val error: String? = null, // set = failed for good (skipped until retried or removed)
) {
    fun imageFiles(): List<String> = if (images.isEmpty()) emptyList() else images.split('\n')
}

@Entity(tableName = "recordings")
internal data class RecordingRow(
    @PrimaryKey val id: String,
    val createdAt: Long,
    val durationMs: Long? = null,
    val total: Int? = null, // known once finished
)

/** A piece of a recording, transcribed on its own (in order) with its own stable act id. */
@Entity(tableName = "segments", primaryKeys = ["recording", "idx"])
internal data class SegmentRow(
    val recording: String,
    val idx: Int,
    val path: String,
    val mime: String,
    val actId: String,
    val text: String? = null,
    val attempts: Int = 0,
    val error: String? = null,
)

@Dao
internal interface OutboxDao {
    @Insert suspend fun insertAct(a: ActRow): Long
    @Update suspend fun updateAct(a: ActRow)
    @Query("SELECT * FROM acts ORDER BY seq") fun actsFlow(): Flow<List<ActRow>>
    @Query("SELECT * FROM acts ORDER BY seq") suspend fun acts(): List<ActRow>
    @Query("SELECT * FROM acts WHERE error IS NULL ORDER BY seq LIMIT 1") suspend fun head(): ActRow?
    @Query("SELECT * FROM acts WHERE id = :id") suspend fun act(id: String): ActRow?
    @Query("SELECT * FROM acts WHERE recording = :rec LIMIT 1") suspend fun actFor(rec: String): ActRow?
    @Query("SELECT * FROM acts WHERE recording = :rec LIMIT 1") fun actForFlow(rec: String): Flow<ActRow?>
    @Query("DELETE FROM acts WHERE id = :id") suspend fun deleteAct(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertRecording(r: RecordingRow)
    @Update suspend fun updateRecording(r: RecordingRow)
    @Query("SELECT * FROM recordings WHERE id = :id") suspend fun recording(id: String): RecordingRow?
    @Query("SELECT * FROM recordings WHERE id = :id") fun recordingFlow(id: String): Flow<RecordingRow?>
    @Query("SELECT * FROM recordings") suspend fun recordings(): List<RecordingRow>
    @Query("DELETE FROM recordings WHERE id = :id") suspend fun deleteRecording(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertSegment(s: SegmentRow): Long
    @Update suspend fun updateSegment(s: SegmentRow)
    @Query("SELECT * FROM segments WHERE recording = :rec ORDER BY idx") suspend fun segments(rec: String): List<SegmentRow>
    @Query("SELECT * FROM segments WHERE recording = :rec ORDER BY idx") fun segmentsFlow(rec: String): Flow<List<SegmentRow>>
    @Query("SELECT * FROM segments WHERE recording = :rec AND idx = :idx") suspend fun segment(rec: String, idx: Int): SegmentRow?
    @Query(
        "SELECT s.* FROM segments s JOIN recordings r ON r.id = s.recording " +
            "WHERE s.text IS NULL AND s.error IS NULL ORDER BY r.createdAt, s.recording, s.idx LIMIT 1"
    )
    suspend fun nextSegment(): SegmentRow?
    @Query("DELETE FROM segments WHERE recording = :rec") suspend fun deleteSegments(rec: String)

    @Query("SELECT (SELECT COUNT(*) FROM acts WHERE error IS NULL) + (SELECT COUNT(*) FROM segments WHERE text IS NULL AND error IS NULL)")
    suspend fun work(): Int

    @Query("DELETE FROM acts") suspend fun clearActs()
    @Query("DELETE FROM recordings") suspend fun clearRecordings()
    @Query("DELETE FROM segments") suspend fun clearSegments()
}

@Database(entities = [ActRow::class, RecordingRow::class, SegmentRow::class], version = 1, exportSchema = true)
internal abstract class OutboxDb : RoomDatabase() {
    abstract fun dao(): OutboxDao

    companion object {
        @Volatile private var instance: OutboxDb? = null

        fun get(ctx: Context): OutboxDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(ctx.applicationContext, OutboxDb::class.java, "outbox.db")
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
                .also { instance = it }
        }

        /** Tests: use an in-memory database (or null to forget). */
        fun use(db: OutboxDb?) = synchronized(this) {
            instance?.takeIf { it !== db }?.close()
            instance = db
        }
    }
}
