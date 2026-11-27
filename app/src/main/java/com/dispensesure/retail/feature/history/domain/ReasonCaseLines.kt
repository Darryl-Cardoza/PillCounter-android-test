package com.dispensesure.retail.feature.history.domain

import androidx.annotation.StringRes
import com.dispensesure.retail.core.models.BackCountShortfallReason
import com.dispensesure.retail.core.models.BackCountSurplusReason
import com.dispensesure.retail.core.models.InventoryOpenPillReason
import com.dispensesure.retail.core.models.ReasonCaseCodec
import com.dispensesure.retail.core.models.ReasonCaseEntry
import com.dispensesure.retail.core.models.labelRes

/** One line per saved reason, like "Broken x 3". Empty for null or unreadable JSON. */
fun reasonCaseLines(
    json: String?,
    labelFor: (String) -> String,
    formatLine: (String, Int) -> String,
): List<String> =
    reasonCaseLines(ReasonCaseCodec.decode(json), labelFor, formatLine)

/** Same lines from entries already in hand, so callers need not encode them to JSON first. */
fun reasonCaseLines(
    entries: List<ReasonCaseEntry>,
    labelFor: (String) -> String,
    formatLine: (String, Int) -> String,
): List<String> = entries.map { entry -> formatLine(labelFor(entry.code), entry.quantity) }

/** The saved note trimmed, or null when it is null or blank (so no card is shown). */
fun legacyNoteOrNull(note: String?): String? = note?.trim()?.takeIf { it.isNotEmpty() }

/** The label string for a stored reason code, or null for an unknown code. */
@StringRes
fun reasonLabelRes(code: String): Int? =
    BackCountShortfallReason.entries.firstOrNull { it.code == code }?.labelRes()
        ?: BackCountSurplusReason.entries.firstOrNull { it.code == code }?.labelRes()
        ?: InventoryOpenPillReason.entries.firstOrNull { it.code == code }?.labelRes()
