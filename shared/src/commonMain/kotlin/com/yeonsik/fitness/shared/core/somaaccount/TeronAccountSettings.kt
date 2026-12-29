package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlin.time.Instant

// The TERON blue is a fill. Use its dark ink for text and focus rings on a light surface.
internal val ColorScheme.accountAction get() = if (surface.luminance() > 0.5f) onPrimaryContainer else primary

internal fun AccountSummary.detail(now: Instant): String {
    if (expiredAt(now)) return "세션 만료 · 다시 로그인해 주세요"
    val status = when {
        profile.verified -> "이메일 인증 완료"
        profile.email.isNullOrBlank() -> "이메일 미등록"
        else -> "이메일 미인증"
    }
    return "${profile.login} · $status"
}

/** Both hosts pass the same account instance that their login screen uses. */
@Composable
fun TeronAccountSettings(account: TeronAccount?, open: () -> Unit) {
    val summary = account?.settings?.collectAsState(initial = account.currentSummary)?.value
    var now by remember(summary) { mutableStateOf(Clock.System.now()) }
    LaunchedEffect(summary) {
        val current = summary ?: return@LaunchedEffect
        while (!current.expiredAt(now)) {
            delay(current.profile.expiry - now)
            now = Clock.System.now()
        }
    }
    val title = when {
        account == null -> "SOMA 계정 (개발 환경)"
        summary == null -> "SOMA 로그인"
        else -> "SOMA 계정 관리"
    }
    Surface(
        onClick = open,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .testTag("settings-soma-account").semantics { role = Role.Button },
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.accountAction)
            if (account != null) {
                Text(summary?.detail(now) ?: "아이디 없이 사용 중",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
