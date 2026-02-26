package com.evolvesa.scanner.pdf417

import com.evolvesa.scanner.model.*
import com.evolvesa.scanner.util.SaIdValidator
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.*
import javax.inject.Inject
import javax.inject.Singleton

/**
 * South African Driver's License PDF417 Decoder
 * 
 * SA Driver's Licenses use PDF417 barcodes with specific encoding:
 * - Header: "DRIVING LICENCE" or similar
 * - Version: "01" (current standard)
 * - Delimiter: typically 0x1D (GS) or 0x1E (RS)
 * - Fields are position-based with specific offsets
 */
@Singleton
class SaLicensePdf417Decoder @Inject constructor() {

    companion object {
        // PDF417 field positions for SA Driver's License (Version 01)
        // Based on South African Department of Transport standards
        private const val FIELD_ID_NUMBER = 0
        private const val FIELD_SURNAME = 1
        private const val FIELD_INITIALS = 2
        private const val FIELD_LICENSE_NUMBER = 3
        private const val FIELD_VALID_FROM = 4
        private const val FIELD_VALID_TO = 5
        private const val FIELD_VEHICLE_CODES = 6
        private const val FIELD_RESTRICTIONS = 7
        private const val FIELD_ID_TYPE = 8
        private const val FIELD_COUNTRY = 9
        private const val FIELD_DRIVER_RESTRICTIONS = 10
        private const val FIELD_LICENSE_TYPE = 11
        private const val FIELD_PRDP = 12

        private const val DATE_FORMAT = "yyyyMMdd"
        private const val ALT_DATE_FORMAT = "dd/MM/yyyy"

        // Delimiters used in SA license encoding
        private val DELIMITERS = listOf(0x1D.toChar(), 0x1E.toChar(), 0x1C.toChar(), '|')
    }

    /**
     * Decode raw PDF417 barcode data into structured DriversLicense object
     */
    fun decode(rawData: String): Result<DriversLicense> {
        return try {
            Timber.d("Decoding PDF417 data: ${rawData.take(100)}...")

            // Clean and normalize the input
            val cleanedData = cleanRawData(rawData)

            // Parse fields based on delimiter
            val fields = parseFields(cleanedData)

            if (fields.isEmpty()) {
                return Result.failure(ScanException.ParseError("No fields found in barcode data"))
            }

            // Extract and validate ID number
            val idNumber = fields.getOrNull(FIELD_ID_NUMBER)?.trim() 
                ?: return Result.failure(ScanException.ParseError("ID number field missing"))

            if (!SaIdValidator.isValid(idNumber)) {
                Timber.w("Invalid SA ID number format: $idNumber")
                // Don't fail - might be foreign license
            }

            // Parse dates
            val validFrom = parseDate(fields.getOrNull(FIELD_VALID_FROM))
                ?: return Result.failure(ScanException.ParseError("Invalid valid-from date"))

            val validTo = parseDate(fields.getOrNull(FIELD_VALID_TO))
                ?: return Result.failure(ScanException.ParseError("Invalid valid-to date"))

            // Parse vehicle codes
            val vehicleCodes = parseVehicleCodes(fields.getOrNull(FIELD_VEHICLE_CODES))

            // Build license object
            val license = DriversLicense(
                idNumber = idNumber,
                surname = fields.getOrNull(FIELD_SURNAME)?.trim() ?: "",
                initials = fields.getOrNull(FIELD_INITIALS)?.trim() ?: "",
                licenseNumber = fields.getOrNull(FIELD_LICENSE_NUMBER)?.trim() ?: "",
                validFrom = validFrom,
                validTo = validTo,
                vehicleCodes = vehicleCodes,
                restrictions = fields.getOrNull(FIELD_RESTRICTIONS)?.trim(),
                idNumberType = parseIdNumberType(fields.getOrNull(FIELD_ID_TYPE)),
                countryOfIssue = fields.getOrNull(FIELD_COUNTRY)?.trim() ?: "ZA",
                driverRestrictions = parseDriverRestrictions(fields.getOrNull(FIELD_DRIVER_RESTRICTIONS)),
                licenseNumberType = fields.getOrNull(FIELD_LICENSE_TYPE)?.trim() ?: "EC1",
                professionalDrivingPermit = parsePrdp(fields.getOrNull(FIELD_PRDP)),
                vehicleCategories = parseVehicleCategories(fields.getOrNull(FIELD_VEHICLE_CODES), validFrom, validTo)
            )

            Timber.i("Successfully decoded license for: ${license.surname}")
            Result.success(license)

        } catch (e: Exception) {
            Timber.e(e, "Failed to decode PDF417 data")
            Result.failure(ScanException.ParseError("Decoding failed: ${e.message}", e))
        }
    }

    /**
     * Clean raw barcode data - remove headers, footers, and normalize
     */
    private fun cleanRawData(rawData: String): String {
        return rawData
            .replace("DRIVING LICENCE", "")
            .replace("DRIVER'S LICENCE", "")
            .replace("SOUTH AFRICA", "")
            .replace(Regex("^\s*01\s*"), "") // Remove version prefix
            .trim()
    }

    /**
     * Parse fields using various delimiter strategies
     */
    private fun parseFields(data: String): List<String> {
        // Try each delimiter
        for (delimiter in DELIMITERS) {
            val fields = data.split(delimiter)
            if (fields.size >= 5) {
                Timber.d("Parsed with delimiter '$delimiter': ${fields.size} fields")
                return fields
            }
        }

        // Fallback: try fixed-width parsing for certain formats
        return parseFixedWidth(data)
    }

    /**
     * Fixed-width parsing fallback for non-delimited formats
     */
    private fun parseFixedWidth(data: String): List<String> {
        // Some older licenses use fixed-width fields
        val fields = mutableListOf<String>()
        var pos = 0

        // ID Number: 13 chars
        if (data.length >= 13) {
            fields.add(data.substring(0, 13))
            pos = 13
        }

        // Surname: variable, terminated by double space or specific pattern
        val surnameEnd = data.indexOf("  ", pos).takeIf { it > 0 } ?: (pos + 30).coerceAtMost(data.length)
        fields.add(data.substring(pos, surnameEnd).trim())
        pos = surnameEnd

        // Continue with other fields...
        // This is a simplified fallback

        return fields
    }

    /**
     * Parse date from various formats
     */
    private fun parseDate(dateStr: String?): Date? {
        if (dateStr.isNullOrBlank()) return null

        val trimmed = dateStr.trim()

        return try {
            SimpleDateFormat(DATE_FORMAT, Locale.US).parse(trimmed)
        } catch (e: Exception) {
            try {
                SimpleDateFormat(ALT_DATE_FORMAT, Locale.US).parse(trimmed)
            } catch (e2: Exception) {
                // Try ISO format
                try {
                    javax.xml.bind.DatatypeConverter.parseDateTime(trimmed).time
                } catch (e3: Exception) {
                    null
                }
            }
        }
    }

    /**
     * Parse vehicle codes string into list
     */
    private fun parseVehicleCodes(codesStr: String?): List<String> {
        if (codesStr.isNullOrBlank()) return emptyList()

        return codesStr
            .split(",", ";", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.matches(Regex("[A-Z0-9]+")) }
            .distinct()
    }

    /**
     * Parse ID number type
     */
    private fun parseIdNumberType(typeStr: String?): IdNumberType {
        return when (typeStr?.trim()?.uppercase()) {
            "01", "SA", "RSA" -> IdNumberType.SOUTH_AFRICAN
            "02", "FOREIGN" -> IdNumberType.FOREIGN
            "03", "REFUGEE" -> IdNumberType.REFUGEE
            else -> IdNumberType.SOUTH_AFRICAN // Default assumption
        }
    }

    /**
     * Parse driver restrictions
     */
    private fun parseDriverRestrictions(restStr: String?): List<String> {
        if (restStr.isNullOrBlank()) return emptyList()
        return restStr.split(",", ";").map { it.trim() }.filter { it.isNotEmpty() }
    }

    /**
     * Parse Professional Driving Permit info
     */
    private fun parsePrdp(prdpStr: String?): ProfessionalDrivingPermit? {
        if (prdpStr.isNullOrBlank() || prdpStr == "NONE") return null

        // PRDP format: CODE|FROM_DATE|TO_DATE
        val parts = prdpStr.split("|")
        return if (parts.size >= 3) {
            ProfessionalDrivingPermit(
                prdpCode = parts[0].trim(),
                validFrom = parseDate(parts[1]) ?: Date(),
                validTo = parseDate(parts[2]) ?: Date()
            )
        } else null
    }

    /**
     * Build vehicle categories with dates
     */
    private fun parseVehicleCategories(
        codesStr: String?, 
        issueDate: Date, 
        expiryDate: Date
    ): List<VehicleCategory> {
        val codes = parseVehicleCodes(codesStr)
        return codes.map { code ->
            VehicleCategory(
                code = code,
                description = getVehicleCategoryDescription(code),
                issueDate = issueDate,
                expiryDate = expiryDate
            )
        }
    }

    /**
     * Get description for vehicle category code
     */
    private fun getVehicleCategoryDescription(code: String): String {
        return when (code.uppercase()) {
            "A" -> "Motorcycle"
            "A1" -> "Light motorcycle"
            "B" -> "Light motor vehicle"
            "C" -> "Heavy motor vehicle"
            "C1" -> "Medium heavy motor vehicle"
            "C1E" -> "Medium heavy articulated vehicle"
            "CE" -> "Heavy articulated vehicle"
            "D" -> "Bus"
            "D1" -> "Minibus"
            "DE" -> "Bus with trailer"
            "EB" -> "Light articulated vehicle"
            "EC" -> "Heavy vehicle with trailer"
            "EC1" -> "Medium heavy vehicle with trailer"
            "G" -> "Agricultural tractor"
            "H" -> "Earthmoving equipment"
            else -> "Unknown category"
        }
    }

    /**
     * Validate if raw data appears to be a valid SA license barcode
     */
    fun isValidLicenseBarcode(rawData: String): Boolean {
        val upperData = rawData.uppercase()
        return upperData.contains("DRIVING") || 
               upperData.contains("LICENCE") ||
               (rawData.length >= 100 && rawData.contains(Regex("\d{13}"))) // Has ID number pattern
    }
}
