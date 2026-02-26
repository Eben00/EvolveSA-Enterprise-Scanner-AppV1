package com.evolvesa.scanner.data.remote

import com.evolvesa.scanner.model.DriversLicense
import com.evolvesa.scanner.model.VehicleDisk
import com.google.gson.annotations.SerializedName
import retrofit2.Response
import retrofit2.http.*

/**
 * API Service for EvolveSA Enterprise Scanner
 * 
 * Endpoints for syncing scanned data to backend
 */
interface ScanApiService {

    @POST("api/v1/scans/license")
    suspend fun uploadLicenseScan(
        @Body request: LicenseScanRequest
    ): Response<ScanResponse>

    @POST("api/v1/scans/vehicle")
    suspend fun uploadVehicleScan(
        @Body request: VehicleScanRequest
    ): Response<ScanResponse>

    @POST("api/v1/scans/batch")
    suspend fun uploadBatchScans(
        @Body request: BatchScanRequest
    ): Response<BatchScanResponse>

    @GET("api/v1/scans/status/{scanId}")
    suspend fun getScanStatus(
        @Path("scanId") scanId: String
    ): Response<ScanStatusResponse>

    @POST("api/v1/auth/refresh")
    suspend fun refreshToken(
        @Body request: RefreshTokenRequest
    ): Response<TokenResponse>
}

data class LicenseScanRequest(
    @SerializedName("scan_id") val scanId: String,
    @SerializedName("id_number") val idNumber: String,
    @SerializedName("surname") val surname: String,
    @SerializedName("initials") val initials: String,
    @SerializedName("license_number") val licenseNumber: String,
    @SerializedName("valid_from") val validFrom: String,
    @SerializedName("valid_to") val validTo: String,
    @SerializedName("vehicle_codes") val vehicleCodes: List<String>,
    @SerializedName("restrictions") val restrictions: String?,
    @SerializedName("scanned_at") val scannedAt: Long,
    @SerializedName("device_id") val deviceId: String
)

data class VehicleScanRequest(
    @SerializedName("scan_id") val scanId: String,
    @SerializedName("registration_number") val registrationNumber: String,
    @SerializedName("vin") val vin: String,
    @SerializedName("engine_number") val engineNumber: String,
    @SerializedName("make") val make: String,
    @SerializedName("model") val model: String,
    @SerializedName("vehicle_type") val vehicleType: String,
    @SerializedName("color") val color: String,
    @SerializedName("expiry_date") val expiryDate: String,
    @SerializedName("license_number") val licenseNumber: String,
    @SerializedName("tare_weight") val tareWeight: Int?,
    @SerializedName("gross_vehicle_mass") val grossVehicleMass: Int?,
    @SerializedName("seating_capacity") val seatingCapacity: Int?,
    @SerializedName("scanned_at") val scannedAt: Long,
    @SerializedName("device_id") val deviceId: String
)

data class BatchScanRequest(
    @SerializedName("scans") val scans: List<ScanItemRequest>
)

data class ScanItemRequest(
    @SerializedName("scan_id") val scanId: String,
    @SerializedName("scan_type") val scanType: String,
    @SerializedName("data") val data: Map<String, Any>,
    @SerializedName("scanned_at") val scannedAt: Long
)

data class ScanResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("scan_id") val scanId: String,
    @SerializedName("message") val message: String?,
    @SerializedName("server_scan_id") val serverScanId: String?
)

data class BatchScanResponse(
    @SerializedName("success") val success: Boolean,
    @SerializedName("processed") val processed: Int,
    @SerializedName("failed") val failed: Int,
    @SerializedName("failures") val failures: List<BatchFailure>?
)

data class BatchFailure(
    @SerializedName("scan_id") val scanId: String,
    @SerializedName("error") val error: String
)

data class ScanStatusResponse(
    @SerializedName("scan_id") val scanId: String,
    @SerializedName("status") val status: String,
    @SerializedName("verified") val verified: Boolean,
    @SerializedName("verified_at") val verifiedAt: String?
)

data class RefreshTokenRequest(
    @SerializedName("refresh_token") val refreshToken: String
)

data class TokenResponse(
    @SerializedName("access_token") val accessToken: String,
    @SerializedName("refresh_token") val refreshToken: String,
    @SerializedName("expires_in") val expiresIn: Int,
    @SerializedName("token_type") val tokenType: String
)

sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(val code: Int, val message: String) : ApiResult<Nothing>()
    data class NetworkError(val message: String) : ApiResult<Nothing>()
    object Unauthorized : ApiResult<Nothing>()
}
