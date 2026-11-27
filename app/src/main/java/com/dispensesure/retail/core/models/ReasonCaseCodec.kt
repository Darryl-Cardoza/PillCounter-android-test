package com.dispensesure.retail.core.models

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** What is stored in the `reasonCasesJson` column: the reasons plus the optional evidence photo. */
@Serializable
data class ReasonCaseRecord(val cases: List<ReasonCaseEntry>, val evidencePath: String? = null)

/** Reads and writes the reasons column. Decoders never throw. */
object ReasonCaseCodec {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(entries: List<ReasonCaseEntry>, evidencePath: String? = null): String? =
        if (entries.isEmpty()) null
        else json.encodeToString(ReasonCaseRecord(entries, evidencePath))

    fun decode(json: String?): List<ReasonCaseEntry> = parse(json)?.cases ?: emptyList()

    fun decodeEvidencePath(json: String?): String? = parse(json)?.evidencePath

    private fun parse(raw: String?): ReasonCaseRecord? {
        if (raw.isNullOrBlank()) return null
        return try {
            json.decodeFromString<ReasonCaseRecord>(raw)
        } catch (e: Exception) {
            null
        }
    }
}
