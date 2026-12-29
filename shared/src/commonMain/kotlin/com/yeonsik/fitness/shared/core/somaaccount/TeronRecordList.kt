package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.time.Clock

@Composable
internal fun TeronRecordList(account: TeronAccount, profile: TeronAccount.Profile) {
    var show by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { show = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text("SOMA 기록 보기")
    }
    if (!show) return
    val summary by account.settings.collectAsState(initial = account.currentSummary)
    var expired by remember { mutableStateOf(false) }
    LaunchedEffect(profile) {
        delay(profile.expiry - Clock.System.now())
        expired = true
    }
    val active = !expired && summary?.profile === profile && !account.expired
    var kind by remember { mutableStateOf(RecordKind.WORKOUT) }
    val close = { show = false }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("SOMA에 저장한 기록") },
        confirmButton = { TextButton(close) { Text("닫기") } },
        text = {
            if (active) {
                Column {
                    Text("기기 기록을 바꾸지 않고 날짜와 요약만 확인합니다.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (tab in RecordKind.entries) {
                            FilterChip(selected = tab == kind, onClick = { kind = tab },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    .semantics { selected = tab == kind },
                                label = { Text(tab.label) })
                        }
                    }
                    key(kind) { RecordPages(account, profile, kind) }
                }
            } else Text("로그인이 만료됐습니다. 다시 로그인해 주세요.")
        }
    )
}

@Composable
private fun RecordPages(account: TeronAccount, profile: TeronAccount.Profile, kind: RecordKind) {
    var cursors by remember { mutableStateOf(emptyList<String>()) }
    var retry by remember { mutableIntStateOf(0) }
    key(cursors, retry) {
        var rows by remember { mutableStateOf<List<RecordLine>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try {
                rows = account.listRecords(profile, kind, cursors.lastOrNull())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        val page = rows
        Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
            when {
                failed -> {
                    Text("저장한 기록을 불러오지 못했습니다.")
                    TextButton({ retry++ }) { Text("다시 시도") }
                }
                page == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                page.isEmpty() -> Text(if (cursors.isEmpty()) "저장한 ${kind.label} 기록이 없습니다." else "마지막 기록입니다.")
                else -> page.forEach { row ->
                    HorizontalDivider()
                    Column(Modifier.padding(vertical = 10.dp)) {
                        Text(row.day.toString(), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(row.summary, style = MaterialTheme.typography.bodyLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (cursors.isNotEmpty() || page?.size == RECORD_PAGE_SIZE) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ cursors = cursors.dropLast(1) }, enabled = cursors.isNotEmpty()) { Text("이전") }
                TextButton({ page?.lastOrNull()?.let { cursors = cursors + it.id } },
                    enabled = page?.size == RECORD_PAGE_SIZE) { Text("다음") }
            }
        }
    }
}
