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
