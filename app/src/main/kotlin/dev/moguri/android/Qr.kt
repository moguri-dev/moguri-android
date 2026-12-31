package dev.moguri.android

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** Finds a QR code in a grayscale picture. Pure, so it is unit tested on the JVM. */
object Qr {
    private val HINTS = mapOf(DecodeHintType.TRY_HARDER to true)

    /** The text of the code in [luma], which has [rowStride] bytes per row, or null. A dark theme may show the code light on dark. */
    fun decode(luma: ByteArray, rowStride: Int, width: Int, height: Int): String? {
        val source = PlanarYUVLuminanceSource(luma, rowStride, height, 0, 0, width, height, false)
        return read(source) ?: read(source.invert())
    }

    private fun read(source: LuminanceSource): String? = try {
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), HINTS).text
    } catch (_: ReaderException) {
        null
    }
}

/** Looks for a QR code in every camera frame. */
class QrAnalyzer(private val onCode: (String) -> Unit) : ImageAnalysis.Analyzer {
    override fun analyze(image: ImageProxy) = image.use {
        val plane = it.planes[0]
        // The last row of a camera buffer can be shorter than the stride.
        val luma = ByteArray(maxOf(plane.buffer.remaining(), plane.rowStride * it.height))
        plane.buffer.get(luma, 0, plane.buffer.remaining())
        Qr.decode(luma, plane.rowStride, it.width, it.height)?.let(onCode) ?: Unit
    }
}
