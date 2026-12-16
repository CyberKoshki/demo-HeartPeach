package ru.diary.pitaniya.data

import org.junit.Assert.assertEquals
import org.junit.Test

class C0rApiKeyStoreTest {
    @Test
    fun acceptsPrefixedKeyWithLengthOtherThan44Characters() {
        val key = "fdb_" + "x".repeat(12)

        assertEquals(key, normalizeC0rApiKey(key))
    }
}
