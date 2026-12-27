package com.toddvibeslop.tjinformationaggregation.school.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "school_snapshots",
    primaryKeys = ["sourceId", "accountKey", "termId", "kind", "revision"],
)
data class SnapshotEntity(
    val sourceId: String,
    val accountKey: String,
    val termId: String,
    val kind: String,
    val revision: Long,
    val payloadJson: String,
    val savedAtEpochMs: Long,
)

@Dao
interface SchoolSnapshotDao {
    @Query(
        """SELECT * FROM school_snapshots
           WHERE sourceId = :sourceId AND accountKey = :accountKey
             AND termId = :termId AND kind = :kind
           ORDER BY revision DESC""",
    )
    fun observe(
        sourceId: String,
        accountKey: String,
        termId: String,
        kind: String,
    ): Flow<List<SnapshotEntity>>

    @Query(
        """SELECT * FROM school_snapshots
           WHERE sourceId = :sourceId AND accountKey = :accountKey
             AND termId = :termId AND kind = :kind
           ORDER BY revision DESC LIMIT 1""",
    )
    suspend fun latest(
        sourceId: String,
        accountKey: String,
        termId: String,
        kind: String,
    ): SnapshotEntity?

    @Query(
        """SELECT COALESCE(MAX(revision), 0) FROM school_snapshots
           WHERE sourceId = :sourceId AND accountKey = :accountKey
             AND termId = :termId AND kind = :kind""",
    )
    suspend fun maxRevision(
        sourceId: String,
        accountKey: String,
        termId: String,
        kind: String,
    ): Long

    @Query("""SELECT payloadJson FROM school_snapshots
           WHERE sourceId = :source AND accountKey = :account AND termId = :term AND kind = 'archive'
           ORDER BY revision""")
    suspend fun archiveParts(source: String, account: String, term: String): List<String>

    @Query("""DELETE FROM school_snapshots
           WHERE sourceId = :source AND accountKey = :account AND termId = :term AND kind = 'archive'""")
    suspend fun clearArchive(source: String, account: String, term: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(snapshot: SnapshotEntity)

    @Query(
        """DELETE FROM school_snapshots
           WHERE sourceId = :sourceId AND accountKey = :accountKey
             AND termId = :termId AND kind = :kind AND revision = :revision""",
    )
    suspend fun deleteRevision(
        sourceId: String,
        accountKey: String,
        termId: String,
        kind: String,
        revision: Long,
    ): Int
}

@Database(entities = [SnapshotEntity::class], version = 1, exportSchema = false)
abstract class SchoolDatabase : RoomDatabase() {
    abstract fun snapshotDao(): SchoolSnapshotDao

    companion object {
        @Volatile
        private var instance: SchoolDatabase? = null

        fun get(context: Context): SchoolDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    SchoolDatabase::class.java,
                    "school_import.db",
                ).build().also { instance = it }
            }
    }
}
