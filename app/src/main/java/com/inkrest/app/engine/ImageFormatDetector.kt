package com.inkrest.app.engine

enum class ImageFormat(val extension: String, val mimeType: String) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    WEBP("webp", "image/webp"),
}

object ImageFormatDetector {
    const val HEADER_SIZE = 12

    fun detect(header: ByteArray, length: Int = header.size): ImageFormat? {
        if (length <= 0) return null
        val n = minOf(length, header.size)
        fun byteAt(index: Int): Int = if (index < n) header[index].toInt() and 0xFF else -1

        if (byteAt(0) == 0xFF && byteAt(1) == 0xD8 && byteAt(2) == 0xFF) {
            return ImageFormat.JPEG
        }

        if (n >= 8 &&
            byteAt(0) == 0x89 && byteAt(1) == 0x50 && byteAt(2) == 0x4E && byteAt(3) == 0x47 &&
            byteAt(4) == 0x0D && byteAt(5) == 0x0A && byteAt(6) == 0x1A && byteAt(7) == 0x0A
        ) {
            return ImageFormat.PNG
        }

        if (n >= 12 &&
            byteAt(0) == 'R'.code && byteAt(1) == 'I'.code && byteAt(2) == 'F'.code && byteAt(3) == 'F'.code &&
            byteAt(8) == 'W'.code && byteAt(9) == 'E'.code && byteAt(10) == 'B'.code && byteAt(11) == 'P'.code
        ) {
            return ImageFormat.WEBP
        }

        return null
    }
}
