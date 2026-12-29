package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import kotlin.time.Clock

class TeronLoginTest {
    private val user = "4ddf1a03-5114-4cd2-a39a-47c890acf0af"
    private val installation = "d8022a34-59b8-407b-a93a-aca782252687"
    private val token = "a".repeat(64)
    private val password = "synthetic-only-123"
    private val response = """{"account":"$user","expires":"2099-01-01T00:00:00Z","token":"$token","email":null,"emailVerified":false}"""

    @Test
    fun settingsFollowLoginVerificationRevocationAndLogout() = runTest {
        val paths = mutableListOf<String>()
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                paths += path.substringAfter("/v1/soma-teron/v1/")
                return when (paths.last()) {
                    "sessions" -> SomaHttpResponse(200, response)
                    "me/email/confirm" -> SomaHttpResponse(200,
                        """{"account":"$user","email":"sample@example.org","emailVerified":true}""")
                    "me" -> SomaHttpResponse(401, """{"error":"expired"}""")
                    else -> fail("Unexpected request")
                }
            }
        }, installation)
        val labels = mutableListOf<String?>()
        backgroundScope.launch { account.settings.collect { labels += it?.detail(Clock.System.now()) } }
        testScheduler.runCurrent()
        account.login("sample-id", password)
        testScheduler.runCurrent()
        val current = checkNotNull(account.currentSummary)
        assertTrue(current.expiredAt(current.profile.expiry))
        assertEquals(Page.ACCOUNT, TeronLoginState(account).page)
        account.confirm("sample@example.org", TeronAccount.Ticket(token, current.profile.expiry), "123456", null)
        testScheduler.runCurrent()
        assertEquals(user, account.activeAccountId)
        assertFailsWith<TeronAccount.Failure> { account.checkSession() }
        testScheduler.runCurrent()
        assertNull(account.activeAccountId)
        TeronLoginState(account).logout(false)
        testScheduler.runCurrent()
        assertEquals(listOf(null, "sample-id · 이메일 미등록", "sample-id · 이메일 인증 완료",
            "세션 만료 · 다시 로그인해 주세요", null), labels)
        assertEquals(listOf("sessions", "me/email/confirm", "me"), paths)
    }

    @Test
    fun delayedLogoutDoesNotClearTheNextLogin() = runTest {
        val waiting = CompletableDeferred<SomaHttpResponse>()
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                if (path.endsWith("/sessions")) return SomaHttpResponse(200, response.replace("null", "\"pending@example.org\""))
                return waiting.await()
            }
        }, installation)
        account.login("first-user", password)
        val form = TeronLoginState(account)
        val ending = launch { form.logout(true) }
        testScheduler.runCurrent()
        account.login("next-user", password)
        waiting.complete(SomaHttpResponse(401, """{"error":"expired"}"""))
        ending.join()
        assertEquals(Page.ACCOUNT, form.page)
        assertNull(form.feedback)
        assertEquals("next-user · 이메일 미인증", account.currentSummary?.detail(Clock.System.now()))
    }

    @Test
    fun uploadsUseConfirmedSessionOnly() = runTest {
        var saves = 0
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                if (path.endsWith("/sessions")) return SomaHttpResponse(200, response)
                assertTrue(path.endsWith("/records/save"))
                assertEquals(token, bearer)
                val body = Json.parseToJsonElement(jsonBody!!).jsonObject
                assertEquals(setOf("installation", "consent", "records"), body.keys)
                assertEquals("android-records-v1", body.getValue("consent").jsonPrimitive.content)
                saves++
                return SomaHttpResponse(200, """{"account":"$user","saved":1}""")
            }
        }, installation)
        account.login("sample-id", password)
        val confirmed = checkNotNull(account.profile)
        val rows = listOf(buildJsonObject { put("kind", "weight") })
        account.saveRecords(confirmed, rows)
        account.login("another", password)
        assertFailsWith<TeronAccount.Failure> { account.saveRecords(confirmed, rows) }
        assertEquals(1, saves)
    }

    @Test
    fun loginAndLogout() = runTest {
        val paths = mutableListOf<String>()
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                assertEquals("POST", method)
                val route = path.removePrefix("/functions/v1/soma-teron/v1/")
                paths.add(route)
                val body = Json.parseToJsonElement(jsonBody!!).jsonObject
                assertEquals(installation, body["installation"]?.jsonPrimitive?.content)
                if (route == "sessions") {
                    assertNull(bearer)
                    assertEquals("sample-id", body["login"]?.jsonPrimitive?.content)
                    assertEquals(setOf("login", "password", "installation"), body.keys)
                    return SomaHttpResponse(200, response)
                }
                assertEquals(token, bearer)
                return SomaHttpResponse(200, """{"account":"$user"}""")
            }
        }, installation)
        val form = TeronLoginState(account)
        form.submit { fail() }
        assertEquals(Input.NAME, form.invalid)
        assertEquals(LoginTone.ERROR, form.feedback?.tone)
        assertNull(form.status)
        form.edit(Input.NAME, " Sample-ID ")
        assertNull(form.feedback)
        form.edit(Input.PASSWORD, password)
        var entered = false
        form.submit { entered = true }
        assertTrue(entered)
        assertEquals("", form.input(Input.PASSWORD))
        assertEquals(Page.ACCOUNT, form.page)
        form.refresh()
        form.logout(false)
        assertNull(account.profile)
        assertEquals(Page.LOGIN, form.page)
        assertEquals(LoginFeedback(LoginTone.SUCCESS, "이 기기에서 로그아웃했습니다."), form.status)
        assertNull(form.invalid)
        form.edit(Input.NAME, "sample-id")
        assertNull(form.feedback)
        assertEquals(listOf("sessions", "me", "sessions/end"), paths)
    }

    @Test
    fun logoutDistinguishesAcknowledgedAndLocalOnlyResults() = runTest {
        for (all in listOf(false, true)) for (acknowledged in listOf(false, true)) {
            val account = TeronAccount(object : SomaHttpTransport {
                override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                    if (path.endsWith("/sessions")) return SomaHttpResponse(200, response)
                    assertTrue(path.endsWith(if (all) "sessions/revoke-all" else "sessions/end"))
                    return if (acknowledged) SomaHttpResponse(200, """{"account":"$user"}""")
                    else SomaHttpResponse(503, """{"error":"unavailable"}""")
                }
            }, installation)
            account.login("sample-id", password)
            val form = TeronLoginState(account)
            form.logout(all)
            val status = assertNotNull(form.status)
            assertEquals(if (acknowledged) LoginTone.SUCCESS else LoginTone.INFO, status.tone)
            assertEquals(!acknowledged, "확인하지 못했습니다" in status.text)
            assertEquals(acknowledged && all, "모든 기기에서 로그아웃했습니다." == status.text)
            assertNull(form.invalid)
            assertNull(account.profile)
            assertEquals(Page.LOGIN, form.page)
        }
    }

    @Test
    fun requestErrorsAndAvailabilityNoticesDoNotMarkAnInputInvalid() = runTest {
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?) =
                if (path.endsWith("/options")) SomaHttpResponse(200, """{"email":false,"invite":false}""")
                else SomaHttpResponse(401, """{"error":"credentials"}""")
        }, installation)
        val form = TeronLoginState(account)
        form.submit { fail() }
        assertEquals(Input.NAME, form.invalid)
        form.signup()
        assertNull(form.invalid)
        assertEquals(LoginTone.INFO, form.status?.tone)
        form.edit(Input.NAME, "sample-id")
        form.edit(Input.PASSWORD, password)
        form.submit { fail() }
        assertNull(form.invalid)
        assertEquals(LoginTone.ERROR, form.status?.tone)
        form.show(Page.HELP)
        assertNull(form.feedback)
    }

    @Test
    fun emailLinkedIsSuccessWhileSessionExpiryIsGuidance() = runTest {
        val account = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?) =
                when (path.substringAfter("/soma-teron/v1/")) {
                    "sessions" -> SomaHttpResponse(200, response)
                    "me/email/request" -> SomaHttpResponse(200, """{"challenge":"$token","expiresIn":600}""")
                    "me/email/confirm" -> SomaHttpResponse(200,
                        """{"account":"$user","emailVerified":true,"email":"sample@example.org"}""")
                    "me" -> SomaHttpResponse(401, """{"error":"expired"}""")
                    else -> fail("unexpected route")
                }
        }, installation)
        account.login("sample-id", password)
        val form = TeronLoginState(account)
        form.edit(Input.EMAIL, "sample@example.org")
        form.submit { fail() }
        assertEquals(Page.LINK, form.page)
        form.edit(Input.CODE, "123456")
        form.submit { fail() }
        assertEquals(Page.ACCOUNT, form.page)
        assertEquals(LoginFeedback(LoginTone.SUCCESS, "이메일 인증을 완료했습니다."), form.status)
        form.refresh()
        assertEquals(LoginTone.INFO, form.status?.tone)
        assertTrue(account.expired)
    }

    @Test
    fun lateEmailResponseAndDuplicateSubmit() = runTest {
        val reply = CompletableDeferred<SomaHttpResponse>()
        var requests = 0
        val form = TeronLoginState(TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                if (path.endsWith("options")) return SomaHttpResponse(200, """{"email":true,"invite":false}""")
                requests++
                return reply.await()
            }
        }, installation))
        form.signup()
        assertEquals(Page.EMAIL, form.page)
        form.edit(Input.EMAIL, "sample@example.org")
        val waiting = launch { form.submit { fail() } }
        testScheduler.runCurrent()
        form.submit { fail() }
        form.back()
        reply.complete(SomaHttpResponse(200, """{"challenge":"$token","expiresIn":600}"""))
        waiting.join()
        assertEquals(1, requests)
        assertEquals(Page.LOGIN, form.page)
        assertNull(form.ticket)
    }
}
