package com.dispensesure.retail.core.models

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReasonCaseCodecTest {

    @Test
    fun `empty list encodes to null`() {
        assertNull(ReasonCaseCodec.encode(emptyList()))
    }

    @Test
    fun `round trip keeps codes quantities and path`() {
        val entries = listOf(ReasonCaseEntry("BCS_MISSING", 1), ReasonCaseEntry("BCS_BROKEN", 3))
        val json = ReasonCaseCodec.encode(entries, "/files/a.jpg")
        assertEquals(entries, ReasonCaseCodec.decode(json))
        assertEquals("/files/a.jpg", ReasonCaseCodec.decodeEvidencePath(json))
    }

    @Test
    fun `null blank and garbage decode to empty`() {
        listOf(null, "", "  ", "not json", "{\"cases\":5}").forEach {
            assertEquals(emptyList<ReasonCaseEntry>(), ReasonCaseCodec.decode(it))
            assertNull(ReasonCaseCodec.decodeEvidencePath(it))
        }
    }

    @Test
    fun `no photo gives null path`() {
        val json = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("BCS_MISSING", 2)))
        assertNull(ReasonCaseCodec.decodeEvidencePath(json))
    }
}
