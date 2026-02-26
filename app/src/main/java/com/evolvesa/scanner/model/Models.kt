package com.evolvesa.scanner.model

import android.os.Parcelable
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.parcelize.Parcelize
import java.util.Date

/**
 * South African Driver's License data model
 * Extracted from PDF417 barcode
 */
@Parcelize
data class DriversLicense(
    val idNumber: String,
    val surname: String,
    val initials: String,
    val licenseNumber: String,
    val validFrom: Date,
    val validTo: Date,
    val vehicleCodes: List<String>,
    val restrictions: String? = null,
    val idNumberType: IdNumberType = IdNumberType.SOUTH_AFRICAN,
    val countryOfIssue: String = "ZA",
    val driverRestrictions: List<String> = emptyList(),
    val licenseNumberType: String = "EC1",
    val professionalDrivingPermit: ProfessionalDrivingPermit? = null,
    val vehicleCategories: List<VehicleCategory> = emptyList()
) : Parcelable {

    companion object {
        const val PDF417_HEADER = "DRIVING LICENCE"
        const val PDF417_VERSION = "01"
    }
}

enum class IdNumberType {
    SOUTH_AFRICAN,
    FOREIGN,
    REFUGEE,
    OTHER
}

@Parcelize
data class ProfessionalDrivingPermit(
    val prdpCode: String,
    val validFrom: Date,
    val validTo: Date
) : Parcelable

@Parcelize
data class VehicleCategory(
    val code: String,
    val description: String,
    val issueDate: Date,
    val expiryDate: Date
) : Parcelable

/**
 * Vehicle License Disk data model
 */
@Parcelize
data class VehicleDisk(
    val registrationNumber: String,
    val vin: String,
    val engineNumber: String,
    val make: String,
    val model: String,
    val vehicleType: String,
    val color: String,
    val expiryDate: Date,
    val licenseNumber: String,
    val tareWeight: Int? = null,
    val grossVehicleMass: Int? = null,
    val seatingCapacity: Int? = null,
    val fuelType: String? = null,
    val yearOfManufacture: Int? = null,
    val rawOcrText: String = ""
) : Parcelable {

    fun isExpired(): Boolean {
        return Date().after(expiryDate)
    }

    fun daysUntilExpiry(): Int {
        val diff = expiryDate.time - Date().time
        return (diff / (1000 * 60 * 60 * 24)).toInt()
    }
}

/**
 * Scan result wrapper with metadata
 */
sealed class ScanResult<out T> {
    data class Success<T>(val data: T, val confidence: Float) : ScanResult<T>()
    data class Error(val exception: ScanException) : ScanResult<Nothing>()
    object Loading : ScanResult<Nothing>()
}

sealed class ScanException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidBarcode(message: String) : ScanException(message)
    class ParseError(message: String, cause: Throwable? = null) : ScanException(message, cause)
    class NetworkError(message: String, cause: Throwable? = null) : ScanException(message, cause)
    class OcrError(message: String, cause: Throwable? = null) : ScanException(message, cause)
    class CameraError(message: String) : ScanException(message)
    class CardNotDetected(message: String) : ScanException(message)
    class AuthenticationError(message: String) : ScanException(message)
}

/**
 * Entity for Room database - stored scans
 */
@Entity(tableName = "scans")
data class ScanEntity(
    @PrimaryKey val id: String = java.util.UUID.randomUUID().toString(),
    val scanType: ScanType,
    val scannedData: String, // JSON serialized
    val scannedAt: Long = System.currentTimeMillis(),
    val synced: Boolean = false,
    val syncedAt: Long? = null,
    val retryCount: Int = 0,
    val errorMessage: String? = null
)

enum class ScanType {
    DRIVERS_LICENSE,
    VEHICLE_DISK
}

/**
 * Card detection result for alignment
 */
@Parcelize
data class CardDetectionResult(
    val detected: Boolean,
    val boundingBox: android.graphics.Rect? = null,
    val corners: List<android.graphics.PointF>? = null,
    val confidence: Float = 0f,
    val cardType: CardType = CardType.UNKNOWN
) : Parcelable

enum class CardType {
    DRIVERS_LICENSE,
    VEHICLE_DISK,
    UNKNOWN
}
