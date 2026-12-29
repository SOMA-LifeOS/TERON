package com.yeonsik.fitnessapp.feature.settings.ui

import com.yeonsik.fitnessapp.core.ui.FitnessSemanticStatus
import com.yeonsik.fitnessapp.ui.UiState
import com.yeonsik.fitnessapp.ui.SettingsUiPolicy

internal fun semanticStatusForSync(label: String): FitnessSemanticStatus =
    when (SettingsUiPolicy.syncStateForLabel(label)) {
        UiState.SUCCESS -> FitnessSemanticStatus.SUCCESS
        UiState.LOADING,
        UiState.PERMISSION_REQUIRED,
        UiState.SYNC_DELAYED -> FitnessSemanticStatus.WARNING
        UiState.SERVER_ERROR -> FitnessSemanticStatus.ERROR
        UiState.OFFLINE -> FitnessSemanticStatus.INFO
        UiState.EMPTY,
        UiState.VALIDATION_ERROR,
        UiState.DESTRUCTIVE_CONFIRMATION -> FitnessSemanticStatus.UNKNOWN
    }

internal fun syncDetailForDisplay(state: SettingsUiState): String = when {
    state.isManualSyncing -> state.syncProgressDetail.ifBlank {
        SettingsUiPolicy.safeSyncDetailForSurface("syncing")
    }
    state.syncLabel == "synced" -> if (state.syncDetail.startsWith("마지막 동기화 ")) {
        formatSettingsSyncTime(state.syncDetail.removePrefix("마지막 동기화 ").trim())
    } else {
        SettingsUiPolicy.safeSyncDetailForSurface(state.syncLabel)
    }
    state.syncLabel == "configured" -> "동기화를 실행하면 최근 상태를 확인할 수 있습니다."
    state.syncLabel == "login required" -> "계정에 로그인하면 동기화할 수 있습니다."
    state.syncLabel == "local-only" -> "기록은 이 기기에만 저장됩니다."
    state.syncLabel == "authentication failed" -> state.authenticationErrorDetail.ifBlank {
        SettingsUiPolicy.safeSyncDetailForSurface(state.syncLabel)
    }
    else -> SettingsUiPolicy.safeSyncDetailForSurface(state.syncLabel)
}
