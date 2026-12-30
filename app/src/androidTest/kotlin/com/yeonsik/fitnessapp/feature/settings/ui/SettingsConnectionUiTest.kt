package com.yeonsik.fitnessapp.feature.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

class SettingsConnectionUiTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<Pair<String, List<Any?>>>()
    private val actions = Proxy.newProxyInstance(SettingsScreenActions::class.java.classLoader,
        arrayOf(SettingsScreenActions::class.java)) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "SettingsConnectionTestActions"
            else -> {
                calls.add(method.name to (args?.toList() ?: emptyList()))
                null
            }
        }
    } as SettingsScreenActions

    @Test fun freshInstallationExposesNoDatabaseOrLegacyAccountEditors() {
        show(state())
        assertNoConnectionFields()
    }

    @Test fun storedLegacyConnectionNeverLeaksItsIdentityOrOffersAnotherLogin() {
        val legacy = SupabaseConfig("https://legacy.example.com", "sb_publishable_fixture", "legacy-id",
            "person@example.com", "fake-access", "fake-refresh", SupabaseConfig.LOCAL_SETTINGS_SOURCE)
        show(state(legacy).copy(nutritionConfig = legacy, priceTraceConfig = legacy))
        assertNoConnectionFields()
        for (value in listOf(legacy.supabaseUrl, legacy.supabaseAnonKey, legacy.userId, legacy.email)) {
            compose.onNodeWithText(value, substring = true).assertDoesNotExist()
        }
    }

    private fun assertNoConnectionFields() {
        compose.onNodeWithText("연결 설정").assertDoesNotExist()
        compose.onNodeWithText("지금 동기화").assertDoesNotExist()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
        for (scope in SettingsConnection.entries) {
            for (control in listOf("url", "key", "email", "password", "save", "login")) {
                compose.onNodeWithTag("settings-" + control + "-" + scope.name).assertDoesNotExist()
            }
        }
        assertTrue(calls.isEmpty())
    }

    private fun show(state: SettingsUiState) {
        compose.setContent { FitnessComposeTheme(false) { Column(Modifier.verticalScroll(rememberScrollState())) { SettingsScreen(state, actions) } } }
    }

    private fun state(shared: SupabaseConfig = SupabaseConfig.empty()) = SettingsUiState(
        "dark", MassUnit.KG, "login required", "", false, false, "", false, "",
        shared, false, SupabaseConfig.empty(), false, SupabaseConfig.empty(), false, false
    )
}
