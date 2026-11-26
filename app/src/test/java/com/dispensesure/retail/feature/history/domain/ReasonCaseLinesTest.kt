package com.dispensesure.retail.feature.history.domain

import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReasonCaseLinesTest {

    private val labels = mapOf("BCS_BROKEN" to "Broken", "BCS_MISSING" to "Missing")
    private val formatLine: (String, Int) -> String = { label, qty -> "$label x $qty" }

    @Test
    fun `lines show label and quantity`() {
        val json = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("BCS_MISSING", 1), ReasonCaseEntry("BCS_BROKEN", 3)))

        assertEquals(listOf("Missing x 1", "Broken x 3"), reasonCaseLines(json, { labels.getValue(it) }, formatLine))
    }

    @Test
    fun `entries give the same lines without json`() {
        val entries = listOf(ReasonCaseEntry("BCS_MISSING", 1), ReasonCaseEntry("BCS_BROKEN", 3))

        assertEquals(listOf("Missing x 1", "Broken x 3"), reasonCaseLines(entries, { labels.getValue(it) }, formatLine))
    }

    @Test
    fun `unknown code falls back to the raw code`() {
        val json = ReasonCaseCodec.encode(listOf(ReasonCaseEntry("ZZZ_NEW", 2)))

        assertEquals(listOf("ZZZ_NEW x 2"), reasonCaseLines(json, { it }, formatLine))
    }

    @Test
    fun `null and bad json give none`() {
        assertEquals(emptyList<String>(), reasonCaseLines(null, { it }, formatLine))
        assertEquals(emptyList<String>(), reasonCaseLines("garbage", { it }, formatLine))
    }

    @Test
    fun `INV codes map to labels`() {
        assertEquals(R.string.reason_inv_missing, reasonLabelRes("INV_MISSING"))
        assertEquals(R.string.reason_inv_broken, reasonLabelRes("INV_BROKEN"))
        assertEquals(R.string.reason_inv_contaminated, reasonLabelRes("INV_CONTAMINATED"))
    }

    @Test
    fun `legacy note is trimmed`() {
        assertEquals("old note", legacyNoteOrNull("  old note \n"))
    }

    @Test
    fun `blank note gives null`() {
        assertNull(legacyNoteOrNull("   "))
    }

    @Test
    fun `null note gives null`() {
        assertNull(legacyNoteOrNull(null))
    }
}
