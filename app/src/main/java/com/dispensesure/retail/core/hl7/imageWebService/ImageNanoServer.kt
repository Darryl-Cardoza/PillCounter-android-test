package com.dispensesure.retail.core.hl7.imageWebService

import android.content.Context
import android.util.Base64
import com.dispensesure.retail.core.hl7.mllp.tls.TlsImageKeystoreUtil
import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.toImageLabel
import com.dispensesure.retail.core.room.dao.DispenseTxnDao
import com.dispensesure.retail.core.room.dao.DispenseCountDao
import com.dispensesure.retail.core.room.models.DispenseCountEntity
import com.dispensesure.retail.core.room.models.DispenseTxnEntity
import com.dispensesure.retail.core.scanning.domain.model.DispenseBottleJson
import com.dispensesure.retail.core.security.ImageCrypto
import com.dispensesure.retail.core.utils.common.DateFormats
import com.dispensesure.retail.core.utils.logger.AppLogger
import com.dispensesure.retail.core.utils.logger.LogEvent
import dagger.hilt.EntryPoint
import dagger.hilt.EntryPoints
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.net.ssl.SSLServerSocketFactory

class ImageNanoServer(
    private val context: Context,
    port: Int,
    sslFactory: SSLServerSocketFactory?
) : NanoHTTPD(port) {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface ImageServerDaoEntryPoint {
        fun dispenseTxnDao(): DispenseTxnDao
        fun dispenseCountDao(): DispenseCountDao
    }

    private val logger = AppLogger("ImageNanoServer")

    private val dispenseTxnDao: DispenseTxnDao
    private val dispenseCountDao: DispenseCountDao

    init {
        // Attach the SSL factory — this makes NanoHTTPD use HTTPS.
        // When null (TLS bypassed), NanoHTTPD serves plain HTTP.
        if (sslFactory != null) makeSecure(sslFactory, null)
        setTempFileManagerFactory { PrivateTempFileManager(context) }

        val entryPoint = EntryPoints.get(
            context.applicationContext,
            ImageServerDaoEntryPoint::class.java
        )
        dispenseTxnDao = entryPoint.dispenseTxnDao()
        dispenseCountDao = entryPoint.dispenseCountDao()
    }

    override fun serve(session: IHTTPSession): Response {
        logger.d("Request: ${session.method} ${session.uri}${queryStringOf(session)}")

        val rawUri = session.uri.trim('/')

        // PMS sends query params with no leading "?", e.g. "/pic=*&format=zip&orderId=...&Last".
        // Treat everything after the leading "/" as the query string when it contains "=";
        // otherwise fall back to NanoHTTPD's own path/query split (proper "?query" form).
        val (pathPart, queryPart) = if (rawUri.contains("=")) {
            "" to rawUri
        } else {
            rawUri to (session.queryParameterString ?: "")
        }
        val segments = pathPart.split("/").filter { it.isNotEmpty() }
        val params = if (queryPart.isNotEmpty()) parseQuery(queryPart) else
            session.parameters.mapValues { it.value.firstOrNull().orEmpty() }

        // GET /images?pic=*&format=zip&orderid=<transactionOrderId>
        // GET /?pic=*&format=zip&orderid=<transactionOrderId>[&Last]
        // GET /pic=*&format=zip&orderid=<transactionOrderId>[&Last]   (no leading "?")
        // `pic` accepted but ignored (future: select which images; "*" = all).
        // `Last` (or any other bare flag) is accepted but ignored.
        val isRootOrImages = segments.isEmpty() || (segments.size == 1 && segments[0] == "images")
        val orderId = params["orderid"]
        if (isRootOrImages && params["format"]?.lowercase() == "zip" && !orderId.isNullOrBlank()) {
            return handleTxnLookup(zipFileName = "$orderId.zip", naming = ZipNaming.PMS_FILE_NAMING) {
                dispenseTxnDao.getByTransactionOrderId(orderId)
            }
        }

        return when {
            session.uri == "/health"      -> handleHealth()
            session.uri == "/fingerprint" -> handleFingerprint()

            segments.size == 3 && segments[0] == "images" && segments[1] == "getbymessagecontrolid" ->
                handleTxnLookup { dispenseTxnDao.getByMessageControlId(decode(segments[2])) }

            segments.size == 3 && segments[0] == "images" && segments[1] == "getbysequencenumber" ->
                handleTxnLookup { dispenseTxnDao.getBySequenceNumber(decode(segments[2])) }

            segments.size == 3 && segments[0] == "images" && segments[1] == "getbytransactionorderid" ->
                handleTxnLookup { dispenseTxnDao.getByTransactionOrderId(decode(segments[2])) }

            segments.size == 4 && segments[0] == "images" && segments[1] == "getbyrxnumber" ->
                handleTxnLookup { dispenseTxnDao.getByRxNoAndFillNo(decode(segments[2]), decode(segments[3])) }

            segments.size == 3 && segments[0] == "images" && segments[1] == "getbyrxnumber" ->
                handleTxnLookup { dispenseTxnDao.getMostRecentByRxNo(decode(segments[2])) }

            session.uri.startsWith("/images/") -> handleImage(
                session.uri.removePrefix("/images/")
            )
            else -> errorResponse(
                status = Response.Status.NOT_FOUND,
                message = "Endpoint not found"
            )
        }
    }

    private fun queryStringOf(session: IHTTPSession): String =
        if (session.queryParameterString.isNullOrBlank()) "" else "?${session.queryParameterString}"

    private fun decode(segment: String): String =
        URLDecoder.decode(segment, "UTF-8")

    /** Parses a raw query string (`a=1&b=2`) into a lowercase-keyed map. Later duplicate keys win. */
    private fun parseQuery(query: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        for (pair in query.split("&")) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf("=")
            val rawKey = if (idx >= 0) pair.substring(0, idx) else pair
            val rawValue = if (idx >= 0) pair.substring(idx + 1) else ""
            val key = decode(rawKey).lowercase()
            result[key] = decode(rawValue)
        }
        return result
    }

    // ----------------------------------------------------------------
    // Handlers
    // ----------------------------------------------------------------

    private fun handleHealth(): Response =
        jsonResponse("""{"status":"ok"}""")

    private fun handleFingerprint(): Response {
        val fp = TlsImageKeystoreUtil.fingerprint(context)
        return jsonResponse(
            JSONObject().put("fingerprint", fp).toString()
        )
    }

    private fun handleImage(fileName: String): Response {
        // 1. Validate filename — block path traversal attacks
        if (!isSafeFileName(fileName)) {
            return errorResponse(
                status = Response.Status.BAD_REQUEST,
                message = "Invalid file name"
            )
        }

        // 2. Search across all storage roots
        val searchRoots = listOfNotNull(
            context.filesDir,
            context.cacheDir,
            context.getExternalFilesDir(null),
            context.getExternalFilesDir("Pictures")
        )

        val imageFile = searchRoots
            .flatMap { it.walkTopDown().toList() }
            .firstOrNull { it.name == fileName }

        // 3. Return 404 if not found
        if (imageFile == null || !imageFile.exists()) {
            return errorResponse(
                status = Response.Status.NOT_FOUND,
                message = "Image not found: $fileName"
            )
        }

        // 4. Read, decrypt if needed, and return as base64 JSON
        return try {
            val raw = imageFile.readBytes()
            val bytes = if (ImageCrypto.isEncrypted(raw)) ImageCrypto.decrypt(raw) else raw
            val base64 = Base64.encodeToString(bytes, Base64.NO_WRAP)

            jsonResponse(
                JSONObject()
                    .put("success", true)
                    .put("file", fileName)
                    .put("base64", base64)
                    .toString()
            )
        } catch (e: Exception) {
            logger.e("Failed to read image: $fileName", e, event = LogEvent.FILE_READ_ERROR)
            errorResponse(
                status = Response.Status.INTERNAL_ERROR,
                message = "Failed to read image"
            )
        }
    }

    // ----------------------------------------------------------------
    // Transaction image-zip lookups (getby* endpoints)
    // ----------------------------------------------------------------

    /** Which zip entry naming scheme to use. [LEGACY] is the existing `getby*` route naming
     * (unchanged); [PMS_FILE_NAMING] is the PMS-facing `Rx_ID_YYYY-MM-DD_HH-MM-SS_TTTT#.jpg`
     * convention (aka Eyecon naming) used only by the `pic=*&format=zip&orderid=...` endpoint. */
    private enum class ZipNaming { LEGACY, PMS_FILE_NAMING }

    private fun handleTxnLookup(
        zipFileName: String = "images.zip",
        naming: ZipNaming = ZipNaming.LEGACY,
        lookup: suspend () -> DispenseTxnEntity?
    ): Response {
        return try {
            val txn = runBlocking { lookup() }
                ?: return errorResponse(Response.Status.NOT_FOUND, "Transaction not found")

            val entries = runBlocking { collectImageEntries(txn) }
            if (entries.isEmpty()) {
                return errorResponse(Response.Status.NOT_FOUND, "No images found for transaction")
            }

            zipResponse(
                entries,
                zipFileName = zipFileName,
                naming = naming,
                rxNo = txn.rxNo.orEmpty(),
                orderId = txn.transactionOrderId.orEmpty()
            )
        } catch (e: Exception) {
            logger.e("Transaction image lookup failed", e, event = LogEvent.FILE_READ_ERROR)
            errorResponse(Response.Status.INTERNAL_ERROR, "Failed to build image archive")
        }
    }

    /** One image, resolved to bytes, with the naming metadata needed for the zip entry.
     * [isRaw] entries follow their processed image and are named from it. */
    private data class ImageEntry(
        val type: String, val pillCount: Int, val file: File, val createdAt: Long, val isRaw: Boolean = false
    )

    private suspend fun collectImageEntries(txn: DispenseTxnEntity): List<ImageEntry> {
        val entries = mutableListOf<ImageEntry>()

        DispenseBottleJson.decode(txn.bottlesJson)
            .mapNotNull { it.barcodeImagePath?.takeIf { path -> path.isNotBlank() } }
            .forEach { path ->
                resolveFile(path)?.let { entries.add(ImageEntry("BARCODE", 0, it, txn.createdAt)) }
                    ?: logger.w("Barcode image missing for txnId=${txn.txnId}: ${File(path).name}")
            }

        val details = dispenseCountDao.getAllForTxn(txn.txnId.toString())
            .sortedBy { it.createdAt }

        for (detail: DispenseCountEntity in details) {
            val path = detail.imagePath?.takeIf { it.isNotBlank() } ?: continue
            val file = resolveFile(path)
            if (file == null) {
                logger.w("Detail image missing for txnId=${txn.txnId}: ${File(path).name}")
                continue
            }
            entries.add(ImageEntry(detail.step ?: "IMAGE", detail.pillCount ?: 0, file, detail.createdAt))
            // Raw copy right after its processed image; zipResponse names it from that one.
            detail.rawImagePath?.takeIf { it.isNotBlank() }?.let { rawPath ->
                val raw = resolveFile(rawPath)
                if (raw == null) logger.w("Raw image missing for txnId=${txn.txnId}: ${File(rawPath).name}")
                else entries.add(ImageEntry(detail.step ?: "IMAGE", detail.pillCount ?: 0, raw, detail.createdAt, isRaw = true))
            }
        }

        // The back-count reason photo, after the step images.
        ReasonCaseCodec.decodeEvidencePath(txn.reasonCasesJson)?.let { path ->
            resolveFile(path)?.let { entries.add(ImageEntry("BACK_COUNT_EVIDENCE", 0, it, txn.createdAt)) }
                ?: logger.w("Reason evidence image missing for txnId=${txn.txnId}: ${File(path).name}")
        }

        return entries
    }

    /** Maps an internal detail/entry type to its PMS (Eyecon) TTTT code. */
    private fun pmsTypeCode(type: String): String = when (type) {
        "SCAN", "BARCODE" -> "CoVL"
        "CONTAINER_INITIATE", "TARGET_VERIFICATION" -> "BWTP"
        "TARGET_REVERIFICATION" -> "BWDC"
        "VIAL" -> "CoSS"
        "CONTAINER_PENDING", "BACK_COUNT_EVIDENCE" -> "BWBC"
        else -> "BWTP"
    }

    /** `name.jpg` → `name_raw.jpg`. */
    private fun rawName(processed: String): String =
        processed.substringBeforeLast('.') + "_raw." + processed.substringAfterLast('.')

    private fun zipResponse(
        entries: List<ImageEntry>,
        zipFileName: String = "images.zip",
        naming: ZipNaming = ZipNaming.LEGACY,
        rxNo: String = "",
        orderId: String = ""
    ): Response {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            when (naming) {
                ZipNaming.LEGACY -> {
                    // Batch position/total is per label: e.g. two CONTAINER_PENDING images are
                    // 1B2/2B2, while a lone VIAL image is 1B1. Overall sequence is the position
                    // across all entries.
                    val labels = entries.filterNot { it.isRaw }.map { it.type.toImageLabel() }
                    val batchTotalsByLabel = labels.groupingBy { it }.eachCount()
                    val batchCounters = mutableMapOf<String, Int>()
                    var seq = 0
                    var lastName = ""

                    entries.forEach { entry ->
                        val name = if (entry.isRaw) rawName(lastName) else {
                            seq++
                            val label = labels[seq - 1]
                            val batchNum = (batchCounters[label] ?: 0) + 1
                            batchCounters[label] = batchNum
                            val batchTotal = batchTotalsByLabel[label] ?: 1
                            val ext = entry.file.extension.ifBlank { "jpg" }
                            "${seq}_rx_${label}_${batchNum}B${batchTotal}_qty${entry.pillCount}.$ext"
                        }
                        lastName = name
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(readImageBytes(entry.file))
                        zip.closeEntry()
                    }
                }

                ZipNaming.PMS_FILE_NAMING -> {
                    val dateFormat = SimpleDateFormat(DateFormats.IMAGE_FILE_TIMESTAMP, Locale.US)
                    val codeCounters = mutableMapOf<String, Int>()
                    var lastName = ""

                    entries.forEach { entry ->
                        val name = if (entry.isRaw) rawName(lastName) else {
                            val code = pmsTypeCode(entry.type)
                            val number = (codeCounters[code] ?: 0) + 1
                            codeCounters[code] = number
                            val timestamp = dateFormat.format(Date(entry.createdAt))
                            // `entry.file` is the on-disk (encrypted) file — the zip entry holds
                            // already-decrypted jpeg bytes, so always name it `.jpg`.
                            "${rxNo}_${orderId}_${timestamp}_${code}${number}.jpg"
                        }
                        lastName = name
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(readImageBytes(entry.file))
                        zip.closeEntry()
                    }
                }
            }
        }
        val bytes = baos.toByteArray()
        val crc = CRC32().apply { update(bytes) }.value
        return newFixedLengthResponse(
            Response.Status.OK,
            "application/zip",
            bytes.inputStream(),
            bytes.size.toLong()
        ).apply {
            addHeader("Content-Disposition", "attachment; filename=\"$zipFileName\"")
            addHeader("CRC", crc.toString())
        }
    }

    private fun readImageBytes(file: File): ByteArray {
        val raw = file.readBytes()
        return if (ImageCrypto.isEncrypted(raw)) ImageCrypto.decrypt(raw) else raw
    }

    /** Resolves a stored image path — direct hit first, else a name search across storage roots. */
    private fun resolveFile(pathOrName: String): File? {
        val direct = File(pathOrName)
        if (direct.exists()) return direct

        val searchRoots = listOfNotNull(
            context.filesDir,
            context.cacheDir,
            context.getExternalFilesDir(null),
            context.getExternalFilesDir("Pictures")
        )
        val targetName = direct.name
        return searchRoots
            .flatMap { it.walkTopDown().toList() }
            .firstOrNull { it.name == targetName }
    }

    // ----------------------------------------------------------------
    // Helpers
    // ----------------------------------------------------------------

    private fun isSafeFileName(name: String): Boolean =
        name.isNotBlank() &&
                !name.contains("..") &&
                !name.contains("/") &&
                !name.contains("\\")

    private fun jsonResponse(json: String): Response =
        newFixedLengthResponse(
            Response.Status.OK,
            "application/json",
            json
        )

    private fun errorResponse(
        status: Response.Status,
        message: String
    ): Response =
        newFixedLengthResponse(
            status,
            "application/json",
            JSONObject()
                .put("success", false)
                .put("error", message)
                .toString()
        )
}
