package com.yeonsik.fitnessapp.feature.settings.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.core.somaaccount.TeronAccountSettings
import com.yeonsik.fitness.shared.feature.settings.DisplaySettings
import com.yeonsik.fitness.shared.feature.settings.SettingsAppInformation
import com.yeonsik.fitness.shared.feature.settings.SettingsFileAction
import com.yeonsik.fitness.shared.feature.settings.SettingsFileGroups
import com.yeonsik.fitness.shared.feature.workout.model.MassUnit
import com.yeonsik.fitnessapp.BuildConfig
import com.yeonsik.fitnessapp.core.ui.AppHeader
import com.yeonsik.fitnessapp.core.ui.AppOutlinedButton
import com.yeonsik.fitnessapp.feature.somaaccount.SomaAccountActivity
import com.yeonsik.fitnessapp.feature.somaaccount.TeronSomaAccount

interface SettingsScreenActions {
    fun setPreferredMassUnit(unit: MassUnit)
    fun setThemeMode(mode: String)
    fun openFleekDataImport()
    fun openWorkoutTransferImport()
    fun exportWorkoutTransfer()
    fun createLocalBackup()
    fun restoreLocalBackup()
    fun exportRecordsCsv()
}

@Composable
internal fun SettingsScreen(state: SettingsUiState, actions: SettingsScreenActions) {
    val context = androidx.compose.ui.platform.LocalContext.current
    AppHeader("설정", "계정과 기록 관리")
    if (TeronSomaAccount.connected || TeronSomaAccount.environment != null) {
        TeronAccountSettings(if (TeronSomaAccount.connected) TeronSomaAccount.production else null) {
            context.startActivity(android.content.Intent(context, SomaAccountActivity::class.java)
                .putExtra("theme", state.themeMode))
        }
    }
    DisplaySettings(state.preferredMassUnit, state.themeMode, actions::setPreferredMassUnit, actions::setThemeMode)
    SettingsSectionTitle("데이터 관리")
    AppOutlinedButton(onClick = {
        context.startActivity(android.content.Intent(context,
            com.yeonsik.fitnessapp.feature.information.ui.InformationInboxActivity::class.java)
            .putExtra("theme", state.themeMode))
    }, modifier = Modifier.fillMaxWidth()) { Text("활동 정보 검토함") }
    AppOutlinedButton(onClick = {
        context.startActivity(android.content.Intent(context,
            com.yeonsik.fitnessapp.integration.healthtrace.HealthHandoffActivity::class.java)
            .putExtra("theme", state.themeMode))
    }, modifier = Modifier.fillMaxWidth()) { Text("이전 건강 자료 내보내기") }
    SettingsFileGroups(state.isDataImporting, state.isDataTransferInProgress) { action ->
        when (action) {
            SettingsFileAction.BACKUP -> actions.createLocalBackup()
            SettingsFileAction.RESTORE -> actions.restoreLocalBackup()
            SettingsFileAction.FLEEK -> actions.openFleekDataImport()
            SettingsFileAction.IMPORT -> actions.openWorkoutTransferImport()
            SettingsFileAction.TRANSFER -> actions.exportWorkoutTransfer()
            SettingsFileAction.CSV -> actions.exportRecordsCsv()
        }
    }
    if (state.isDataImporting && state.dataImportDetail.isNotBlank()) {
        Text("가져오기 상태 · " + state.dataImportDetail, style = MaterialTheme.typography.bodyMedium)
    }
    if (state.isDataTransferInProgress && state.dataTransferDetail.isNotBlank()) {
        Text("전송 상태 · " + state.dataTransferDetail, style = MaterialTheme.typography.bodyMedium)
    }
    SettingsSectionTitle("계정 및 앱 정보")
    SettingsAppInformation("TERON", BuildConfig.VERSION_NAME, includeMeals = true)
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Text(title, Modifier.padding(top = 16.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium)
}

