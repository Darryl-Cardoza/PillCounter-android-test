package com.dispensesure.retail.feature.hl7.util

import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.room.models.StockBatchEntity
import com.dispensesure.retail.core.room.models.dtos.StockBottleInfoDto
import org.rite.hl7.HL7
import java.io.File
import org.rite.hl7.config.HL7Config as LibHl7Config
import org.rite.hl7.config.HL7Version as LibHl7Version

/**
 * Builds the INU^U05 inventory response, split into chunks for large batches.
 * Like [DispenseMessageBuilder], it does not send, touch the database or use coroutines.
 */
object InventoryMessageBuilder {

    // =========================================================
    // DISPENSESURE_NATIVE INVENTORY ACK (MSH + ZDS, flowType=INVENTORY)
    // Response to INR^U06 with ZDR(flowType=INVENTORY) — sent immediately after txn creation.
    // Shape: MSH + ZDS only (matching NATIVE dispense response convention).
    // =========================================================

    data class ZdrInventoryCount(
        val ndc: String,
        val total: Int,
        val sealed: Int,
        val sealedBottles: Int,
        val opened: Int,
        val openedBottles: Int,
        val lot: String = "",
        val expiry: String = "",
        val drugName: String = "",
        val serial: String = "",
    )

    fun buildZdrInventoryAck(
        requestMessageId: String,
        orderReferenceNumber: String = "",
        ndcs: List<String>,
        counts: List<ZdrInventoryCount> = emptyList(),
        /** ZDS-30 controlled-count photos, "/images/<path>^controlled_count^<ndc>" per row. */
        imageList: List<String> = emptyList(),
        /** ZDS reason-case rows for open-bottle conditions, see [ReasonCaseWireFormat.inventory]. */
        reasonCases: List<String> = emptyList(),
        /** Who performed the count — the PMS shows this against the submitted inventory. */
        operatorFamilyName: String? = null,
        operatorGivenName: String? = null,
        /**
         * ZDS-08: "NDC" in the US, "DIN" in Canada — the same label the dispense ZDS carries.
         * NativeZdrValidator rejects an inbound ZDR whose ZDR-06 does not match the region, so a
         * response that always said "NDC" labelled Canadian DIN codes as NDCs.
         */
        drugCodeLabel: String = "NDC",
        config: HL7Config = HL7Config.current("PILLCOUNTER", "PMS"),
    ): String {
        val now = hl7TimestampNow()
        val messageId = "INR-ACK-${System.currentTimeMillis() / 1000}"
        val hl7 = HL7(LibHl7Config(LibHl7Version.from(config.versionId)))
        val builder = hl7.build()

        val inventoryCountStrings = counts.map { c ->
            // ZDS-27 is a FIXED 8-component structure (ZDSSegment.InventoryCount: ndc, total,
            // sealed, sealedBottles, opened, openedBottles, lot, expiry). Do not append fields —
            // a 9th component shifts nothing for us but breaks a receiver parsing by position.
            // The expiry is stored for display (MM-dd-yyyy); HL7 dates are yyyyMMdd, so it is
            // normalized here — an ambiguous date is worse than none on a controlled count.
            "${c.ndc}^${c.total}^${c.sealed}^${c.sealedBottles}^${c.opened}^${c.openedBottles}^" +
                "${c.lot}^${hl7Date(c.expiry)}"
        }

        val message = builder.rdsO13Ds {
            msh { msh ->
                msh.sendingApplication = config.sendingApplication
                msh.sendingFacility = config.sendingFacility
                msh.receivingApplication = config.receivingApplication
                msh.receivingFacility = config.receivingFacility
                msh.dateTimeOfMessage = now
                msh.messageControlId = messageId
                msh.processingId = "P"
                msh.versionId = config.versionId
            }

            zds { z ->
                z.flowType = "IR"
                z.layoutVersion = "1.0"
                z.responseMessageId = messageId
                // Blank for a manual count (no PMS request to echo) — omitted rather than sent empty.
                z.requestMessageId = requestMessageId.takeIf { it.isNotBlank() }
                z.responseType = "RE"
                // ZDS-07 is code^name, as on the dispense ZDS — a bare code leaves the drug
                // name blank on the PMS screen. Names come from the counts, keyed by code.
                z.drugs = ndcs.map { code ->
                    val name = counts.firstOrNull { it.ndc == code }?.drugName.orEmpty()
                    if (name.isBlank()) code else "$code^$name"
                }
                z.drugCodeType = drugCodeLabel
                z.operatorFamilyName = operatorFamilyName
                z.operatorGivenName = operatorGivenName
                z.orderReferenceNumber = orderReferenceNumber.takeIf { it.isNotBlank() }
                z.unitOfMeasure = "TAB"
                z.inventoryCounts = inventoryCountStrings
                if (imageList.isNotEmpty()) z.imageList = imageList
                if (reasonCases.isNotEmpty()) z.reasonCases = reasonCases
            }
        }

        // The trigger event follows the HL7 version on every format, native included: the library
        // emits RDS^O01 below 2.5 and RDS^O13 from 2.5.1 up. Left exactly as built.
        val encoded = message.encode()
        // ZDSBuilder escapes '^' as '\S\' inside its array setters, but ZDS-27 count rows
        // carry '^' as a real component separator — left escaped, the PMS cannot parse the
        // quantities. Unescape within ZDS lines only. Mirrors iOS
        // unescapeZdsComponentSeparators; NDCs, lots and expiries contain no literal '^'.
        return encoded.split("\r").joinToString("\r") { line ->
            if (line.startsWith("ZDS")) line.replace("\\S\\", "^") else line
        }
    }

    // =========================================================
    // INVENTORY RESPONSE (INU^U05, INV + ZAD)
    // =========================================================

    /** One chunk of a (possibly split) inventory sync — see [buildInventoryMessageChunks]. */
    data class InventoryChunk(
        val chunkIndex: Int,
        val totalChunks: Int,
        val itemTotal: Int,
        val message: String
    )

    /**
     * Splits a batch's grouped inventory rows into multiple complete, independently
     * sendable INU^U05 messages so no single message exceeds [maxRowsPerChunk] INV
     * groups — keeping each message safely under PMS's message-size ceiling
     * regardless of how large the overall batch grows. Chunk position is not encoded
     * on the wire (this is the shared iOS/Android INU^U05 format); [chunkIndex]/[totalChunks]
     * only drive local resume bookkeeping — see [StockHl7Repository].
     *
     * Wire shape per chunk (shared iOS/Android INU^U05 format):
     * ```
     * MSH
     * EQU
     * ORC
     * OBX (OPERATOR_NAME, blank sub-id)
     * [ INV (one per ndc/lot/expiry group, Set-ID keyed)
     *   OBX (SEALED_QTY, OBX-5 = `pills^bottles`)
     *   OBX (OPEN_QTY, OBX-5 = `pills^bottles`)
     *   OBX (IMG001..IMGnnn, one per photo, only if the group has photos) ]  repeats per group
     * ```
     * No NTE, no BTS, no ZIN, no ZAD.
     *
     * ZAD previously carried the batch note as a trailing segment. The HL7 library
     * withdrew `zad()` from the INU^U05 scope, so the note is no longer transmitted
     * — see [buildInventoryMessageChunks]'s body. `batch.note` stays local-only.
     *
     * Both quantity rows always carry both components, `0^0` included, so PMS parses
     * one fixed shape. Sealed bottles are summed; a line with loose pills counts as
     * one open bottle (no open-bottle column exists in the stock model). The
     * inventory screen derives its bottle count the same way — if an open-bottle
     * column ever lands, this and `StockCountViewModel.toRecentRows` change together.
     *
     * ORC-2 carries this batch's bucketId, and — when this batch answers a
     * PMS-originated INR^U06 request (`batch.requestIdFromPMS` non-blank) — that
     * request id appended as `<bucketId>^<requestIdFromPMS>` so PMS can correlate
     * this response with its original request. Chunks must be sent in order, each
     * one only after the previous chunk's ACK — see StockHl7Repository.
     */
    fun buildInventoryMessageChunks(
        batch: StockBatchEntity,
        bottles: List<StockBottleInfoDto>,
        config: HL7Config = HL7Config.current("PILLCOUNTER", "PMS"),
        maxRowsPerChunk: Int = 200
    ): List<InventoryChunk> {

        val now = hl7TimestampNow()
        val orderId = batch.bucketId.orEmpty()
        val requestId = batch.requestIdFromPMS?.trim()?.ifEmpty { null }

        data class Key(val ndc: String, val name: String, val lot: String, val expiry: String)
        data class Qty(
            var opened: Int = 0,
            var sealed: Int = 0,
            var openedBottles: Int = 0,
            var sealedBottles: Int = 0,
            val imagePaths: MutableList<String> = mutableListOf(),
            // Each condition with the evidence photo of the line it was found on.
            val reasonCases: MutableList<Pair<ReasonCaseEntry, String?>> = mutableListOf()
        )

        val grouped = linkedMapOf<Key, Qty>()
        bottles.forEach { bottle ->
            val key = Key(
                ndc = bottle.ndc.orEmpty(),
                name = bottle.drugName.orEmpty(),
                lot = bottle.lotNo.orEmpty(),
                expiry = bottle.expiry.orEmpty()
            )
            val packageQty = bottle.packageQty ?: 0
            val e = grouped.getOrPut(key) { Qty() }
            e.opened += bottle.looseQty ?: 0
            e.sealed += (bottle.bottleQty ?: 0) * packageQty
            // No open-bottle column exists: a line with loose pills counts as one
            // open bottle, matching what the inventory screen already shows.
            e.sealedBottles += bottle.bottleQty ?: 0
            if ((bottle.looseQty ?: 0) > 0) e.openedBottles++
            bottle.imagePaths?.let { e.imagePaths.addAll(it) }
            val evidencePath = ReasonCaseCodec.decodeEvidencePath(bottle.reasonCasesJson)
            ReasonCaseCodec.decode(bottle.reasonCasesJson).forEach { e.reasonCases += it to evidencePath }
        }

        // Zero-qty rows are still sent: omitting a counted-zero row would make it
        // indistinguishable from a drug PMS never asked about.
        val rows = grouped.entries.toList()
        val chunkedRows = if (rows.isEmpty()) listOf(rows) else rows.chunked(maxRowsPerChunk)
        val totalChunks = chunkedRows.size

        return chunkedRows.mapIndexed { chunkIdx, chunkRows ->
            val chunkIndex = chunkIdx + 1
            val chunkTotal = chunkRows.sumOf { it.value.opened + it.value.sealed }
            val messageId = "RES${System.currentTimeMillis() / 1000}-$chunkIndex"

            val hl7 = HL7(LibHl7Config(LibHl7Version.from(config.versionId)))
            val builder = hl7.build()

            var obxSetId = 0
            fun nextObxSetId() = (++obxSetId).toString()

            var imgSeq = 0
            fun nextImgObservationId() = "IMG${(++imgSeq).toString().padStart(3, '0')}"

            val message = builder.inuU05 {
                msh { msh ->
                    msh.sendingApplication = config.sendingApplication
                    msh.sendingFacility = config.sendingFacility
                    msh.receivingApplication = config.receivingApplication
                    msh.receivingFacility = ""
                    msh.dateTimeOfMessage = now
                    msh.messageControlId = messageId
                    msh.processingId = "P"
                    msh.versionId = config.versionId
                }

                equ { equ ->
                    equ.equipmentId = config.sendingApplication
                    equ.eventDateTime = now
                }

                orc { orc ->
                    orc.orderControl = "RE"
                    // ORC-2: bucketId^requestId as components (not separate fields).
                    orc.placerOrderNumber = if (!requestId.isNullOrBlank()) "$orderId^$requestId" else orderId
                }

                obx { obx ->
                    obx.setId = nextObxSetId()
                    obx.valueType = "ST"
                    obx.observationId = "OPERATOR_NAME"
                    obx.observationValue = batch.userName.orEmpty()
                    obx.resultStatus = "F"
                }

                chunkRows.forEachIndexed { idx, (key, value) ->
                    val invSetId = (idx + 1).toString()
                    val total = value.opened + value.sealed

                    inv { inv ->
                        inv.setId = invSetId
                        inv.substanceCode = key.ndc
                        inv.substanceName = key.name.ifEmpty { null }
                        inv.substanceCodeSystem = "L"
                        inv.inventoryOnHandQuantity = total.toString()
                        inv.units = "TAB"
                        inv.expirationDate = key.expiry.ifEmpty { null }
                        inv.lotNumber = key.lot.ifEmpty { null }
                    }

                    obx { obx ->
                        obx.setId = nextObxSetId()
                        obx.valueType = "NM"
                        obx.observationId = "SEALED_QTY"
                        obx.subId = invSetId
                        // Two components, not one string: HL7Escaping would turn a
                        // literal "2000^2" into 2000\S\2.
                        obx.observationValue = value.sealed.toString()
                        obx.observationValue2 = value.sealedBottles.toString()
                        obx.resultStatus = "F"
                    }
                    obx { obx ->
                        obx.setId = nextObxSetId()
                        obx.valueType = "NM"
                        obx.observationId = "OPEN_QTY"
                        obx.subId = invSetId
                        obx.observationValue = value.opened.toString()
                        obx.observationValue2 = value.openedBottles.toString()
                        obx.resultStatus = "F"
                    }
                    value.imagePaths.forEach { path ->
                        obx { obx ->
                            obx.setId = nextObxSetId()
                            obx.valueType = "RP"
                            obx.observationId = nextImgObservationId()
                            obx.subId = invSetId
                            obx.observationValue = "images/${File(path).name}"
                            obx.resultStatus = "F"
                        }
                    }
                    // Open-bottle conditions: one row per case, then one photo row per unique file.
                    value.reasonCases.forEach { (case, _) ->
                        obx { obx ->
                            obx.setId = nextObxSetId()
                            obx.valueType = "CE"
                            obx.observationId = "REASON_CODE"
                            obx.subId = invSetId
                            obx.observationValue = case.code
                            obx.observationValue2 = case.quantity.toString()
                            obx.resultStatus = "F"
                        }
                    }
                    value.reasonCases.mapNotNull { it.second }.distinct().forEach { path ->
                        obx { obx ->
                            obx.setId = nextObxSetId()
                            obx.valueType = "RP"
                            obx.observationId = nextImgObservationId()
                            obx.subId = invSetId
                            obx.observationValue = "images/${File(path).name}"
                            obx.resultStatus = "F"
                        }
                    }
                }

                // The batch note is deliberately not sent. It used to go out as a
                // trailing ZAD, but the HL7 library withdrew zad() from the INU^U05
                // scope — ZAD is no longer part of this message. The note is local
                // bookkeeping and has no field in the remaining INU^U05 shape; the
                // operator it was attributed to (ZAD-2) is already on the wire in the
                // OPERATOR_NAME OBX above, so nothing PMS consumed has been lost.
            }

            // HL7 library escapes literal '^' to '\S\' when it appears inside a field
            // string — but ORC-2.2 (requestId component) must be a real component separator.
            // Post-process the encoded ORC line to restore the component separator.
            val encoded = if (requestId != null) {
                message.encode().replace(
                    "ORC|RE|${orderId}\\S\\${requestId}",
                    "ORC|RE|${orderId}^${requestId}"
                )
            } else {
                message.encode()
            }
            InventoryChunk(
                chunkIndex = chunkIndex,
                totalChunks = totalChunks,
                itemTotal = chunkTotal,
                message = encoded
            )
        }
    }
}
