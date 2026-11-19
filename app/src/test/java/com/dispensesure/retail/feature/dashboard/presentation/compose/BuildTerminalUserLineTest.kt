package com.dispensesure.retail.feature.dashboard.presentation.compose

import com.dispensesure.retail.core.region.Region
import com.dispensesure.retail.feature.dashboard.domain.model.DashboardUiState
import com.dispensesure.retail.feature.dashboard.domain.model.UserDetail
import com.dispensesure.retail.feature.dashboard.domain.model.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Test

class BuildTerminalUserLineTest {

    private val operatorLine: (String) -> String = { "Operator: $it" }

    private val accountUser = UserDetail(
        profile = UserProfile(fName = "Jane", lName = "Doe"),
        settings = null,
    )

    @Test
    fun operatorNameGetsTheLabel() {
        val state = DashboardUiState(operatorName = "John Smith", userDetail = accountUser)
        assertEquals("Operator: John Smith", buildTerminalUserLine(state, operatorLine, includeTerminal = false))
    }

    @Test
    fun accountNameFallbackGetsTheLabel() {
        val state = DashboardUiState(userDetail = accountUser)
        // Default region = US → "Family, Given"
        assertEquals("Operator: Doe, Jane", buildTerminalUserLine(state, operatorLine, includeTerminal = false))
    }

    @Test
    fun accountNameFallbackUsesCAFormatForCA() {
        val state = DashboardUiState(userDetail = accountUser)
        assertEquals("Operator: Jane Doe", buildTerminalUserLine(state, operatorLine, includeTerminal = false, region = Region.CA))
    }

    @Test
    fun hl7OnJoinsTerminalAndOperator() {
        val state = DashboardUiState(selectedTerminalName = "Terminal 1", userDetail = accountUser)
        // Default region = US → "Family, Given"
        assertEquals("Terminal 1 | Operator: Doe, Jane", buildTerminalUserLine(state, operatorLine, includeTerminal = true))
    }

    @Test
    fun hl7OffHidesTerminal() {
        val state = DashboardUiState(selectedTerminalName = "Terminal 1", userDetail = accountUser)
        // Default region = US → "Family, Given"
        assertEquals("Operator: Doe, Jane", buildTerminalUserLine(state, operatorLine, includeTerminal = false))
    }

    @Test
    fun nothingSetGivesDash() {
        assertEquals("—", buildTerminalUserLine(DashboardUiState(), operatorLine))
    }
}
