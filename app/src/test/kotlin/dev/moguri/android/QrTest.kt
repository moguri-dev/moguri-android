package dev.moguri.android

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrTest {
    private val link = "https://my-mac.example.ts.net/#pair=ABCD-2345"

    /** A camera frame of a QR code: one brightness byte per pixel, rows padded to [rowStride]. */
    private fun frame(rowStride: Int = SIZE, dark: Int = 0, light: Int = 0xff): ByteArray {
        val matrix = QRCodeWriter().encode(link, BarcodeFormat.QR_CODE, SIZE, SIZE)
        val luma = ByteArray(rowStride * SIZE) { 0x7f }
        for (y in 0 until SIZE) for (x in 0 until SIZE) luma[y * rowStride + x] = (if (matrix[x, y]) dark else light).toByte()
        return luma
    }

    @Test
    fun `reads the pairing code the computer shows`() {
        val text = Qr.decode(frame(), SIZE, SIZE, SIZE)
        assertEquals(link, text)
        assertEquals(link, GatewayUrl.scanned(text!!)?.startUrl)
    }

    @Test
    fun `copes with padded rows and with a light code on a dark screen`() {
        assertEquals(link, Qr.decode(frame(rowStride = SIZE + 32), SIZE + 32, SIZE, SIZE))
        assertEquals(link, Qr.decode(frame(dark = 0xff, light = 0), SIZE, SIZE, SIZE))
    }

    @Test
    fun `a frame without a code gives nothing`() {
        assertNull(Qr.decode(ByteArray(SIZE * SIZE) { (it % 251).toByte() }, SIZE, SIZE, SIZE))
    }

    private companion object {
        const val SIZE = 320
    }
}
