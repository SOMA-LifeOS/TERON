package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.reflect.KProperty
import kotlinx.coroutines.CancellationException
import kotlin.time.Clock

internal enum class Page { LOGIN, INVITE, EMAIL, VERIFY, HELP, ACCOUNT, LINK }
internal enum class Input { NAME, INVITE, EMAIL, CODE, PASSWORD, CONFIRM }
internal enum class LoginTone(val spokenLabel: String) { SUCCESS("완료"), INFO("안내"), ERROR("오류") }
internal data class LoginFeedback(val tone: LoginTone, val text: String, val field: Input? = null) {
    init { require(field == null || tone == LoginTone.ERROR) }
}

private class FormValue<T>(initial: T, val changed: () -> Unit) {
    private var value = initial
    operator fun getValue(thisRef: Any?, property: KProperty<*>): T = value
    operator fun setValue(thisRef: Any?, property: KProperty<*>, next: T) {
        value = next
        changed()
    }
}

internal class TeronLoginState(val account: TeronAccount) {
    val changes = MutableStateFlow(0)
    private fun changed() { changes.value++ }
    private fun <T> mutableStateOf(value: T) = FormValue(value, ::changed)
    var page by mutableStateOf(if (account.profile == null) Page.LOGIN else Page.ACCOUNT)
        private set
    private val values = mutableMapOf<Input, String>()
    var feedback by mutableStateOf<LoginFeedback?>(null)
        private set
    val invalid get() = feedback?.field
    val status get() = feedback?.takeIf { it.field == null }
    var busy by mutableStateOf(false)
    var loadingOptions by mutableStateOf(false)
    var methods by mutableStateOf(setOf("invite"))
    var ticket by mutableStateOf<TeronAccount.Ticket?>(null)
    private var version = 0
    private var ending by mutableStateOf(false)
    val locked get() = ending || busy && page !in setOf(Page.EMAIL, Page.ACCOUNT)
    val managing get() = page == Page.ACCOUNT || page == Page.LINK
    val backAllowed get() = page != Page.LOGIN && page != Page.ACCOUNT

    init { values[Input.EMAIL] = account.profile?.email.orEmpty() }

    fun input(key: Input) = values[key].orEmpty()
    fun edit(key: Input, value: String) {
        if (busy) return
        values[key] = value
        changed()
        feedback = null
    }

    fun show(next: Page, notice: LoginFeedback? = null) {
        if (locked) return
        val keepEmail = next == Page.LINK || next == Page.VERIFY ||
            page == Page.VERIFY && next == Page.EMAIL || page == Page.LINK && next == Page.ACCOUNT
        val address = if (keepEmail) input(Input.EMAIL) else account.profile?.email.orEmpty()
        version++
        values.clear()
        values[Input.EMAIL] = address
        if (next != Page.LINK && next != Page.VERIFY) ticket = null
        page = next
        feedback = notice
        busy = false
    }

    fun back() = show(when (page) {
        Page.VERIFY -> Page.EMAIL
        Page.LINK -> Page.ACCOUNT
        else -> Page.LOGIN
    })

    suspend fun signup() {
        if (busy || loadingOptions) return
        val start = version
        loadingOptions = true
        val result = try {
            account.methods()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            setOf("invite")
        } finally {
            loadingOptions = false
        }
        if (version != start || busy) return
        methods = result
        when {
            "email" in result -> show(Page.EMAIL)
            "invite" in result -> show(Page.INVITE)
            else -> feedback = LoginFeedback(LoginTone.INFO, "현재 가입을 받지 않습니다. 기존 계정으로 로그인하세요.")
        }
    }

    private fun fail(key: Input?, text: String) {
        feedback = LoginFeedback(LoginTone.ERROR, text, key)
    }

    private fun validate(name: String, email: String, password: String): Boolean {
        val problem = when {
            page == Page.LOGIN && !id.matches(name) && !mail(name) ->
                Input.NAME to "이메일 주소 또는 4~32자 아이디를 확인하세요."
            page == Page.INVITE && !id.matches(name) ->
                Input.NAME to "영문 소문자로 시작하는 4~32자 아이디를 입력하세요. 숫자, 밑줄, 붙임표도 쓸 수 있습니다."
            page == Page.INVITE && !invite.matches(input(Input.INVITE).trim().lowercase()) ->
                Input.INVITE to "초대 코드 64자리를 모두 붙여 넣으세요."
            (page == Page.EMAIL || page == Page.ACCOUNT || page == Page.INVITE && email.isNotEmpty()) && !mail(email) ->
                Input.EMAIL to "인증 메일을 받을 수 있는 이메일 주소를 확인하세요."
            ticket != null && ticket!!.until <= Clock.System.now() ->
                Input.CODE to "인증 코드가 만료됐습니다. 새 코드를 요청하세요."
            ticket != null && !code.matches(input(Input.CODE)) ->
                Input.CODE to "메일의 인증 코드 6자리를 입력하세요."
            !managing && page != Page.EMAIL && (password.count { !it.isLowSurrogate() } < 12 ||
                password.encodeToByteArray().size > 72 || '\u0000' in password) ->
                Input.PASSWORD to "비밀번호를 12자 이상, UTF-8 기준 72바이트 이내로 입력하세요."
            page in setOf(Page.INVITE, Page.VERIFY) && password != input(Input.CONFIRM) ->
                Input.CONFIRM to "비밀번호가 일치하지 않습니다. 다시 입력하세요."
            else -> return true
        }
        fail(problem.first, problem.second)
        return false
    }

    suspend fun submit(enter: () -> Unit) {
        if (busy || page == Page.HELP || page == Page.ACCOUNT && (account.expired || account.profile?.verified != false)) return
        val name = input(Input.NAME).trim().lowercase()
        val email = input(Input.EMAIL).trim().lowercase()
        val password = input(Input.PASSWORD)
        if (!validate(name, email, password)) return
        val start = version
        busy = true
        feedback = null
        try {
            when (page) {
                Page.EMAIL, Page.ACCOUNT -> {
                    val next = account.request(email, managing)
                    if (start != version) return
                    ticket = next
                    show(if (managing) Page.LINK else Page.VERIFY)
                    return
                }
                Page.LOGIN -> account.login(name, password)
                Page.INVITE -> account.invite(name, password, input(Input.INVITE).trim().lowercase(), email)
                Page.LINK, Page.VERIFY -> account.confirm(email, checkNotNull(ticket), input(Input.CODE),
                    if (managing) null else password)
                Page.HELP -> return
            }
            if (start != version) return
            val linked = page == Page.LINK
            busy = false
            show(Page.ACCOUNT, if (linked) LoginFeedback(LoginTone.SUCCESS, "이메일 인증을 완료했습니다.") else null)
            if (!linked) enter()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (start != version) return
            busy = false
            val reason = (e as? TeronAccount.Failure)?.reason ?: "unavailable"
            val key = when (reason) {
                "verification" -> Input.CODE
                "login_taken" -> Input.NAME
                "invitation" -> Input.INVITE
                "email_taken" -> if (ticket == null) Input.EMAIL else null
                else -> null
            }
            val text = errors[reason] ?: "요청을 완료하지 못했습니다. 잠시 후 다시 시도하세요."
            when {
                reason == "expired" && managing -> show(Page.ACCOUNT, LoginFeedback(LoginTone.INFO, text))
                reason == "signup_closed" || reason == "already_verified" -> feedback = LoginFeedback(LoginTone.INFO, text)
                else -> fail(key, text)
            }
        }
    }

    suspend fun refresh() {
        if (!managing || busy) return
        val start = version
        try {
            account.checkSession()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (version != start || busy) return
            if (account.expired) show(Page.ACCOUNT, LoginFeedback(LoginTone.INFO, errors.getValue("expired")))
            else if (feedback == null) feedback = LoginFeedback(LoginTone.INFO,
                "연결 상태를 확인하지 못했습니다. 기기 기록은 계속 사용할 수 있습니다.")
        }
    }

    suspend fun logout(all: Boolean) {
        if (busy) return
        busy = true
        ending = true
        val note = try {
            account.logout(all)
            LoginFeedback(LoginTone.SUCCESS,
                if (all) "모든 기기에서 로그아웃했습니다." else "이 기기에서 로그아웃했습니다.")
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            LoginFeedback(LoginTone.INFO, if (all)
                "이 기기에서는 로그아웃했습니다. 다른 기기의 로그아웃은 확인하지 못했습니다. 다시 로그인한 뒤 시도하세요."
            else "이 기기에서는 로그아웃했습니다. 서버의 세션 종료는 확인하지 못했습니다.")
        } finally {
            ending = false
            busy = false
        }
        // A response from a previous session must not dismiss or announce a logout to its replacement.
        if (account.profile == null) show(Page.LOGIN, note)
    }

    private companion object {
        val id = Regex("[a-z][a-z0-9_-]{3,31}")
        val invite = Regex("[a-f0-9]{64}")
        val code = Regex("[0-9]{6}")
        val domain = Regex("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,63}")
        fun mail(value: String): Boolean {
            val parts = value.split('@')
            return parts.size == 2 && value.length <= 254 && parts.first().length <= 64 &&
                !value.endsWith(".invalid") && domain.matches(parts.last()) &&
                parts.first().split('.').all { part -> part.isNotEmpty() && part.all { it in "abcdefghijklmnopqrstuvwxyz0123456789!#$%&'*+/=?^_`{|}~-" } }
        }
        val errors = mapOf(
            "credentials" to "이메일 또는 아이디와 비밀번호를 확인하고 다시 시도하세요.",
            "invitation" to "초대 코드가 유효하지 않거나 이미 사용됐습니다. 새 초대 코드를 요청하세요.",
            "verification" to "인증 코드를 확인하세요. 5번 틀렸거나 만료됐다면 새 코드를 받으세요.",
            "expired" to "로그인 시간이 만료됐습니다. 다시 로그인하세요.",
            "signup_closed" to "지금은 이 방법으로 가입할 수 없습니다. 이미 계정이 있다면 아이디나 이메일로 로그인하세요.",
            "login_taken" to "이미 사용 중인 아이디입니다. 다른 아이디를 입력하세요.",
            "email_taken" to "이미 다른 계정에서 인증한 이메일입니다. 다른 주소를 입력하세요.",
            "already_verified" to "이미 인증한 계정입니다. 다시 로그인해 등록된 이메일을 확인하세요.",
            "mail_unavailable" to "인증 메일을 보낼 수 없습니다. 잠시 후 다시 시도하세요.",
            "slow_down" to "요청이 너무 많습니다. 잠시 기다린 뒤 다시 시도하세요.",
            "provider" to "인증 서버에 문제가 있습니다. 잠시 후 다시 시도하세요.",
            "unavailable" to "서버에 연결할 수 없습니다. 인터넷 연결을 확인하고 다시 시도하세요."
        )
    }
}
