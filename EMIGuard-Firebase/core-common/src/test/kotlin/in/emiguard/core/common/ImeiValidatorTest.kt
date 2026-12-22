package `in`.emiguard.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeiValidatorTest {

    @Test
    fun digitsOnlyStripsNonNumericAndCapsAtFifteen() {
        assertEquals("356938035643809", ImeiValidator.digitsOnly("3569-3803 5643/80999"))
    }

    @Test
    fun isFifteenDigitsChecksExactNumericLength() {
        assertTrue(ImeiValidator.isFifteenDigits("356938035643809"))
        assertFalse(ImeiValidator.isFifteenDigits("35693803564380"))
        assertFalse(ImeiValidator.isFifteenDigits("35693803564380A"))
    }

    @Test
    fun isValidLuhnVerifiesStandardCheckDigits() {
        assertTrue(ImeiValidator.isValidLuhn("356938035643809"))
        assertTrue(ImeiValidator.isValidLuhn("490154203237518"))
        assertFalse(ImeiValidator.isValidLuhn("356938035643800"))
        assertFalse(ImeiValidator.isValidLuhn("12345678901234"))
    }

    @Test
    fun extractImeiFromBarcodeHandlesRetailPrefixesAndSeparators() {
        assertEquals("356938035643809", ImeiValidator.extractImeiFromBarcode("356938035643809"))
        assertEquals("356938035643809", ImeiValidator.extractImeiFromBarcode("IMEI:356938035643809"))
        assertEquals("490154203237518", ImeiValidator.extractImeiFromBarcode("490154-203237-518"))
        assertEquals("490154203237518", ImeiValidator.extractImeiFromBarcode("490154 203237 518"))
        assertNull(ImeiValidator.extractImeiFromBarcode("SKU-A55-BLUE-256"))
        assertNull(ImeiValidator.extractImeiFromBarcode(""))
    }
}
