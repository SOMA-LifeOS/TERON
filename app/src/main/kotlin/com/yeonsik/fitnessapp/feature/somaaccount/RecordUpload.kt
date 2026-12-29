package com.yeonsik.fitnessapp.feature.somaaccount

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yeonsik.fitness.shared.core.somaaccount.TeronAccount
import kotlinx.coroutines.*
import kotlinx.serialization.json.*

private val labels = mapOf("workout" to "운동", "meal" to "식사", "weight" to "체중")
private fun JsonObject.kind() = getValue("kind").jsonPrimitive.content

internal fun uploadBatches(rows: List<JsonObject>): List<List<JsonObject>> {
    val result = mutableListOf<List<JsonObject>>()
    var batch = mutableListOf<JsonObject>()
    var bytes = 0
    for (row in rows) {
        val size = row.toString().toByteArray().size + 1
        require(size <= 130000)
        if (batch.size == 50 || bytes + size > 130000) {
            result.add(batch)
            batch = mutableListOf()
            bytes = 0
        }
        batch.add(row)
        bytes += size
    }
    if (batch.isNotEmpty()) result.add(batch)
    return result
}

@Composable
internal fun RecordUpload(account: TeronAccount, source: DeviceRecords) {
    val profile = account.profile
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
        Text(if (profile == null) "기기 기록 미리보기" else "기기 기록 올리기")
    }
    if (!open) return
    var snapshot by remember { mutableStateOf<DeviceSnapshot?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var consent by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("기록을 확인하고 있습니다.") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        try {
            val data = source.read()
            withContext(Dispatchers.Default) { uploadBatches(data.records) }
            snapshot = data
            status = when {
                data.records.isEmpty() -> "현재 기기 프로필에 올릴 기록이 없습니다."
                profile == null -> "로그인 후 올릴 항목을 선택할 수 있습니다."
                else -> "올릴 항목을 선택하세요."
            }
        } catch (e: CancellationException) { throw e }
        catch (_: MissingSource) {
            status = if (profile == null) "연결한 SOMA 계정으로 로그인한 뒤 기록을 확인하세요."
                else "현재 기기 기록이 다른 계정에 연결되어 있습니다. 처음 기록을 올린 SOMA 계정으로 로그인하세요."
        }
        catch (_: Exception) { status = "기기 기록을 읽을 수 없습니다. 잠시 후 다시 시도하세요." }
    }
    val counts = remember(snapshot) { snapshot?.records?.groupingBy { it.kind() }?.eachCount().orEmpty() }
    val total = selected.sumOf { counts[it] ?: 0 }
    val editable = !sending && !done && profile != null && !account.expired
    AlertDialog(
        onDismissRequest = { if (!sending) open = false },
        title = { Text(if (profile == null) "기기 기록 미리보기" else "SOMA에 기록 올리기") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (profile != null) Text("받는 계정  " + profile.login, style = MaterialTheme.typography.titleMedium)
                Text("현재 기기 프로필의 삭제되지 않은 기록만 포함합니다.")
                if (snapshot != null) labels.forEach { (kind, label) ->
                    val n = counts[kind] ?: 0
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                        if (profile != null) Checkbox(kind in selected, { checked ->
                            selected = if (checked) selected + kind else selected - kind
                            consent = false
                        }, enabled = editable && n > 0)
                        Text("$label ${n}건")
                    }
                }
                Text("운동 종목·세트와 식사 항목·영양 정보가 포함됩니다. GPS 좌표와 자유 메모는 제외합니다.")
                Spacer(Modifier.height(8.dp))
                Text("기기 원본은 유지됩니다. 기기에서 삭제해도 SOMA에 올린 사본은 남습니다.")
                if (profile != null) Text("처음 올릴 때 이 계정에 기기 기록을 연결합니다. 이후에도 직접 선택해야 올라갑니다.")
                if (profile != null && !done) Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(consent, { consent = it }, enabled = editable && total > 0)
                    Text("선택한 건강 기록을 이 계정에 저장하는 데 동의합니다.")
                }
                Text(status, color = MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton({ open = false }, enabled = !sending) { Text("닫기") } },
        confirmButton = {
            if (profile != null && !done) Button(enabled = editable && consent && total > 0, onClick = {
                if (sending) return@Button
                sending = true
                val data = checkNotNull(snapshot)
                scope.launch {
                    var saved = 0
                    try {
                        check(account.profile === profile)
                        source.rememberSource(data, checkNotNull(account.activeAccountId))
                        val batches = withContext(Dispatchers.Default) { uploadBatches(data.records.filter { it.kind() in selected }) }
                        for (batch in batches) {
                            status = "저장 확인 $saved / $total"
                            check(source.stillCurrent(data))
                            account.saveRecords(profile, batch)
                            saved += batch.size
                        }
                        done = true
                        status = "SOMA에 ${saved}건을 저장했습니다."
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        consent = false
                        status = "저장 확인 $saved / $total · " + when ((e as? TeronAccount.Failure)?.reason) {
                            "expired" -> "다시 로그인하세요."
                            "conflict" -> "서버에 다른 버전이 있어 중단했습니다."
                            else -> "연결과 기기 계정을 확인하고 다시 시도하세요. 같은 기록은 중복되지 않습니다."
                        }
                    } finally { sending = false }
                }
            }) { Text(if (sending) "올리는 중…" else "${total}건 올리기") }
        }
    )
}
