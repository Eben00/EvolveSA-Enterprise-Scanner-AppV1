package com.evolvesa.scanner.data.local

import androidx.room.*
import com.evolvesa.scanner.model.ScanEntity
import com.evolvesa.scanner.model.ScanType
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {

    @Query("SELECT * FROM scans ORDER BY scannedAt DESC")
    fun getAllScans(): Flow<List<ScanEntity>>

    @Query("SELECT * FROM scans WHERE scanType = :type ORDER BY scannedAt DESC")
    fun getScansByType(type: ScanType): Flow<List<ScanEntity>>

    @Query("SELECT * FROM scans WHERE synced = 0 ORDER BY retryCount ASC, scannedAt ASC")
    suspend fun getPendingSyncScans(): List<ScanEntity>

    @Query("SELECT * FROM scans WHERE synced = 0 AND retryCount < :maxRetries ORDER BY scannedAt ASC LIMIT :limit")
    suspend fun getScansForSync(limit: Int, maxRetries: Int = 3): List<ScanEntity>

    @Query("SELECT COUNT(*) FROM scans WHERE synced = 0")
    fun getPendingSyncCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScan(scan: ScanEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScans(scans: List<ScanEntity>)

    @Update
    suspend fun updateScan(scan: ScanEntity)

    @Query("UPDATE scans SET synced = 1, syncedAt = :timestamp WHERE id = :scanId")
    suspend fun markAsSynced(scanId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE scans SET retryCount = retryCount + 1, errorMessage = :error WHERE id = :scanId")
    suspend fun incrementRetryCount(scanId: String, error: String?)

    @Delete
    suspend fun deleteScan(scan: ScanEntity)

    @Query("DELETE FROM scans WHERE synced = 1 AND syncedAt < :cutoffTime")
    suspend fun deleteOldSyncedScans(cutoffTime: Long)

    @Query("SELECT * FROM scans WHERE id = :id")
    suspend fun getScanById(id: String): ScanEntity?
}

@Database(
    entities = [ScanEntity::class],
    version = 1,
    exportSchema = true
)
abstract class ScanDatabase : RoomDatabase() {
    abstract fun scanDao(): ScanDao

    companion object {
        const val DATABASE_NAME = "evolvesa_scanner.db"
    }
}
