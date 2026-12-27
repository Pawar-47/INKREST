package com.inkrest.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageFormatDetectorTest {

    @Test
    fun detectsJpegFromStartBytes() {
        val header = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00.toByte(),
        )
        assertEquals(ImageFormat.JPEG, ImageFormatDetector.detect(header))
    }

    @Test
    fun detectsPngFromSignature() {
        val header = byteArrayOf(
            0x89.toByte(), 0x50.toByte(), 0x4E.toByte(), 0x47.toByte(),
            0x0D.toByte(), 0x0A.toByte(), 0x1A.toByte(), 0x0A.toByte(),
        )
        assertEquals(ImageFormat.PNG, ImageFormatDetector.detect(header))
    }

    @Test
    fun detectsWebpFromRiffContainer() {
        val header = "RIFF1234WEBP".toByteArray(Charsets.US_ASCII)
        assertEquals(ImageFormat.WEBP, ImageFormatDetector.detect(header))
    }

    @Test
    fun rejectsOtherImageFormats() {
        val header = "GIF89a______".toByteArray(Charsets.US_ASCII)
        assertNull(ImageFormatDetector.detect(header))
    }

    @Test
    fun rejectsShortOrTruncatedHeaders() {
        assertNull(ImageFormatDetector.detect(byteArrayOf(0xFF.toByte(), 0xD8.toByte())))
        assertNull(ImageFormatDetector.detect("RIFF1234WEB".toByteArray(Charsets.US_ASCII)))
    }
}
