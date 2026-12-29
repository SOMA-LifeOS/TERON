package com.yeonsik.fitnessapp.feature.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.core.somaaccount.SomaHttpResponse
import com.yeonsik.fitness.shared.core.somaaccount.SomaHttpTransport
import com.yeonsik.fitness.shared.core.somaaccount.TeronAccount
import com.yeonsik.fitness.shared.core.somaaccount.TeronAccountSettings
import com.yeonsik.fitness.shared.core.somaaccount.TeronLoginScreen
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.feature.somaaccount.TeronSomaAccount
import kotlinx.coroutines.runBlocking
import com.yeonsik.fitnessapp.config.SupabaseConfig
import com.yeonsik.fitnessapp.core.ui.FitnessComposeTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy

/** Pure screen fixtures: no repository, login, sync or file operation is executed. */
class SettingsUsabilityUiTest {
    @get:Rule val compose = createComposeRule()
    private val calls = mutableListOf<String>()
    private val actions = Proxy.newProxyInstance(
        SettingsScreenActions::class.java.classLoader, arrayOf(SettingsScreenActions::class.java)
    ) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "SettingsUsabilityTestActions"
            else -> {
                calls.add(method.name)
                null
            }
        }
    } as SettingsScreenActions

    @Test fun somaEntryPrecedesDisplaySettingsOnlyWhenAvailable() {
        show()
        val entry = compose.onNodeWithTag("settings-soma-account")
        if (!TeronSomaAccount.connected && TeronSomaAccount.environment == null) {
            entry.assertDoesNotExist()
            return
        }
        entry.assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        check(entry.getUnclippedBoundsInRoot().bottom <=
            compose.onNodeWithText("무게 단위").getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("지금 동기화").assertDoesNotExist()
        assertEquals(0, calls.size)
    }

    @Test fun sharedAccountEntryOpensManagementAndReflectsLogout() {
        val owner = "51c83506-cddc-4d0e-b513-89c3025e58fa"
        val libraryCalls = mutableListOf<String>()
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                val body = when (path.substringAfter("/v1/soma-teron/v1/")) {
                    "sessions" -> """{"account":"$owner","emailVerified":true,"email":"sample@example.test","token":"${"a".repeat(64)}","expires":"2099-01-01T00:00:00Z"}"""
                    "me", "sessions/end" -> """{"account":"$owner"}"""
                    "records/list" -> {
                        val kind = org.json.JSONObject(checkNotNull(jsonBody)).getString("kind")
                        if (kind == "meal") """{"account":"$owner","records":[]}"""
                        else """{"account":"$owner","records":[{"id":"$owner","kind":"$kind","day":"2026-12-23",
                            "updated":"2026-12-24T12:00:00Z","snapshot":{"record":{"exercise_name":"걷기","duration_seconds":600,"weight_kg":70.5}}}]}"""
                    }
                    "library/list" -> {
                        val kind = org.json.JSONObject(checkNotNull(jsonBody)).getString("kind")
                        libraryCalls += kind
                        when {
                            kind == "routine" -> """{"account":"$owner","records":[]}"""
                            kind == "template" && libraryCalls.count { it == kind } == 1 ->
                                return SomaHttpResponse(503, """{"error":"unavailable"}""")
                            else -> {
                                val title = if (kind == "food") "서리태" else "아침 한 끼"
                                """{"account":"$owner","records":[{"id":"$owner","kind":"$kind","title":"$title",
                                  "detail":null,"updated":"2026-12-20T12:00:00Z"}]}"""
                            }
                        }
                    }
                    else -> error("Unexpected request")
                }
                return SomaHttpResponse(200, body)
            }
        }, "fixture")
        val managing = mutableStateOf(false)
        compose.setContent {
            FitnessComposeTheme(false) {
                if (managing.value) {
                    TeronLoginScreen(account, close = { managing.value = false }) { }
                } else {
                    Column(Modifier.width(320.dp).padding(12.dp)) {
                        TeronAccountSettings(account) { managing.value = true }
                    }
                }
            }
        }
        compose.onNodeWithText("SOMA 로그인").assertIsDisplayed()
        runBlocking { account.login("sample-user", "synthetic-only") }
        compose.onNodeWithText("sample-user · 이메일 인증 완료").assertIsDisplayed()
        compose.onNodeWithText("SOMA 계정 관리").performClick()
        compose.onNodeWithText("계정 관리").assertIsDisplayed()
        compose.onNodeWithText("SOMA 기록 보기").performScrollTo().performClick()
        compose.onNodeWithText("2026-12-23").assertIsDisplayed()
        compose.onNodeWithText("걷기 · 10분").assertIsDisplayed()
        compose.onNodeWithText("식사").performClick()
        compose.onNodeWithText("저장한 식사 기록이 없습니다.").assertIsDisplayed()
        compose.onNodeWithText("체중").performClick()
        compose.onNodeWithText("70.5 kg").assertIsDisplayed()
        compose.onNodeWithText("닫기").performClick()
        assertEquals(0, libraryCalls.size)
        compose.onNodeWithText("보관함").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("식품").assertIsSelected().performClick()
        compose.onNodeWithText("서리태").assertIsDisplayed()
        compose.onNodeWithText(owner, substring = true).assertDoesNotExist()
        compose.onNodeWithText("다음").assertDoesNotExist()
        compose.onNodeWithText("루틴").performClick()
        compose.onNodeWithText("루틴").assertIsSelected()
        compose.onNodeWithText("보관함에 저장된 루틴 항목이 없습니다.").assertIsDisplayed()
        compose.onNodeWithText("서리태").assertDoesNotExist()
        compose.onNodeWithText("식사 구성").performClick()
        compose.onNodeWithText("다시 시도").performScrollTo().performClick()
        compose.onNodeWithText("아침 한 끼").assertIsDisplayed()
        assertEquals(listOf("food", "routine", "template", "template"), libraryCalls)
        compose.onNodeWithText("닫기").performClick()
        compose.onNodeWithText("아침 한 끼").assertDoesNotExist()
        compose.onNodeWithText("이 기기에서 로그아웃").performScrollTo().performClick()
        val status = compose.onNodeWithTag("soma-feedback-success")
            .assertTextEquals("이 기기에서 로그아웃했습니다.").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "완료"))
        check(status.getUnclippedBoundsInRoot().bottom <= compose.onNodeWithTag("soma-name").getUnclippedBoundsInRoot().top)
        compose.onNodeWithTag("soma-password").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        compose.onNodeWithTag("soma-submit").performScrollTo().performClick()
        status.assertDoesNotExist()
        compose.onNodeWithTag("soma-name").assert(SemanticsMatcher.expectValue(
            SemanticsProperties.Error, "이메일 주소 또는 4~32자 아이디를 확인하세요."
        ))
        compose.onNodeWithText("아이디 없이 사용").performScrollTo().performClick()
        compose.onNodeWithText("SOMA 로그인").assertIsDisplayed()
        compose.onNodeWithText("sample-user", substring = true).assertDoesNotExist()
        compose.onNodeWithText("보관함").assertDoesNotExist()
    }

    @Test fun loginGuidanceAndRequestErrorsAreAnnouncedAboveInputs() {
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?) =
                when {
                    path.endsWith("accounts/options") -> SomaHttpResponse(200, """{"email":false,"invite":false}""")
                    path.endsWith("/sessions") -> SomaHttpResponse(401, """{"error":"credentials"}""")
                    else -> error("Unexpected request")
                }
        }, "fixture")
        compose.setContent {
            FitnessComposeTheme(true) {
                TeronLoginScreen(account, close = {}) { }
            }
        }
        compose.onNodeWithText("계정 만들기").performScrollTo().performClick()
        val info = compose.onNodeWithTag("soma-feedback-info").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "안내"))
        val name = compose.onNodeWithTag("soma-name")
        val password = compose.onNodeWithTag("soma-password")
        name.performScrollTo().performTextInput("sample-id")
        info.assertDoesNotExist()
        password.performScrollTo().performTextInput("synthetic-only")
        compose.onNodeWithTag("soma-submit").performScrollTo().performClick()
        val failure = compose.onNodeWithTag("soma-feedback-error").assertIsDisplayed()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive))
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "오류"))
        check(failure.getUnclippedBoundsInRoot().bottom <= name.getUnclippedBoundsInRoot().top)
        name.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        password.assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
    }

    @Test fun allSixDataActionsRemainReachableAfterGrouping() {
        show()
        val groups = listOf(
            "백업 및 복원" to listOf("로컬 백업" to "createLocalBackup", "백업 복원" to "restoreLocalBackup"),
            "다른 앱 기록 가져오기" to listOf("FLEEK 가져오기" to "openFleekDataImport", "운동 전송 가져오기" to "openWorkoutTransferImport"),
            "파일 내보내기" to listOf("운동 전송 내보내기" to "exportWorkoutTransfer", "CSV 내보내기" to "exportRecordsCsv")
        )
        groups.forEach { (group, buttons) ->
            buttons.forEach { (label, _) -> compose.onNodeWithText(label).assertDoesNotExist() }
            compose.onNodeWithText(group).performScrollTo().performClick()
            buttons.forEach { (label, method) ->
                compose.onNodeWithText(label).performScrollTo().assertIsEnabled().performClick()
                assertEquals(method, calls.last())
            }
            compose.onNodeWithText(group).performScrollTo().performClick()
        }
        assertEquals(6, calls.size)
    }

    @Test fun largeFontSelectionsExposeRoleAndSelectedStateAndDispatchActions() {
        show(fontScale = 2f)
        val radio = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)
        compose.onNode(hasText("어둡게") and radio).performScrollTo().assertIsDisplayed().assertIsSelected()
            .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        compose.onNode(hasText("밝게") and radio).performScrollTo().assertIsNotSelected().performClick()
        assertEquals("setThemeMode", calls.last())
        compose.onNode(hasText("기기 설정") and radio).performScrollTo().assertIsDisplayed()
        compose.onNode(hasText(MassUnit.LB.labelKo()) and radio).performScrollTo().assertIsNotSelected().performClick()
        assertEquals("setPreferredMassUnit", calls.last())
    }

    @Test fun transferProgressRemainsVisibleAndItsActionsStayDisabled() {
        show(state().copy(isDataImporting = true, dataImportDetail = "읽는 중",
            isDataTransferInProgress = true, dataTransferDetail = "처리 중"))
        compose.onNodeWithText("다른 앱 기록 가져오기").performScrollTo().performClick()
        compose.onNodeWithText("FLEEK 가져오기").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("운동 전송 가져오기").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("파일 내보내기").performScrollTo().performClick()
        compose.onNodeWithText("운동 전송 내보내기").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("가져오기 상태 · 읽는 중").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("전송 상태 · 처리 중").performScrollTo().assertIsDisplayed()
        assertEquals(0, calls.size)
    }

    @Test fun expandedDataGroupSurvivesSavedStateRestoration() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            FitnessComposeTheme(false) {
                Column(Modifier.verticalScroll(rememberScrollState())) { SettingsScreen(state(), actions) }
            }
        }
        compose.onNodeWithText("백업 및 복원").performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("로컬 백업").performScrollTo().assertIsDisplayed()
    }

    @Test fun legacyAccountActivityCannotRestoreTheRetiredSyncControls() {
        show(state().copy(isAccountOperationInProgress = true, isManualSyncing = true))
        compose.onNodeWithText("지금 동기화").assertDoesNotExist()
        compose.onNodeWithText("연결 설정").assertDoesNotExist()
        compose.onNodeWithText("백업 및 복원").performScrollTo().assertIsDisplayed()
        assertEquals(0, calls.size)
    }

    private fun show(state: SettingsUiState = state(), fontScale: Float = 1f) {
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                FitnessComposeTheme(false) {
                    Column(Modifier.width(360.dp).verticalScroll(rememberScrollState()).padding(20.dp)) {
                        SettingsScreen(state, actions)
                    }
                }
            }
        }
    }

    private fun state() = SettingsUiState(
        "dark", MassUnit.KG, "local-only", "", false, false, "", false, "",
        SupabaseConfig.empty(), false, SupabaseConfig.empty(), false, SupabaseConfig.empty(), false, false
    )
}
