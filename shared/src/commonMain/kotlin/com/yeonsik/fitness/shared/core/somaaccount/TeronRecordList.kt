package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

private enum class AccountCollection(val action: String, val title: String) {
    RECORDS("SOMA 기록 보기", "SOMA에 저장한 기록"),
    LIBRARY("보관함", "계정 보관함")
}

@Composable
internal fun TeronRecordList(account: TeronAccount, profile: TeronAccount.Profile) {
    val summary by account.settings.collectAsState(initial = account.currentSummary)
    if (summary?.profile !== profile || account.profile !== profile) return
    var open by remember(account) { mutableStateOf<AccountCollection?>(null) }
    val choose: (AccountCollection) -> Unit = { if (open == null) open = it }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 290.dp || LocalDensity.current.fontScale > 1.25f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AccountCollection.entries.forEach { EntryButton(it, choose, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EntryButton(AccountCollection.RECORDS, choose, Modifier.weight(1.25f))
                EntryButton(AccountCollection.LIBRARY, choose, Modifier.weight(1f))
            }
        }
    }
    val panel = open ?: return
    val close = { open = null }
    var expired by remember(summary) { mutableStateOf(account.expired) }
    LaunchedEffect(summary) {
        delay(profile.expiry - Clock.System.now())
        expired = true
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(panel.title, Modifier.semantics { heading() }) },
        confirmButton = { TextButton(close) { Text("닫기") } },
        text = {
            if (expired || account.expired || account.profile !== profile || summary !== account.currentSummary) {
                Status("로그인이 만료됐습니다. 다시 로그인해 주세요.")
            } else key(summary, panel) {
                when (panel) {
                    AccountCollection.RECORDS -> Browse(
                        note = "기기 기록을 바꾸지 않고 날짜와 요약만 확인합니다.",
                        filters = RecordKind.entries,
                        label = { it.label },
                        empty = { "저장한 ${it.label} 기록이 없습니다." },
                        error = "저장한 기록을 불러오지 못했습니다."
                    ) { kind, after ->
                        account.listRecords(profile, kind, after).map {
                            Line(it.id, it.summary, day = it.day.toString())
                        }
                    }
                    AccountCollection.LIBRARY -> Browse(
                        note = "계정에 저장된 항목입니다. 이 기기에는 추가되지 않습니다.",
                        filters = LibraryKind.entries,
                        label = { it.label },
                        empty = { "보관함에 저장된 ${it.label} 항목이 없습니다." },
                        error = "보관함을 불러오지 못했습니다."
                    ) { kind, after ->
                        val zone = TimeZone.currentSystemDefault()
                        account.listLibrary(profile, kind, after).map {
                            val day = it.updated.toLocalDateTime(zone).date
                            Line(it.id, it.title, "$day 수정", it.detail)
                        }
                    }
                }
            }
        }
    )
}

@Composable
private fun EntryButton(panel: AccountCollection, choose: (AccountCollection) -> Unit, modifier: Modifier) {
    OutlinedButton(
        onClick = { choose(panel) },
        modifier = modifier.heightIn(min = 48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) { Text(panel.action, textAlign = TextAlign.Center) }
}

private data class Line(val id: String, val title: String, val day: String, val detail: String? = null)

@Composable
private fun <T> Browse(
    note: String,
    filters: List<T>,
    label: (T) -> String,
    empty: (T) -> String,
    error: String,
    load: suspend (T, String?) -> List<Line>
) {
    var filter by remember { mutableStateOf(filters.first()) }
    val chosen = filter
    val pages = remember(chosen) { AccountPages() }
    val request = key(pages) { pages.requests.collectAsState().value }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(scroll)) {
        Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            filters.forEach { tab ->
                val selected = tab == filter
                val text = label(tab)
                val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    Modifier.weight(if (text.length > 3) 1.35f else 1f)
                        .selectable(selected, role = Role.Tab) { if (!selected) filter = tab }
                        .heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(text, Modifier.padding(vertical = 10.dp), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleSmall, color = color)
                    if (selected) HorizontalDivider(Modifier.align(Alignment.BottomCenter), 2.dp, color)
                }
            }
        }
        HorizontalDivider()
        // No retained rows between filters, page changes, retry or dialog dismissal.
        key(request) {
            var rows by remember { mutableStateOf<List<Line>?>(null) }
            var failed by remember { mutableStateOf(false) }
            LaunchedEffect(request) { scroll.scrollTo(0) }
            LaunchedEffect(request) {
                try {
                    rows = load(chosen, request.after)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed = true
                }
            }
            val page = rows
            when {
                failed -> {
                    Status(error)
                    TextButton({ pages.retry(request) }) { Text("다시 시도") }
                }
                page == null -> LinearProgressIndicator(Modifier.fillMaxWidth().semantics {
                    contentDescription = "${label(chosen)} 불러오는 중"
                })
                page.isEmpty() -> Status(if (request.after == null) empty(chosen) else "마지막 항목입니다.")
                else -> page.forEachIndexed { index, row ->
                    if (index > 0) HorizontalDivider()
                    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) { }
                        .padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(row.day, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(row.title, style = MaterialTheme.typography.bodyLarge)
                        row.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                    }
                }
            }
            if (request.after != null || page?.size == RECORD_PAGE_SIZE) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ pages.previous(request) }, enabled = request.after != null && (page != null || failed)) {
                        Text("이전")
                    }
                    Text("${request.number}쪽", Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        contentDescription = "${request.number}페이지"
                    }, style = MaterialTheme.typography.labelMedium)
                    TextButton({ pages.next(request, page?.size, page?.lastOrNull()?.id) },
                        enabled = page?.size == RECORD_PAGE_SIZE) { Text("다음") }
                }
            }
        }
    }
}

@Composable
private fun Status(text: String) {
    Text(text, Modifier.padding(vertical = 16.dp).semantics { liveRegion = LiveRegionMode.Polite })
}
