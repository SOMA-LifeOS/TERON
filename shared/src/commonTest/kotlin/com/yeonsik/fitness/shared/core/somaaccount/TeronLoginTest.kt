package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class TeronLoginTest {
    private val user = "4ddf1a03-5114-4cd2-a39a-47c890acf0af"
    private val installation = "d8022a34-59b8-407b-a93a-aca782252687"
    private val token = "a".repeat(64)
    private val password = "synthetic-only-123"
    private val response = """{"account":"$user","expires":"2099-01-01T00:00:00Z","token":"$token","email":null,"emailVerified":false}"""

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
        form.edit(Input.NAME, " Sample-ID ")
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
        assertEquals(listOf("sessions", "me", "sessions/end"), paths)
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
