package com.evolvesa.scanner.util

import timber.log.Timber
import java.text.SimpleDateFormat
import java.util.*

/**
 * South African ID Number Validator
 * 
 * SA ID Numbers are 13 digits in the format:
 * YYMMDD G SSS C A Z
 * 
 * Where:
 * - YYMMDD: Date of birth
 * - G: Gender (0-4 Female, 5-9 Male)
 * - SSS: Sequence number
 * - C: Citizenship (0 SA Citizen, 1 Permanent Resident)
 * - A: 8 (was used for race classification, now fixed)
 * - Z: Luhn check digit
 */
object SaIdValidator {

    /**
     * Validate a South African ID number
     */
    fun isValid(idNumber: String): Boolean {
        if (idNumber.length != 13) {
            Timber.d("ID length invalid: ${idNumber.length}")
            return false
        }

        if (!idNumber.all { it.isDigit() }) {
            Timber.d("ID contains non-digits")
            return false
        }

        // Validate date of birth
        if (!isValidDateOfBirth(idNumber.substring(0, 6))) {
            Timber.d("Invalid date of birth in ID")
            return false
        }

        // Validate citizenship digit
        val citizenship = idNumber[10].digitToInt()
        if (citizenship !in 0..1) {
            Timber.d("Invalid citizenship digit: $citizenship")
            return false
        }

        // Validate Luhn checksum
        if (!validateLuhn(idNumber)) {
            Timber.d("Luhn check failed")
            return false
        }

        return true
    }

    /**
     * Extract date of birth from ID number
     */
    fun extractDateOfBirth(idNumber: String): Date? {
        if (idNumber.length < 6) return null

        return try {
            val year = idNumber.substring(0, 2).toInt()
            val month = idNumber.substring(2, 4).toInt()
            val day = idNumber.substring(4, 6).toInt()

            // Determine century (assume born after 1920)
            val fullYear = if (year >= 20) 1900 + year else 2000 + year

            Calendar.getInstance().apply {
                set(fullYear, month - 1, day, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.time
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Extract gender from ID number
     */
    fun extractGender(idNumber: String): Gender? {
        if (idNumber.length < 7) return null

        val genderDigit = idNumber[6].digitToInt()
        return if (genderDigit >= 5) Gender.MALE else Gender.FEMALE
    }

    /**
     * Check if SA citizen (vs permanent resident)
     */
    fun isSaCitizen(idNumber: String): Boolean {
        if (idNumber.length < 11) return false
        return idNumber[10] == '0'
    }

    /**
     * Get age from ID number
     */
    fun getAge(idNumber: String): Int? {
        val dob = extractDateOfBirth(idNumber) ?: return null
        val dobCal = Calendar.getInstance().apply { time = dob }
        val nowCal = Calendar.getInstance()

        var age = nowCal.get(Calendar.YEAR) - dobCal.get(Calendar.YEAR)
        if (nowCal.get(Calendar.DAY_OF_YEAR) < dobCal.get(Calendar.DAY_OF_YEAR)) {
            age--
        }
        return age
    }

    /**
     * Format ID number with spaces for display
     */
    fun formatForDisplay(idNumber: String): String {
        if (idNumber.length != 13) return idNumber
        return "${idNumber.substring(0, 6)} ${idNumber.substring(6, 10)} ${idNumber.substring(10)}"
    }

    private fun isValidDateOfBirth(yyMMdd: String): Boolean {
        return try {
            val year = yyMMdd.substring(0, 2).toInt()
            val month = yyMMdd.substring(2, 4).toInt()
            val day = yyMMdd.substring(4, 6).toInt()

            if (month < 1 || month > 12) return false
            if (day < 1 || day > 31) return false

            // Check valid day for month
            val fullYear = if (year >= 20) 1900 + year else 2000 + year
            val cal = Calendar.getInstance()
            cal.set(fullYear, month - 1, 1)
            if (day > cal.getActualMaximum(Calendar.DAY_OF_MONTH)) return false

            // Check not in future
            cal.set(fullYear, month - 1, day)
            if (cal.time.after(Date())) return false

            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Luhn algorithm validation
     */
    private fun validateLuhn(idNumber: String): Boolean {
        var sum = 0
        var alternate = false

        // Process digits right to left (excluding check digit)
        for (i in idNumber.length - 2 downTo 0) {
            var n = idNumber[i].digitToInt()
            if (alternate) {
                n *= 2
                if (n > 9) n -= 9
            }
            sum += n
            alternate = !alternate
        }

        val checkDigit = (10 - (sum % 10)) % 10
        return checkDigit == idNumber.last().digitToInt()
    }

    enum class Gender {
        MALE, FEMALE
    }
}
