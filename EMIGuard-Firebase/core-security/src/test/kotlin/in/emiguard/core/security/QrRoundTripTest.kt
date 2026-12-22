package `in`.emiguard.core.security

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pure-JVM QR image generation & decoding round-trip test.
 * Verifies that payloads produced for Admin's QrCodeBitmapView (ZXing QRCodeWriter)
 * decode identically and pass strict QrInviteParser validation.
 */
class QrRoundTripTest {

    private fun encodeAndDecodeQr(payload: String): String {
        val size = 512
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { idx ->
            val x = idx % size
            val y = idx / size
            if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val source = RGBLuminanceSource(size, size, pixels)
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return QRCodeReader().decode(bitmap).text
    }

    @Test
    fun generatesAndDecodesValidCustomerInviteQr() {
        val orgId = "shivam-electronics-demo"
        val inviteCode = "EG-DEMO2027ABCD"
        val payload = "emiguard://invite?org=$orgId&code=$inviteCode"

        val decoded = encodeAndDecodeQr(payload)
        assertEquals(payload, decoded)

        val parsed = QrInviteParser.parse(decoded)
        assertNotNull(parsed)
        assertEquals(orgId, parsed?.organizationId)
        assertEquals(inviteCode, parsed?.inviteCode)
    }

    @Test
    fun rejectsUnsafeDecodedProvisioningAndPiiPayloads() {
        val unsafePayloads = listOf(
            "{\"android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME\":\"bad\"}",
            "emiguard://invite?org=shivam&code=EG-12345678&phone=9876543210",
            "emiguard://invite?org=shivam&code=EG-12345678&email=test@example.com",
            "emiguard://invite?org=shivam&code=EG-12345678&aadhaar=123412341234",
            "emiguard://invite?org=shivam&code=EG-12345678&pan=ABCDE1234F",
            "emiguard://invite?org=shivam&code=EG-12345678&amount=15900",
            "https://evil.example.com/invite?org=shivam&code=EG-12345678"
        )
        unsafePayloads.forEach { bad ->
            val decoded = encodeAndDecodeQr(bad)
            assertNull("Expected rejection for decoded payload: $bad", QrInviteParser.parse(decoded))
        }
    }
}
