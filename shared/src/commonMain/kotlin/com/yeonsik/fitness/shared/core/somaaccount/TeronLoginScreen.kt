package com.yeonsik.fitness.shared.core.somaaccount

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.yeonsik.fitness.shared.core.ui.FitnessComposeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock

@Composable
fun TeronLoginScreen(account: TeronAccount, close: () -> Unit, records: (@Composable () -> Unit)? = null, systemBack: @Composable (() -> Unit) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = if (scheme.accountAction == scheme.primary) scheme
        else scheme.copy(primary = scheme.accountAction, onPrimary = scheme.surface)
    MaterialTheme(colorScheme = colors) { LoginContent(account, close, records, systemBack) }
}

@Composable
private fun LoginContent(account: TeronAccount, close: () -> Unit, records: (@Composable () -> Unit)?, systemBack: @Composable (() -> Unit) -> Unit) {
    val form = remember(account) { TeronLoginState(account) }
    val scope = rememberCoroutineScope()
    val revision by form.changes.collectAsState()
    val back = {
        if (!form.locked) {
            if (form.backAllowed) form.back() else close()
        }
    }
    systemBack(back)
    LaunchedEffect(account) { form.refresh() }
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background).safeDrawingPadding().imePadding()) {
        val wide = maxWidth >= 600.dp
        val short = maxHeight <= 580.dp
        val inset = when {
            maxWidth < 375.dp -> 20.dp
            maxWidth < 480.dp -> 24.dp
            else -> 36.dp
        }
        Surface(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = if (wide) 24.dp else 0.dp,
                vertical = if (wide && !short) 24.dp else 0.dp).widthIn(max = 480.dp).fillMaxWidth().fillMaxHeight(),
            shape = RoundedCornerShape(if (wide) 16.dp else 0.dp),
            color = colors.surface
        ) {
            Column {
                Row(Modifier.fillMaxWidth().heightIn(min = if (short) 48.dp else 64.dp)
                    .padding(start = if (form.backAllowed) 4.dp else inset, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (form.backAllowed) NavigationButton(true, !form.locked, back)
                    Text("SOMA", style = MaterialTheme.typography.titleMedium)
                    VerticalDivider(Modifier.padding(horizontal = 12.dp).height(18.dp))
                    Text("TERON", color = colors.primary, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    NavigationButton(false, !form.locked, close)
                }
                HorizontalDivider()
                key(form.page) {
                    val scroll = rememberScrollState()
                    val status = remember(revision) { form.status }
                    LaunchedEffect(status) { if (status != null) scroll.scrollTo(0) }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                        .padding(start = inset, end = inset, top = if (short) 12.dp else 24.dp,
                            bottom = if (short) 20.dp else 32.dp), verticalArrangement = Arrangement.Center) {
                        FormBody(form, revision, close, { scope.launch { form.submit(close) } }, short, records)
                    }
                }
            }
        }
    }
}

@Composable
private fun NavigationButton(back: Boolean, enabled: Boolean, click: () -> Unit) {
    IconButton(click, enabled = enabled, modifier = Modifier.size(48.dp).semantics {
        contentDescription = if (back) "이전 화면" else "닫기"
    }) {
        val color = LocalContentColor.current
        Canvas(Modifier.size(20.dp)) {
            val stroke = 2.dp.toPx()
            val a = size.width * .18f
            val b = size.width - a
            if (back) {
                val left = Offset(a, center.y)
                drawLine(color, Offset(center.x, a), left, stroke, StrokeCap.Round)
                drawLine(color, left, Offset(center.x, b), stroke, StrokeCap.Round)
                drawLine(color, left, Offset(b, center.y), stroke, StrokeCap.Round)
            } else {
                drawLine(color, Offset(a, a), Offset(b, b), stroke, StrokeCap.Round)
                drawLine(color, Offset(a, b), Offset(b, a), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun FormBody(form: TeronLoginState, revision: Int, close: () -> Unit, submit: () -> Unit, short: Boolean, records: (@Composable () -> Unit)?) {
    val scope = rememberCoroutineScope()
    val page = remember(revision) { form.page }
    val profile = form.account.profile
    val login = page == Page.LOGIN
    val signup = page == Page.INVITE || page == Page.EMAIL
    val pending = page == Page.ACCOUNT && profile?.verified == false && !form.account.expired
    val colors = MaterialTheme.colorScheme
    val (title, info) = when (page) {
        Page.LOGIN -> "SOMA 로그인" to "SOMA에 저장한 운동, 식사, 체중 기록을 확인하세요."
        Page.INVITE -> "계정 만들기" to "아이디로 바로 가입하고 이메일은 나중에 인증할 수 있습니다."
        Page.EMAIL -> "계정 만들기" to "이메일로 받은 인증 코드를 확인하면 계정이 만들어집니다."
        Page.VERIFY -> "이메일 인증" to "가입 가능한 주소로 보낸 인증 코드를 입력하고 비밀번호를 설정하세요."
        Page.LINK -> "이메일 인증" to "현재 계정에 연결할 주소로 보낸 인증 코드를 입력하세요."
        Page.HELP -> "로그인 도움말" to "가입할 때 만든 아이디나 인증을 마친 이메일로 로그인하세요."
        Page.ACCOUNT -> "계정 관리" to "로그인해도 기존 운동 기록은 이 기기에 남습니다."
    }
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    Spacer(Modifier.height(8.dp))
    val status = form.status
    if (status == null) Text(info, color = colors.onSurfaceVariant) else LoginStatus(status)
    Spacer(Modifier.height(if (short) 0.dp else 10.dp))
    if (page == Page.HELP) {
        Text("메일이 오지 않으면 주소와 스팸함을 확인한 뒤 1분 후에 새 코드를 요청하세요.")
        Spacer(Modifier.height(18.dp))
        Text("비밀번호를 잊었다면 운영자에게 문의하세요. 비밀번호나 인증 코드는 보내지 마세요.")
    }
    if (signup && form.methods.size == 2) {
        Row(Modifier.fillMaxWidth()) {
            for (option in listOf(Page.EMAIL, Page.INVITE)) {
                TextButton({ form.show(option) }, enabled = !form.locked,
                    modifier = Modifier.weight(1f).semantics { selected = option == page }) {
                    Text(if (option == Page.EMAIL) "이메일로 가입" else "초대 코드로 가입")
                }
            }
        }
    }
    if (login || page == Page.INVITE) {
        LoginField(form, revision, Input.NAME, if (login) "이메일 또는 아이디" else "아이디",
            if (login) "이메일 또는 아이디 입력" else "영문 소문자로 시작하는 4~32자", submit)
    }
    if (page == Page.INVITE) LoginField(form, revision, Input.INVITE, "초대 코드", "초대 코드 64자리 붙여넣기", submit)
    if (page == Page.ACCOUNT && profile != null) {
        Text(profile.login, style = MaterialTheme.typography.titleMedium)
        Text(when {
            profile.verified && profile.login == profile.email -> "이메일 인증 완료"
            profile.verified -> "이메일 인증 완료 · ${profile.email}"
            profile.email == null -> "이메일 미등록"
            else -> "이메일 미인증"
        })
        if (!form.busy && !form.account.expired) {
            Spacer(Modifier.height(12.dp))
            TeronRecordList(form.account, profile)
            records?.invoke()
        }
    }
    if (signup || pending) LoginField(form, revision, Input.EMAIL, if (page == Page.INVITE) "이메일 (선택)" else "이메일",
        "name@example.com", submit, last = page != Page.INVITE)
    val ticket = form.ticket
    var remaining by remember(ticket) { mutableStateOf(0L) }
    if (ticket != null) {
        LaunchedEffect(ticket) {
            while (true) {
                remaining = (ticket.until.epochSeconds - Clock.System.now().epochSeconds).coerceAtLeast(0)
                if (remaining == 0L) break
                delay(1000)
            }
        }
        Text(form.input(Input.EMAIL))
        LoginField(form, revision, Input.CODE, "인증 코드", "숫자 6자리", submit, last = page == Page.LINK,
            help = if (remaining == 0L) "인증 코드가 만료됐습니다. 새 코드를 요청하세요."
            else "코드 유효 시간 · ${remaining / 60}:${(remaining % 60).toString().padStart(2, '0')}")
    }
    if (login || page == Page.INVITE || page == Page.VERIFY) {
        LoginField(form, revision, Input.PASSWORD, "비밀번호", if (login) "비밀번호 입력" else "12자 이상", submit,
            last = login, help = if (login) null else "12자 이상, UTF-8 기준 72바이트 이내")
        if (!login) LoginField(form, revision, Input.CONFIRM, "비밀번호 확인", "비밀번호를 한 번 더 입력하세요", submit, last = true)
    }
    val action = when (page) {
        Page.LOGIN -> "로그인" to "로그인 중…"
        Page.INVITE -> "초대로 가입하기" to "가입 중…"
        Page.VERIFY -> "인증하고 가입" to "가입 중…"
        Page.LINK -> "이메일 인증하기" to "인증 중…"
        Page.EMAIL, Page.ACCOUNT -> if (page == Page.EMAIL || pending) "인증 코드 받기" to "인증 메일 보내는 중…" else null
        Page.HELP -> null
    }
    if (action != null) {
        Spacer(Modifier.height(24.dp))
        Button(submit, enabled = !form.busy && (ticket == null || remaining > 0),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("soma-submit"),
            colors = ButtonDefaults.buttonColors(containerColor = colors.inversePrimary,
                contentColor = androidx.compose.ui.graphics.Color(FitnessComposeTokens.COLOR_BLUE_INK)),
            shape = RoundedCornerShape(FitnessComposeTokens.BUTTON_RADIUS_DP.dp)) {
            Text(if (form.busy) action.second else action.first)
        }
    }
    if (login) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Text("처음이신가요?")
            TextButton({ scope.launch { form.signup() } }, enabled = !form.busy && !form.loadingOptions) {
                Text(if (form.loadingOptions) "가입 방법 확인 중…" else "계정 만들기")
            }
        }
    }
    if (ticket != null) TextButton(form::back, enabled = !form.locked) { Text("이메일 수정 또는 코드 다시 받기") }
    if (page == Page.ACCOUNT) {
        Text(if (form.account.expired) "세션 만료" else "앱을 종료하면 다시 로그인해야 합니다.")
        if (!form.account.expired) Text("모든 기기에서 로그아웃하면 다른 SOMA 앱의 로그인도 종료됩니다.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton({ scope.launch { form.logout(false) } }, enabled = !form.busy) { Text("이 기기에서 로그아웃") }
        TextButton({ scope.launch { form.logout(true) } }, enabled = !form.busy && !form.account.expired) { Text("모든 기기에서 로그아웃") }
    }
    if (signup || page == Page.VERIFY) TextButton({ form.show(Page.LOGIN) }, enabled = !form.locked) { Text("이미 계정이 있어요") }
    Spacer(Modifier.height(24.dp))
    HorizontalDivider()
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(close, enabled = !form.locked, modifier = Modifier.testTag("soma-local")) {
            Text(if (form.managing) "기기 기록으로 돌아가기" else "아이디 없이 사용")
        }
        if (login) TextButton({ form.show(Page.HELP) }, enabled = !form.locked) { Text("로그인 도움말") }
    }
    if (login && !form.busy) records?.invoke()
    if (!form.managing) Text("아이디 없이 작성한 기록은 이 기기에만 저장됩니다.", style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun LoginStatus(status: LoginFeedback) {
    val colors = MaterialTheme.colorScheme
    val color = when (status.tone) {
        LoginTone.SUCCESS -> colors.primary
        LoginTone.INFO -> colors.onSurfaceVariant
        LoginTone.ERROR -> colors.error
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (status.tone == LoginTone.SUCCESS) {
            Canvas(Modifier.size(18.dp)) {
                val pivot = Offset(size.width * .38f, size.height * .76f)
                drawLine(color, Offset(size.width * .12f, size.height * .5f), pivot, 2.dp.toPx(), StrokeCap.Round)
                drawLine(color, pivot, Offset(size.width * .9f, size.height * .22f), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        Text(status.text, color = color, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.testTag("soma-feedback-${status.tone.name.lowercase()}").semantics {
                stateDescription = status.tone.spokenLabel
                liveRegion = if (status.tone == LoginTone.ERROR) LiveRegionMode.Assertive else LiveRegionMode.Polite
            })
    }
}

@Composable
private fun LoginField(form: TeronLoginState, revision: Int, key: Input, label: String, hint: String, submit: () -> Unit,
    last: Boolean = false, help: String? = null) {
    val password = key == Input.PASSWORD || key == Input.CONFIRM
    val focus = remember { FocusRequester() }
    var reveal by remember { mutableStateOf(false) }
    val issue = remember(revision) { form.feedback?.takeIf { it.field == key } }
    LaunchedEffect(issue) { if (issue != null) focus.requestFocus() }
    Spacer(Modifier.height(18.dp))
    Text(label, style = MaterialTheme.typography.labelLarge)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = form.input(key), onValueChange = { value ->
            if (key != Input.CODE || value.length <= 6 && value.all { it in '0'..'9' }) form.edit(key, value)
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(focus)
            .testTag("soma-${key.name.lowercase()}").semantics {
                contentDescription = label
                if (issue != null) error(issue.text)
            },
        placeholder = { Text(hint, maxLines = 1) }, singleLine = true, readOnly = form.busy,
        isError = issue != null, shape = RoundedCornerShape(FitnessComposeTokens.INPUT_RADIUS_DP.dp),
        visualTransformation = if ((password && !reveal) || key == Input.INVITE) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = if (last) ImeAction.Done else ImeAction.Next,
            keyboardType = when {
                key == Input.CODE -> KeyboardType.Number
                password || key == Input.INVITE -> KeyboardType.Password
                key == Input.EMAIL || key == Input.NAME && form.page == Page.LOGIN -> KeyboardType.Email
                else -> KeyboardType.Ascii
            }),
        keyboardActions = KeyboardActions(onDone = { if (last) submit() }),
        trailingIcon = if (password) {
            { TextButton({ reveal = !reveal }, modifier = Modifier.semantics {
                contentDescription = label + if (reveal) " 숨기기" else " 표시"
                selected = reveal
            }) { Text(if (reveal) "숨기기" else "표시") } }
        } else null
    )
    if (issue != null) {
        Text(issue.text, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    } else if (help != null) Text(help, style = MaterialTheme.typography.bodySmall)
}
