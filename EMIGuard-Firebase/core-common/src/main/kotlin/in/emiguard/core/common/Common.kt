package `in`.emiguard.core.common

import java.text.NumberFormat
import java.util.Locale

/**
 * Typed outcome wrapper across repository, domain, and presentation layers.
 */
sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(val message: String, val code: String = "UNKNOWN", val cause: Throwable? = null) : AppResult<Nothing>
}

/**
 * Formats integer minor units (paise) into Indian Rupee display strings.
 * Example: 1590000L -> "₹15,900", 1590050L -> "₹15,900.50"
 */
object InrFormatter {
    private val indianLocale = Locale("en", "IN")

    fun formatPaise(paise: Long, includeZeroPaise: Boolean = false): String {
        val isNegative = paise < 0L
        val absPaise = kotlin.math.abs(paise)
        val rupees = absPaise / 100L
        val remPaise = absPaise % 100L
        val formatter = NumberFormat.getIntegerInstance(indianLocale)
        val rupeeStr = formatter.format(rupees)
        val sign = if (isNegative) "-" else ""
        return if (remPaise == 0L && !includeZeroPaise) {
            "${sign}₹$rupeeStr"
        } else {
            "${sign}₹$rupeeStr.${remPaise.toString().padStart(2, '0')}"
        }
    }

    fun formatBasisPoints(bps: Int): String {
        val whole = bps / 100
        val frac = bps % 100
        return if (frac == 0) "$whole%" else "$whole.${frac.toString().padStart(2, '0').trimEnd('0')}%"
    }
}

/**
 * Minimal redacting logger ensuring PII, tokens, OTPs, and IMEIs are never written to logs.
 */
object SafeLogger {
    fun redactPhone(phone: String): String {
        if (phone.length < 4) return "****"
        return "******${phone.takeLast(4)}"
    }

    fun redactInviteCode(code: String): String = "EG-****"
}

/**
 * Shared IMEI formatting, barcode extraction, and Luhn check-digit helper.
 * Used client-side in inventory and sales flows without blocking legitimate
 * serial-number fallbacks or legacy non-Luhn fixture records.
 */
object ImeiValidator {
    fun digitsOnly(raw: String): String = raw.filter { it.isDigit() }.take(15)

    fun isFifteenDigits(imei: String): Boolean =
        imei.length == 15 && imei.all { it.isDigit() }

    fun isValidLuhn(imei: String): Boolean {
        if (!isFifteenDigits(imei)) return false
        var sum = 0
        for (i in 0 until 15) {
            var d = imei[14 - i] - '0'
            if (i % 2 == 1) {
                d *= 2
                if (d > 9) d -= 9
            }
            sum += d
        }
        return sum % 10 == 0
    }

    /**
     * Extracts a clean 15-digit IMEI from common 1D retail box barcodes such as
     * raw digits, "IMEI:356938035643809", or hyphen/space-separated values.
     */
    fun extractImeiFromBarcode(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val directMatch = Regex("""(?:IMEI\s*[:#-]?\s*)?(\d{15})\b""", RegexOption.IGNORE_CASE)
            .find(trimmed)
        if (directMatch != null) return directMatch.groupValues[1]
        val compact = trimmed.replace(Regex("""[\s\-/]"""), "")
        if (compact.length == 15 && compact.all { it.isDigit() }) return compact
        return null
    }
}

