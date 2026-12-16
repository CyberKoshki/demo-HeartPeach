package ru.diary.pitaniya.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BarcodeScanGuardTest {
    @Test
    fun acceptsOneNormalizedBarcodePerAttemptAndResetsForNextScan() {
        val guard = BarcodeScanGuard()

        assertEquals(
            BarcodeAttemptResult.Accepted("4607053473544"),
            guard.accept(" 4607-0534 73544 "),
        )
        assertEquals(BarcodeAttemptResult.Duplicate, guard.accept("4607053473544"))

        guard.reset()

        assertEquals(
            BarcodeAttemptResult.Accepted("4607053473544"),
            guard.accept("4607053473544"),
        )
    }

    @Test
    fun invalidCodesDoNotConsumeTheScanAttempt() {
        val guard = BarcodeScanGuard()

        assertEquals(BarcodeAttemptResult.Invalid("milk@01"), guard.accept("milk@01"))
        assertEquals(BarcodeAttemptResult.Duplicate, guard.accept("milk-01"))
    }
}
