package com.evolvesa.scanner.data.repository

import com.evolvesa.scanner.data.local.ScanDao
import com.evolvesa.scanner.data.remote.*
import com.evolvesa.scanner.model.*
import com.evolvesa.scanner.util.NetworkUtils
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repository for scan operations with offline-first architecture
 * 
 * Features:
 * - Local persistence via Room
 * - Background sync via WorkManager
 * - Conflict resolution
 * - Retry logic with exponential backoff
 */
@Singleton
class ScanRepository @Inject constructor(
    private val scanDao: ScanDao,
    private val apiService: ScanApiService,
    private val networkUtils: NetworkUtils,
    private val gson: Gson
) {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    /**
     * Save a driver's license scan locally
     */
    suspend fun saveLicenseScan(license: DriversLicense): Result<String> {
        return try {
            val scanId = UUID.randomUUID().toString()
            val entity = ScanEntity(
                id = scanId,
                scanType = ScanType.DRIVERS_LICENSE,
                scannedData = gson.toJson(license),
                synced = false,
                scannedAt = System.currentTimeMillis()
            )

            scanDao.insertScan(entity)
            Timber.i("License scan saved locally: $scanId")

            // Attempt immediate sync if online
            if (networkUtils.isNetworkAvailable()) {
                syncScan(entity)
            }

            Result.success(scanId)
        } catch (e: Exception) {
            Timber.e(e, "Failed to save license scan")
            Result.failure(e)
        }
    }

    /**
     * Save a vehicle disk scan locally
     */
    suspend fun saveVehicleScan(disk: VehicleDisk): Result<String> {
        return try {
            val scanId = UUID.randomUUID().toString()
            val entity = ScanEntity(
                id = scanId,
                scanType = ScanType.VEHICLE_DISK,
                scannedData = gson.toJson(disk),
                synced = false,
                scannedAt = System.currentTimeMillis()
            )

            scanDao.insertScan(entity)
            Timber.i("Vehicle scan saved locally: $scanId")

            if (networkUtils.isNetworkAvailable()) {
                syncScan(entity)
            }

            Result.success(scanId)
        } catch (e: Exception) {
            Timber.e(e, "Failed to save vehicle scan")
            Result.failure(e)
        }
    }

    /**
     * Get all scans as Flow
     */
    fun getAllScans(): Flow<List<ScanEntity>> = scanDao.getAllScans()

    /**
     * Get scans by type
     */
    fun getScansByType(type: ScanType): Flow<List<ScanEntity>> = scanDao.getScansByType(type)

    /**
     * Get pending sync count
     */
    fun getPendingSyncCount(): Flow<Int> = scanDao.getPendingSyncCount()

    /**
     * Sync a single scan to server
     */
    suspend fun syncScan(entity: ScanEntity): ApiResult<ScanResponse> {
        return try {
            val response = when (entity.scanType) {
                ScanType.DRIVERS_LICENSE -> {
                    val license = gson.fromJson(entity.scannedData, DriversLicense::class.java)
                    uploadLicense(license, entity.id, entity.scannedAt)
                }
                ScanType.VEHICLE_DISK -> {
                    val disk = gson.fromJson(entity.scannedData, VehicleDisk::class.java)
                    uploadVehicle(disk, entity.id, entity.scannedAt)
                }
            }

            when {
                response.isSuccessful -> {
                    scanDao.markAsSynced(entity.id)
                    Timber.i("Scan synced successfully: ${entity.id}")
                    ApiResult.Success(response.body()!!)
                }
                response.code() == 401 -> {
                    Timber.w("Unauthorized - token may be expired")
                    ApiResult.Unauthorized
                }
                else -> {
                    val errorMsg = response.errorBody()?.string() ?: "Unknown error"
                    scanDao.incrementRetryCount(entity.id, errorMsg)
                    Timber.w("Sync failed for ${entity.id}: $errorMsg")
                    ApiResult.Error(response.code(), errorMsg)
                }
            }
        } catch (e: Exception) {
            Timber.e(e, "Network error during sync")
            scanDao.incrementRetryCount(entity.id, e.message)
            ApiResult.NetworkError(e.message ?: "Network error")
        }
    }

    /**
     * Sync all pending scans (called by WorkManager)
     */
    suspend fun syncPendingScans(batchSize: Int = 10): SyncResult {
        if (!networkUtils.isNetworkAvailable()) {
            return SyncResult.NoNetwork
        }

        val pendingScans = scanDao.getScansForSync(batchSize)
        if (pendingScans.isEmpty()) {
            return SyncResult.NothingToSync
        }

        var successCount = 0
        var failureCount = 0
        val failures = mutableListOf<String>()

        // Try batch upload first
        val batchResult = tryBatchUpload(pendingScans)

        if (batchResult is ApiResult.Success) {
            // Mark all as synced
            pendingScans.forEach { scanDao.markAsSynced(it.id) }
            return SyncResult.Success(pendingScans.size, 0)
        }

        // Fall back to individual uploads
        pendingScans.forEach { scan ->
            when (val result = syncScan(scan)) {
                is ApiResult.Success -> successCount++
                is ApiResult.Error -> {
                    failureCount++
                    failures.add("${scan.id}: ${result.message}")
                }
                is ApiResult.NetworkError -> {
                    failureCount++
                    failures.add("${scan.id}: Network error")
                    return SyncResult.PartialSuccess(successCount, failureCount, failures)
                }
                is ApiResult.Unauthorized -> return SyncResult.Unauthorized
            }
        }

        return when {
            failureCount == 0 -> SyncResult.Success(successCount, 0)
            successCount == 0 -> SyncResult.CompleteFailure(failures)
            else -> SyncResult.PartialSuccess(successCount, failureCount, failures)
        }
    }

    /**
     * Attempt batch upload
     */
    private suspend fun tryBatchUpload(scans: List<ScanEntity>): ApiResult<BatchScanResponse> {
        val scanItems = scans.map { entity ->
            val dataMap = gson.fromJson(entity.scannedData, Map::class.java) as Map<String, Any>
            ScanItemRequest(
                scanId = entity.id,
                scanType = entity.scanType.name,
                data = dataMap,
                scannedAt = entity.scannedAt
            )
        }

        return try {
            val response = apiService.uploadBatchScans(BatchScanRequest(scanItems))
            if (response.isSuccessful && response.body()?.success == true) {
                ApiResult.Success(response.body()!!)
            } else {
                ApiResult.Error(response.code(), response.errorBody()?.string() ?: "Batch upload failed")
            }
        } catch (e: Exception) {
            ApiResult.NetworkError(e.message ?: "Network error")
        }
    }

    private suspend fun uploadLicense(
        license: DriversLicense, 
        scanId: String, 
        scannedAt: Long
    ) = apiService.uploadLicenseScan(
        LicenseScanRequest(
            scanId = scanId,
            idNumber = license.idNumber,
            surname = license.surname,
            initials = license.initials,
            licenseNumber = license.licenseNumber,
            validFrom = dateFormat.format(license.validFrom),
            validTo = dateFormat.format(license.validTo),
            vehicleCodes = license.vehicleCodes,
            restrictions = license.restrictions,
            scannedAt = scannedAt,
            deviceId = networkUtils.getDeviceId()
        )
    )

    private suspend fun uploadVehicle(
        disk: VehicleDisk, 
        scanId: String, 
        scannedAt: Long
    ) = apiService.uploadVehicleScan(
        VehicleScanRequest(
            scanId = scanId,
            registrationNumber = disk.registrationNumber,
            vin = disk.vin,
            engineNumber = disk.engineNumber,
            make = disk.make,
            model = disk.model,
            vehicleType = disk.vehicleType,
            color = disk.color,
            expiryDate = dateFormat.format(disk.expiryDate),
            licenseNumber = disk.licenseNumber,
            tareWeight = disk.tareWeight,
            grossVehicleMass = disk.grossVehicleMass,
            seatingCapacity = disk.seatingCapacity,
            scannedAt = scannedAt,
            deviceId = networkUtils.getDeviceId()
        )
    )

    /**
     * Clean up old synced scans (call periodically)
     */
    suspend fun cleanupOldScans(olderThanDays: Int = 30) {
        val cutoff = System.currentTimeMillis() - (olderThanDays * 24 * 60 * 60 * 1000)
        scanDao.deleteOldSyncedScans(cutoff)
        Timber.i("Cleaned up scans older than $olderThanDays days")
    }
}

sealed class SyncResult {
    data class Success(val uploaded: Int, val failed: Int) : SyncResult()
    data class PartialSuccess(val uploaded: Int, val failed: Int, val failures: List<String>) : SyncResult()
    data class CompleteFailure(val failures: List<String>) : SyncResult()
    object NoNetwork : SyncResult()
    object NothingToSync : SyncResult()
    object Unauthorized : SyncResult()
}
