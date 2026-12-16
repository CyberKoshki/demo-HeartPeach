package ru.diary.pitaniya.data

internal class BarcodeScanGuard {
    private var acceptedInAttempt = false

    @Synchronized
    fun accept(rawBarcode: String): BarcodeAttemptResult {
        if (acceptedInAttempt) return BarcodeAttemptResult.Duplicate
        acceptedInAttempt = true
        val barcode = ProductCatalogRepository.normalizeBarcode(rawBarcode)
        return barcode?.let(BarcodeAttemptResult::Accepted)
            ?: BarcodeAttemptResult.Invalid(rawBarcode)
    }

    @Synchronized
    fun reset() {
        acceptedInAttempt = false
    }
}

internal sealed interface BarcodeAttemptResult {
    data class Accepted(val barcode: String) : BarcodeAttemptResult
    data class Invalid(val rawBarcode: String) : BarcodeAttemptResult
    data object Duplicate : BarcodeAttemptResult
}
