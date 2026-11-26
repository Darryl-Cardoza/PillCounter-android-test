package com.dispensesure.retail.core.audit.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsAuditEventsTest {

    @Test
    fun `back count case event carries codes and quantities only`() {
        val (tag, data) = AuditJson.tagAndData(BackCountCaseRecorded(7L, "SHORTFALL", "BCS_BROKEN", 3))
        assertEquals("BACK_COUNT_CASE_RECORDED", tag)
        assertEquals(setOf("txn_id", "direction", "reason_code", "quantity"), data.keys)
        assertEquals("BCS_BROKEN", (data["reason_code"] as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test
    fun `inventory case event carries codes and quantities only`() {
        val (tag, data) = AuditJson.tagAndData(InventoryCaseRecorded(3L, 9L, "INV_BROKEN", 2, 1))
        assertEquals("INVENTORY_CASE_RECORDED", tag)
        assertEquals(setOf("batch_id", "bottle_id", "reason_code", "quantity", "evidence_count"), data.keys)
        assertEquals("INV_BROKEN", (data["reason_code"] as kotlinx.serialization.json.JsonPrimitive).content)
    }

    @Test
    fun `ifChanged is null when the value did not change`() {
        assertNull(SettingChanged.ifChanged(SecuritySetting.FACE_LOCK_TIMEOUT_MINUTES, 5, 5))
        assertNull(ServerConfigChanged.ifChanged(ServerSetting.PMS_PORT, 0, 0))
        assertNull(ServerConfigChanged.ifChanged(ServerSetting.PMS_IP, null, null))
    }

    @Test
    fun `ifChanged keeps the setting and old and new as text`() {
        assertEquals(
            SettingChanged(SecuritySetting.REQUIRE_BACK_COUNT, "false", "true"),
            SettingChanged.ifChanged(SecuritySetting.REQUIRE_BACK_COUNT, false, true)
        )
        assertEquals(
            ServerConfigChanged(ServerSetting.PMS_IP, null, "10.0.0.5"),
            ServerConfigChanged.ifChanged(ServerSetting.PMS_IP, null, "10.0.0.5")
        )
    }
}
