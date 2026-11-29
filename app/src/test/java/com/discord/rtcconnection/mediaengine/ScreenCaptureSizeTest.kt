package com.discord.rtcconnection.mediaengine

import org.junit.Assert.*
import org.junit.Test

class ScreenCaptureSizeTest {
    @Test fun `rotation swaps encoder dimensions while retaining the quality limit`() {
        assertEquals(720 to 1280, screenCaptureSize(1080, 1920, 1280))
        assertEquals(1280 to 720, screenCaptureSize(1920, 1080, 1280))
        assertEquals(1088 to 1920, screenCaptureSize(1080, 1920, 1920))
    }

    @Test fun `extreme split screen dimensions never round down to a zero size surface`() {
        assertEquals(16 to 1280, screenCaptureSize(1, 2400, 1280))
        assertEquals(1280 to 16, screenCaptureSize(2400, 1, 1280))
    }

    @Test fun `uninitialized and empty dimensions cannot reconfigure a surface`() {
        assertNull(screenCaptureSize(1080, 1920, 0))
        assertNull(screenCaptureSize(0, 1920, 1280))
        assertNull(screenCaptureSize(1080, 0, 1280))
        assertNull(screenCaptureSize(-1, 1920, 1280))
    }
}
