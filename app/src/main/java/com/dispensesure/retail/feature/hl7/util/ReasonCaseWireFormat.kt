package com.dispensesure.retail.feature.hl7.util

import com.dispensesure.retail.core.models.ReasonCaseEntry
import org.rite.hl7.builder.ZdsContextType
import org.rite.hl7.builder.ZdsDirection

/** The ZDS reason-case rows sent with a dispense, in the same layout iOS sends. */
object ReasonCaseWireFormat {

    /**
     * ZDS context for an open-bottle condition. The AAR names it `INVENTORY_CASE`, but iOS writes
     * the literal "INVENTORY": confirm with the PMS spec before release. One place to change.
     */
    val INVENTORY_CONTEXT = ZdsContextType.INVENTORY_CASE

    /**
     * One row per entry: `context^txnId^code^quantity^image^^^direction`. The direction comes from
     * the first entry's code (`BCS_` is a shortfall, `BCP_` a surplus). [evidenceFile] is the photo's file name.
     */
    fun backCount(txnId: String, entries: List<ReasonCaseEntry>, evidenceFile: String?): List<String> {
        val first = entries.firstOrNull() ?: return emptyList()
        val direction = if (first.code.startsWith("BCS_")) ZdsDirection.SHORTFALL else ZdsDirection.SURPLUS
        val image = evidenceFile?.let { "/images/$it" }.orEmpty()
        return entries.map { entry ->
            listOf(ZdsContextType.BACK_COUNT, txnId, entry.code, entry.quantity.toString(), image, "", "", direction)
                .joinToString("^")
        }
    }

    /**
     * One row per entry: `context^bottleId^code^quantity^image^ndc^lot^`. The direction is always
     * empty. [evidenceFile] is the photo's file name.
     */
    fun inventory(
        bottleId: String,
        ndc: String,
        lot: String,
        entries: List<ReasonCaseEntry>,
        evidenceFile: String?,
    ): List<String> {
        val image = evidenceFile?.let { "/images/$it" }.orEmpty()
        return entries.map { entry ->
            listOf(INVENTORY_CONTEXT, bottleId, entry.code, entry.quantity.toString(), image, ndc, lot, "")
                .joinToString("^")
        }
    }
}
