package com.inkrest.app.engine.ocr

import org.junit.Assert.assertEquals
import org.junit.Test

class OcrCodecTest {

    @Test
    fun linesRoundTripIncludingTabsAndNewlines() {
        val lines = listOf(
            OcrLine("Dear Sir,\\ welcome", 10, 20, 210, 48, 0.94f),
            OcrLine("Line with\ttab and\nnewline", -1, -1, -1, -1, null),
            OcrLine("", 0, 0, 1, 1, 0.5f),
        )
        val encoded = OcrCodec.encode(lines)
        assertEquals(lines, OcrCodec.decode(encoded))
    }

    @Test
    fun emptyAndMalformedRowsAreHandled() {
        assertEquals(emptyList<OcrLine>(), OcrCodec.decode(""))
        assertEquals(emptyList<OcrLine>(), OcrCodec.decode("broken\trow"))
    }
}
