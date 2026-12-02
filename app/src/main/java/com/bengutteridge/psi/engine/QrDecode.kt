package com.bengutteridge.psi.engine

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** Reads a QR code from a camera frame's brightness plane, on the phone (ZXing). */
object QrDecode {
    private val reader = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
    }

    /** [y] is the Y (luminance) plane, [rowStride] bytes per row. Returns the code's text, or null. */
    @Synchronized
    fun decode(y: ByteArray, width: Int, height: Int, rowStride: Int = width): String? {
        val src = PlanarYUVLuminanceSource(y, rowStride, height, 0, 0, width, height, false)
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(src))).text
        } catch (_: NotFoundException) {
            // Codes shown on screens are often light-on-dark: try the inverted image too.
            runCatching { reader.decodeWithState(BinaryBitmap(HybridBinarizer(src.invert()))).text }.getOrNull()
        } catch (_: Exception) { null } finally { reader.reset() }
    }
}
