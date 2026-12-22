package com.nikoneasy.ptpip

import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertContains

class D5600CaptureTest {
    @Test fun rejectHeaderFromInterruptedRawBeforeReadingBody() {
        // Little-endian fields from the 2026-12-22 17:01:55 hardware run.
        // Only the two logged integers are needed, never the user's RAW.
        val header = byteArrayOf(-91, 120, -12, 115, 13, 8, 14, -85)
        val failure = assertFailsWith<PtpException> { Wire.readHeader(header.inputStream()) }
        assertContains(failure.message.orEmpty(), "type=-1425143795")
        assertContains(failure.message.orEmpty(), "bytes=1945401509")
    }
}
