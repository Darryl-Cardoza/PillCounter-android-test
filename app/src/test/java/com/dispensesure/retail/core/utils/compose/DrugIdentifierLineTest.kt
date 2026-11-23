package com.dispensesure.retail.core.utils.compose

import com.dispensesure.retail.core.region.Region
import org.junit.Assert.assertEquals
import org.junit.Test

// Updated for the new both-identifiers layout (design plan §2.3):
// - Rx, bucket (US only), and drug code BOTH appear when present.
// - NDC no longer "stands in" for a missing Rx — it renders alongside.
// - Schedule code moved to status pills; it no longer appears here.
// - A missing part is dropped with no dangling bullet.
class DrugIdentifierLineTest {

    private fun row(
        rxNo: String? = null,
        refillNo: String? = null,
        ndc: String? = null,
        bucketId: String? = null,
        drugType: String? = null,
    ) = DrugCountRowData(
        barcodeImage = null,
        ndc = ndc,
        drugType = drugType,
        drugName = "Drug",
        date = "",
        bucketId = bucketId,
        targetCount = 0,
        rxNo = rxNo,
        refillNo = refillNo,
    )

    private fun DrugCountRowData.line() = buildIdentifierLine(region = Region.US, rxLabel = { "Rx $it" }, ndcLabel = { "NDC $it" })

    @Test
    fun `rx and ndc both present — both render with bucket for US`() {
        assertEquals(
            "Rx 7654321-2  •  340B  •  NDC 123",
            row(rxNo = "7654321", refillNo = "2", ndc = "123", bucketId = "340B", drugType = "cii").line(),
        )
    }

    @Test
    fun `rx without refill — no dash`() {
        assertEquals("Rx 7654321", row(rxNo = "7654321", refillNo = " ").line())
    }

    @Test
    fun `ndc alone when rx is absent — bucket shown for US`() {
        assertEquals("340B  •  NDC 123", row(rxNo = " ", ndc = "123", bucketId = "340B").line())
    }

    @Test
    fun `ndc is trimmed — bucket is trimmed too`() {
        assertEquals("340B  •  NDC 123", row(ndc = " 123 ", bucketId = " 340B ").line())
    }

    @Test
    fun `rx alone when ndc and bucket are absent — schedule code omitted`() {
        assertEquals("Rx 1", row(rxNo = "1", bucketId = " ", drugType = "BRAND").line())
    }

    @Test
    fun `nothing present gives an empty line`() {
        assertEquals("", row().line())
    }

    @Test
    fun `canada row with rx and ndc — both render, no schedule`() {
        val canadaLine = row(rxNo = "1", ndc = "456", drugType = "n")
            .buildIdentifierLine(region = Region.CA, rxLabel = { "Rx $it" }, ndcLabel = { "NDC $it" })
        assertEquals("Rx 1  •  NDC 456", canadaLine)
    }

    @Test
    fun `canada row with rx only — no bucket, no schedule`() {
        val canadaLine = row(rxNo = "1", bucketId = "340B", drugType = "TS")
            .buildIdentifierLine(region = Region.CA, rxLabel = { "Rx $it" }, ndcLabel = { "NDC $it" })
        assertEquals("Rx 1", canadaLine)
    }
}
