package com.evolvesa.scanner.ocr

import android.graphics.Rect
import com.evolvesa.scanner.model.ScanException
import com.evolvesa.scanner.model.VehicleDisk
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.*
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Vehicle License Disk OCR Processor
 * 
 * Extracts fields from SA vehicle license disks:
 * - Registration number (e.g., ABC 123 GP, CA 1234)
 * - VIN (17 characters)
 * - Engine number
 * - Make and Model
 * - Expiry date
 * - License number
 * - Vehicle type, color, weight, seating
 */
@Singleton
class VehicleDiskOcrProcessor @Inject constructor() {

    private val textRecognizer: TextRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    companion object {
        // SA Registration number patterns by province
        private val REGISTRATION_PATTERNS = listOf(
            // Gauteng new format: AB 12 CD GP
            Pattern.compile("([A-Z]{2}\s*\d{1,2}\s*[A-Z]{2}\s*GP)", Pattern.CASE_INSENSITIVE),
            // Gauteng old format: ABC 123 GP
            Pattern.compile("([A-Z]{3}\s*\d{3}\s*GP)", Pattern.CASE_INSENSITIVE),
            // Western Cape: CA 1234, CAA 123, etc.
            Pattern.compile("(C[A-Z]{1,2}\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // KZN new format: BB 00 CC ZN
            Pattern.compile("([A-Z]{2}\s*\d{2}\s*[A-Z]{2}\s*ZN)", Pattern.CASE_INSENSITIVE),
            // KZN old format: N 1234, ND 1234, etc.
            Pattern.compile("(N[A-Z]?\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // Eastern Cape: EC 1234, ECA 123, etc.
            Pattern.compile("(EC[A-Z]?\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // Free State: FB 1234, FSA 123, etc.
            Pattern.compile("(F[A-Z]{1,2}\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // Limpopo: L 1234, LB 1234, etc.
            Pattern.compile("(L[A-Z]?\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // Mpumalanga: MP 1234, MPA 123, etc.
            Pattern.compile("(MP[A-Z]?\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // North West: NW 1234, NWA 123, etc.
            Pattern.compile("(NW[A-Z]?\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // Northern Cape: NC 1234, NCA 123, etc.
            Pattern.compile("(NC[A-Z]?\s*\d{3,6})", Pattern.CASE_INSENSITIVE),
            // Generic fallback
            Pattern.compile("([A-Z]{2,3}\s*\d{3,4})", Pattern.CASE_INSENSITIVE)
        )

        // VIN patterns - 17 chars, excludes I, O, Q
        private val VIN_PATTERN = Pattern.compile("([A-HJ-NPR-Z0-9]{17})")

        // Engine number pattern - alphanumeric, typically 6-12 chars
        private val ENGINE_NUMBER_PATTERN = Pattern.compile("(ENG[\s\.]?[A-Z0-9]{6,12})", Pattern.CASE_INSENSITIVE)

        // Date patterns
        private val DATE_PATTERNS = listOf(
            Pattern.compile("(\d{2})/(\d{2})/(\d{4})"),  // DD/MM/YYYY
            Pattern.compile("(\d{2})-(\d{2})-(\d{4})"),  // DD-MM-YYYY
            Pattern.compile("(\d{4})/(\d{2})/(\d{2})"),  // YYYY/MM/DD
            Pattern.compile("(\d{2})(\d{2})(\d{4})"),    // DDMMYYYY
        )

        // Vehicle makes (common in SA)
        private val VEHICLE_MAKES = listOf(
            "TOYOTA", "VW", "VOLKSWAGEN", "FORD", "BMW", "MERCEDES", "BENZ", 
            "NISSAN", "HYUNDAI", "KIA", "RENAULT", "HONDA", "AUDI", "CHEVROLET",
            "ISUZU", "MAZDA", "SUZUKI", "JEEP", "LAND ROVER", "VOLVO", "JAGUAR",
            "PEUGEOT", "CITROEN", "FIAT", "OPEL", "DAIHATSU", "CHERY", "HAVAL",
            "MAHINDRA", "TATA", "GWM", "GREAT WALL"
        )

        // Colors
        private val COLORS = listOf(
            "WHITE", "BLACK", "SILVER", "GREY", "GRAY", "BLUE", "RED", "GREEN",
            "YELLOW", "GOLD", "BROWN", "BRONZE", "ORANGE", "PURPLE", "BEIGE",
            "MAROON", "NAVY", "BURGUNDY", "CHAMPAGNE", "CREAM", "IVORY"
        )

        // Vehicle types
        private val VEHICLE_TYPES = listOf(
            "SEDAN", "HATCHBACK", "SUV", "BAKKIE", "PICKUP", "COUPE", "CONVERTIBLE",
            "WAGON", "ESTATE", "MPV", "MINIBUS", "TRUCK", "LORRY", "VAN", "BIKE",
            "MOTORCYCLE", "QUAD", "TRAILER", "CARAVAN", "BUS"
        )
    }

    /**
     * Process ML Kit text recognition result and extract vehicle disk fields
     */
    fun processTextRecognitionResult(textResult: Text): Result<VehicleDisk> {
        return try {
            val fullText = textResult.text.uppercase()
            Timber.d("OCR Full Text: $fullText")

            // Extract all fields
            val registrationNumber = extractRegistrationNumber(textResult)
                ?: return Result.failure(ScanException.OcrError("Registration number not found"))

            val vin = extractVin(textResult)
            val engineNumber = extractEngineNumber(textResult)
            val make = extractMake(textResult)
            val model = extractModel(textResult, make)
            val expiryDate = extractExpiryDate(textResult)
            val licenseNumber = extractLicenseNumber(textResult)
            val color = extractColor(textResult)
            val vehicleType = extractVehicleType(textResult)
            val tareWeight = extractTareWeight(textResult)
            val gvm = extractGvm(textResult)
            val seating = extractSeatingCapacity(textResult)

            val disk = VehicleDisk(
                registrationNumber = registrationNumber,
                vin = vin?.cleanedVin ?: "",
                engineNumber = engineNumber ?: "",
                make = make ?: "",
                model = model ?: "",
                vehicleType = vehicleType ?: "",
                color = color ?: "",
                expiryDate = expiryDate ?: Date(),
                licenseNumber = licenseNumber ?: "",
                tareWeight = tareWeight,
                grossVehicleMass = gvm,
                seatingCapacity = seating,
                rawOcrText = fullText
            )

            // Validate extracted data
            if (!validateDisk(disk)) {
                Timber.w("Vehicle disk validation failed")
            }

            Result.success(disk)

        } catch (e: Exception) {
            Timber.e(e, "OCR processing failed")
            Result.failure(ScanException.OcrError("Processing failed: ${e.message}", e))
        }
    }

    /**
     * Extract registration number using multiple patterns
     */
    private fun extractRegistrationNumber(text: Text): String? {
        val allText = text.text

        for (pattern in REGISTRATION_PATTERNS) {
            val matcher = pattern.matcher(allText)
            if (matcher.find()) {
                return matcher.group(1)?.replace("\s+", " ")?.trim()?.uppercase()
            }
        }

        // Fallback: look for text blocks that match patterns
        for (block in text.textBlocks) {
            val blockText = block.text
            for (pattern in REGISTRATION_PATTERNS) {
                val matcher = pattern.matcher(blockText)
                if (matcher.find()) {
                    return matcher.group(1)?.replace("\s+", " ")?.trim()?.uppercase()
                }
            }
        }

        return null
    }

    /**
     * Extract and validate VIN
     */
    private fun extractVin(text: Text): VinResult? {
        val matcher = VIN_PATTERN.matcher(text.text.uppercase())

        while (matcher.find()) {
            val candidate = matcher.group(1)
            if (candidate != null && isValidVin(candidate)) {
                return VinResult(
                    rawVin = candidate,
                    cleanedVin = candidate,
                    year = decodeVinYear(candidate),
                    country = decodeVinCountry(candidate),
                    manufacturer = decodeVinManufacturer(candidate)
                )
            }
        }

        return null
    }

    /**
     * Validate VIN using check digit (for 1981+ vehicles)
     */
    private fun isValidVin(vin: String): Boolean {
        if (vin.length != 17) return false

        // VIN cannot contain I, O, or Q
        if (vin.contains(Regex("[IOQ]"))) return false

        // Check digit validation for 1981+ vehicles (position 9)
        if (vin[8] != 'X') { // X means check digit not used
            return validateVinCheckDigit(vin)
        }

        return true
    }

    /**
     * Validate VIN check digit
     */
    private fun validateVinCheckDigit(vin: String): Boolean {
        val transliteration = mapOf(
            'A' to 1, 'B' to 2, 'C' to 3, 'D' to 4, 'E' to 5, 'F' to 6,
            'G' to 7, 'H' to 8, 'J' to 1, 'K' to 2, 'L' to 3, 'M' to 4,
            'N' to 5, 'P' to 7, 'R' to 9, 'S' to 2, 'T' to 3, 'U' to 4,
            'V' to 5, 'W' to 6, 'X' to 7, 'Y' to 8, 'Z' to 9
        )

        val weights = listOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)

        var sum = 0
        for (i in vin.indices) {
            if (i == 8) continue // Skip check digit position

            val char = vin[i]
            val value = when {
                char.isDigit() -> char.digitToInt()
                transliteration.containsKey(char) -> transliteration[char]!!
                else -> return false
            }
            sum += value * weights[i]
        }

        val checkDigit = when (val remainder = sum % 11) {
            10 -> 'X'
            else -> '0' + remainder
        }

        return vin[8] == checkDigit
    }

    /**
     * Decode model year from VIN
     */
    private fun decodeVinYear(vin: String): Int? {
        if (vin.length < 10) return null
        val yearCode = vin[9]

        val yearMap = mapOf(
            'A' to 2010, 'B' to 2011, 'C' to 2012, 'D' to 2013, 'E' to 2014,
            'F' to 2015, 'G' to 2016, 'H' to 2017, 'J' to 2018, 'K' to 2019,
            'L' to 2020, 'M' to 2021, 'N' to 2022, 'P' to 2023, 'R' to 2024,
            'S' to 2025, 'T' to 2026, 'V' to 2027, 'W' to 2028, 'X' to 2029,
            'Y' to 2030, '1' to 2001, '2' to 2002, '3' to 2003, '4' to 2004,
            '5' to 2005, '6' to 2006, '7' to 2007, '8' to 2008, '9' to 2009
        )

        return yearMap[yearCode]
    }

    private fun decodeVinCountry(vin: String): String? {
        if (vin.isEmpty()) return null
        return when (vin[0]) {
            'A' -> "UK", 'B' -> "UK", 'C' -> "UK",
            'J' -> "Japan", 'K' -> "Korea", 'L' -> "China",
            'M' -> "Thailand", 'N' -> "Turkey", 'S' -> "UK",
            'T' -> "Switzerland", 'V' -> "France/Spain", 'W' -> "Germany",
            'X' -> "Russia", 'Y' -> "Sweden", 'Z' -> "Italy",
            '1', '2', '3', '4', '5' -> "USA",
            '6' -> "Australia", '7' -> "Canada",
            'M' -> "India", 'Z' -> "Italy",
            else -> "Unknown"
        }
    }

    private fun decodeVinManufacturer(vin: String): String? {
        if (vin.length < 3) return null
        val wmi = vin.substring(0, 3)
        return when {
            wmi.startsWith("AAV") -> "Volkswagen South Africa"
            wmi.startsWith("AHT") -> "Toyota South Africa"
            wmi.startsWith("JA3") -> "Mitsubishi"
            wmi.startsWith("JF1") -> "Subaru"
            wmi.startsWith("JHM") -> "Honda"
            wmi.startsWith("JMB") -> "Mitsubishi"
            wmi.startsWith("JN1") -> "Nissan"
            wmi.startsWith("JS1") -> "Suzuki"
            wmi.startsWith("KL1") -> "Daewoo/GM"
            wmi.startsWith("KM8") -> "Hyundai"
            wmi.startsWith("KNM") -> "Hyundai"
            wmi.startsWith("KPT") -> "Kia"
            wmi.startsWith("LVG") -> "Chery"
            wmi.startsWith("LZG") -> "Haval/Great Wall"
            wmi.startsWith("MAL") -> "Mahindra"
            wmi.startsWith("MAT") -> "Tata"
            wmi.startsWith("MMB") -> "Mitsubishi Thailand"
            wmi.startsWith("MNB") -> "Ford Thailand"
            wmi.startsWith("MR0") -> "Toyota Thailand"
            wmi.startsWith("ML3") -> "Mitsubishi Thailand"
            wmi.startsWith("NM0") -> "Ford Turkey"
            wmi.startsWith("SAL") -> "Land Rover"
            wmi.startsWith("SAJ") -> "Jaguar"
            wmi.startsWith("SCC") -> "Lotus"
            wmi.startsWith("TMA") -> "Hyundai Czech"
            wmi.startsWith("TMB") -> "Skoda"
            wmi.startsWith("TRU") -> "Audi Hungary"
            wmi.startsWith("UU1") -> "Dacia/Renault"
            wmi.startsWith("VF1") -> "Renault"
            wmi.startsWith("VF3") -> "Peugeot"
            wmi.startsWith("VF7") -> "Citroen"
            wmi.startsWith("VSS") -> "Seat"
            wmi.startsWith("WBA") -> "BMW"
            wmi.startsWith("WBS") -> "BMW M"
            wmi.startsWith("WDB") -> "Mercedes-Benz"
            wmi.startsWith("WDC") -> "Mercedes-Benz SUV"
            wmi.startsWith("WDD") -> "Mercedes-Benz"
            wmi.startsWith("WF0") -> "Ford Germany"
            wmi.startsWith("WVW") -> "Volkswagen"
            wmi.startsWith("WV1") -> "Volkswagen Commercial"
            wmi.startsWith("WV2") -> "Volkswagen Bus"
            wmi.startsWith("XTA") -> "Lada/AvtoVAZ"
            wmi.startsWith("YV1") -> "Volvo"
            wmi.startsWith("ZAM") -> "Maserati"
            wmi.startsWith("ZAR") -> "Alfa Romeo"
            wmi.startsWith("ZFA") -> "Fiat"
            wmi.startsWith("ZFF") -> "Ferrari"
            wmi.startsWith("1C3") -> "Chrysler"
            wmi.startsWith("1F9") -> "Fisker"
            wmi.startsWith("1F") -> "Ford"
            wmi.startsWith("1G") -> "General Motors"
            wmi.startsWith("1H") -> "Honda USA"
            wmi.startsWith("1J") -> "Jeep"
            wmi.startsWith("1L") -> "Lincoln"
            wmi.startsWith("1M1") -> "Mack Truck"
            wmi.startsWith("1N") -> "Nissan USA"
            wmi.startsWith("1VW") -> "Volkswagen USA"
            wmi.startsWith("2F") -> "Ford Canada"
            wmi.startsWith("2G") -> "General Motors Canada"
            wmi.startsWith("2H") -> "Honda Canada"
            wmi.startsWith("2T") -> "Toyota Canada"
            wmi.startsWith("3F") -> "Ford Mexico"
            wmi.startsWith("3G") -> "General Motors Mexico"
            wmi.startsWith("3H") -> "Honda Mexico"
            wmi.startsWith("3N") -> "Nissan Mexico"
            wmi.startsWith("4F") -> "Mazda USA"
            wmi.startsWith("4J") -> "Mercedes-Benz USA"
            wmi.startsWith("4S") -> "Subaru-Isuzu"
            wmi.startsWith("4T") -> "Toyota"
            wmi.startsWith("4US") -> "BMW USA"
            wmi.startsWith("5F") -> "Honda USA"
            wmi.startsWith("5J") -> "Honda USA"
            wmi.startsWith("5L") -> "Lincoln"
            wmi.startsWith("5N1") -> "Hyundai USA"
            wmi.startsWith("5T") -> "Toyota"
            wmi.startsWith("5U") -> "BMW"
            wmi.startsWith("5X") -> "Hyundai/Kia"
            wmi.startsWith("5Y2") -> "Hyundai"
            wmi.startsWith("55") -> "Mercedes-Benz"
            wmi.startsWith("6F") -> "Ford Australia"
            wmi.startsWith("6G") -> "General Motors-Holden"
            wmi.startsWith("6H") -> "Holden"
            wmi.startsWith("6MM") -> "Mitsubishi Australia"
            wmi.startsWith("6T1") -> "Toyota Australia"
            wmi.startsWith("8A1") -> "Renault Argentina"
            wmi.startsWith("9BW") -> "Volkswagen Brazil"
            wmi.startsWith("93H") -> "Honda Brazil"
            wmi.startsWith("93U") -> "Audi Brazil"
            wmi.startsWith("93V") -> "Audi Brazil"
            wmi.startsWith("93X") -> "Mitsubishi Brazil"
            wmi.startsWith("93Y") -> "Renault Brazil"
            wmi.startsWith("9FB") -> "Renault Colombia"
            else -> "Unknown"
        }
    }

    private fun extractEngineNumber(text: Text): String? {
        val matcher = ENGINE_NUMBER_PATTERN.matcher(text.text)
        return if (matcher.find()) {
            matcher.group(1)?.replace(Regex("ENG[\s\.]?"), "", RegexOption.IGNORE_CASE)?.trim()
        } else null
    }

    private fun extractMake(text: Text): String? {
        val upperText = text.text.uppercase()
        return VEHICLE_MAKES.find { make ->
            upperText.contains(make) || upperText.contains(make.replace(" ", ""))
        }
    }

    private fun extractModel(text: Text, make: String?): String? {
        // Model extraction is complex; look for text near make or common patterns
        val lines = text.text.lines()

        make?.let { m ->
            val makeIndex = lines.indexOfFirst { it.contains(m, ignoreCase = true) }
            if (makeIndex >= 0 && makeIndex < lines.size - 1) {
                // Next line might be model
                return lines[makeIndex + 1].trim()
            }
        }

        return null
    }

    private fun extractExpiryDate(text: Text): Date? {
        val allText = text.text

        for (pattern in DATE_PATTERNS) {
            val matcher = pattern.matcher(allText)
            while (matcher.find()) {
                try {
                    val date = when {
                        pattern.pattern().contains("YYYY") && matcher.groupCount() >= 3 -> {
                            // YYYY/MM/DD format
                            val year = matcher.group(1)?.toInt() ?: continue
                            val month = matcher.group(2)?.toInt() ?: continue
                            val day = matcher.group(3)?.toInt() ?: continue
                            Calendar.getInstance().apply { set(year, month - 1, day) }.time
                        }
                        else -> {
                            SimpleDateFormat("dd/MM/yyyy", Locale.US).parse(matcher.group())
                        }
                    }

                    // Validate it's a future date (expiry)
                    val now = Calendar.getInstance()
                    val cal = Calendar.getInstance().apply { time = date }
                    if (cal.after(now) || (now.get(Calendar.YEAR) - cal.get(Calendar.YEAR)) <= 1) {
                        return date
                    }
                } catch (e: Exception) {
                    continue
                }
            }
        }

        return null
    }

    private fun extractLicenseNumber(text: Text): String? {
        // License number patterns vary; look for numeric sequences
        val patterns = listOf(
            Pattern.compile("LIC[\s\.]?(\d{6,12})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("LICENCE[\s\.]?(\d{6,12})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("LICENSE[\s\.]?(\d{6,12})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(\d{8,12})") // Generic fallback
        )

        for (pattern in patterns) {
            val matcher = pattern.matcher(text.text)
            if (matcher.find()) {
                return matcher.group(1) ?: matcher.group()
            }
        }

        return null
    }

    private fun extractColor(text: Text): String? {
        val upperText = text.text.uppercase()
        return COLORS.find { color ->
            upperText.contains("\b$color\b".toRegex())
        }
    }

    private fun extractVehicleType(text: Text): String? {
        val upperText = text.text.uppercase()
        return VEHICLE_TYPES.find { type ->
            upperText.contains("\b$type\b".toRegex())
        }
    }

    private fun extractTareWeight(text: Text): Int? {
        val pattern = Pattern.compile("TARE[\s\.:]*(\d{3,5})", Pattern.CASE_INSENSITIVE)
        val matcher = pattern.matcher(text.text)
        return if (matcher.find()) {
            matcher.group(1)?.toIntOrNull()
        } else null
    }

    private fun extractGvm(text: Text): Int? {
        val patterns = listOf(
            Pattern.compile("GVM[\s\.:]*(\d{3,5})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("GROSS[\s\.]*VEHICLE[\s\.]*MASS[\s\.:]*(\d{3,5})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("GVM/GCM[\s\.:]*(\d{3,5})", Pattern.CASE_INSENSITIVE)
        )

        for (pattern in patterns) {
            val matcher = pattern.matcher(text.text)
            if (matcher.find()) {
                return matcher.group(1)?.toIntOrNull()
            }
        }

        return null
    }

    private fun extractSeatingCapacity(text: Text): Int? {
        val patterns = listOf(
            Pattern.compile("SEATING[\s\.:]*(\d{1,3})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("SEATS[\s\.:]*(\d{1,3})", Pattern.CASE_INSENSITIVE),
            Pattern.compile("PASSENGERS[\s\.:]*(\d{1,3})", Pattern.CASE_INSENSITIVE)
        )

        for (pattern in patterns) {
            val matcher = pattern.matcher(text.text)
            if (matcher.find()) {
                return matcher.group(1)?.toIntOrNull()
            }
        }

        return null
    }

    private fun validateDisk(disk: VehicleDisk): Boolean {
        var valid = true

        // Check required fields
        if (disk.registrationNumber.isBlank()) valid = false
        if (disk.vin.isBlank()) valid = false

        // Validate VIN if present
        if (disk.vin.isNotBlank() && !isValidVin(disk.vin)) {
            Timber.w("Invalid VIN detected: ${disk.vin}")
        }

        return valid
    }

    fun shutdown() {
        textRecognizer.close()
    }

    private data class VinResult(
        val rawVin: String,
        val cleanedVin: String,
        val year: Int?,
        val country: String?,
        val manufacturer: String?
    )
}
