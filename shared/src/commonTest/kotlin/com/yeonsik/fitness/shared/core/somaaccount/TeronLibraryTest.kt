package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*
import kotlin.time.Instant

class TeronLibraryTest {
    private val owner = "11111111-1111-4111-8111-111111111111"
    private val other = "22222222-2222-4222-8222-222222222222"
    private val installation = "33333333-3333-4333-8333-333333333333"
    private val first = "00000000-0000-4000-8000-000000000001"
    private val last = "00000000-0000-4000-8000-000000000002"
    private val updated = "2026-12-18T11:00:00.123Z"
    private val token = "b".repeat(64)

    private suspend fun signedIn(load: suspend (JsonObject) -> SomaHttpResponse): TeronAccount {
        val client = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                assertEquals("POST", method)
                val body = Json.parseToJsonElement(checkNotNull(jsonBody)).jsonObject
                assertEquals(installation, body["installation"]?.jsonPrimitive?.content)
                if (path.endsWith("/sessions")) return SomaHttpResponse(200,
                    """{"account":"$owner","token":"$token","expires":"2099-01-01T00:00:00Z","emailVerified":false}""")
                assertEquals(token, bearer)
                if (path.endsWith("/sessions/end")) return SomaHttpResponse(200, """{"account":"$owner"}""")
                assertEquals("/functions/v1/soma-teron/v1/library/list", path)
                val keys = setOf("installation", "kind", "limit")
                assertEquals(if ("after" in body) keys + "after" else keys, body.keys)
                assertEquals(10, body.getValue("limit").jsonPrimitive.int)
                return load(body)
            }
        }, installation)
        client.login("test-user", "test-only")
        return client
    }

    private fun entry(
        kind: String = "food", id: String = first, title: String = "콩", detail: String? = "예시",
        timestamp: String = updated
    ) = buildJsonObject {
        put("kind", kind)
        put("id", id)
        put("title", title)
        put("detail", detail)
        put("updated", timestamp)
    }

    private fun page(vararg rows: JsonObject, user: String = owner) = SomaHttpResponse(200, buildJsonObject {
        put("account", user)
        put("records", JsonArray(rows.toList()))
    }.toString())

    @Test fun filtersAndOptionalCursorsUseOnlyTheLibraryContract() = runTest {
        val seen = mutableListOf<String>()
        val account = signedIn { body ->
            val kind = body.getValue("kind").jsonPrimitive.content
            seen += kind
            when (kind) {
                "food" -> if ("after" !in body) page(entry()) else {
                    assertEquals(first, body.getValue("after").jsonPrimitive.content)
                    page(entry(id = last, title = "두부", detail = null))
                }
                "routine" -> page(entry("routine", title = "아침 운동", detail = " "))
                "template" -> page()
                else -> fail("unknown filter")
            }
        }
        val profile = checkNotNull(account.profile)
        val item = account.listLibrary(profile, LibraryKind.FOOD).single()
        assertEquals(LibraryLine(first, "콩", "예시", Instant.parse(updated)), item)
        val second = account.listLibrary(profile, LibraryKind.FOOD, item.id).single()
        assertEquals("두부", second.title)
        assertNull(second.detail)
        assertNull(account.listLibrary(profile, LibraryKind.ROUTINE).single().detail)
        assertTrue(account.listLibrary(profile, LibraryKind.TEMPLATE).isEmpty())
        assertEquals(listOf("food", "food", "routine", "template"), seen)
    }

    @Test fun rejectsInvalidRowsDuplicateOrRegressingCursorsAndOversizePages() = runTest {
        fun field(key: String, value: JsonElement) = JsonObject(entry() + (key to value))
        val invalid = listOf(
            page(entry("routine")), page(entry(id = "broken")), page(entry(), entry()),
            page(entry(id = last), entry()), page(entry(title = "")), page(entry(title = "   ")),
            page(entry(title = "가".repeat(161))), page(entry(detail = "나".repeat(241))),
            page(field("title", JsonNull)), page(field("title", JsonPrimitive(123))),
            page(field("detail", JsonPrimitive(true))), page(JsonObject(entry() - "detail")),
            page(entry(timestamp = "2026-12-50T00:00:00Z")),
            page(entry(timestamp = "2026-12-18T20:00:00+09:00")),
            page(*Array(11) { i -> entry(id = first.dropLast(2) + i.toString().padStart(2, '0')) })
        )
        for (reply in invalid) {
            val account = signedIn { reply }
            assertFails { account.listLibrary(account.profile!!, LibraryKind.FOOD) }
            assertFalse(account.expired)
        }
        var sent = 0
        val account = signedIn { sent++; page(entry()) }
        assertFails { account.listLibrary(account.profile!!, LibraryKind.FOOD, "invalid") }
        assertEquals(0, sent)
        assertFails { account.listLibrary(account.profile!!, LibraryKind.FOOD, first) }
        assertFails { account.listLibrary(account.profile!!, LibraryKind.FOOD, last) }
        assertEquals(2, sent)
    }

    @Test fun acceptsFullPageAndMaximumDisplayLengths() = runTest {
        val title = "🍎".repeat(160)
        val detail = "가".repeat(240)
        val account = signedIn {
            page(*Array(10) { i ->
                entry(id = first.dropLast(1) + i, title = title, detail = detail)
            })
        }
        val rows = account.listLibrary(account.profile!!, LibraryKind.FOOD)
        assertEquals(10, rows.size)
        assertEquals(title, rows.first().title)
        assertEquals(detail, rows.last().detail)
    }

    @Test fun refusesWrongOwnerRevocationOrALateResponseAfterSessionReplacement() = runTest {
        for (reply in listOf(page(entry(), user = other), SomaHttpResponse(401, """{"error":"expired"}"""))) {
            var calls = 0
            val account = signedIn { calls++; reply }
            repeat(2) {
                assertEquals("expired", assertFailsWith<TeronAccount.Failure> {
                    account.listLibrary(account.profile!!, LibraryKind.FOOD)
                }.reason)
            }
            assertTrue(account.expired)
            assertEquals(1, calls)
        }
        for (logout in listOf(true, false)) {
            val started = CompletableDeferred<Unit>()
            val reply = CompletableDeferred<SomaHttpResponse>()
            val account = signedIn { started.complete(Unit); reply.await() }
            val initial = checkNotNull(account.profile)
            val flight = launch {
                assertFailsWith<TeronAccount.Failure> { account.listLibrary(initial, LibraryKind.FOOD) }
            }
            started.await()
            if (logout) account.logout(false) else account.login("test-user", "test-only")
            reply.complete(page(entry()))
            flight.join()
            assertNotSame(initial, account.profile)
            assertFailsWith<TeronAccount.Failure> { account.listLibrary(initial, LibraryKind.FOOD) }
            if (logout) assertNull(account.activeAccountId) else assertEquals(owner, account.activeAccountId)
        }
    }

    @Test fun cancellationIsNotPresentedAsFailureAndTransientErrorsRemainRetryable() = runTest {
        var attempt = 0
        val account = signedIn {
            when (++attempt) {
                1 -> throw CancellationException()
                2 -> SomaHttpResponse(503, """{"error":"unavailable"}""")
                else -> page(entry())
            }
        }
        val profile = checkNotNull(account.profile)
        assertFailsWith<CancellationException> { account.listLibrary(profile, LibraryKind.FOOD) }
        assertFailsWith<TeronAccount.Failure> { account.listLibrary(profile, LibraryKind.FOOD) }
        assertSame(profile, account.profile)
        assertEquals("콩", account.listLibrary(profile, LibraryKind.FOOD).single().title)
    }

    @Test fun navigationIgnoresDoubleTapsOldPagesOrNonAdvancingResults() {
        val pages = AccountPages()
        val start = pages.request
        pages.previous(start)
        pages.next(start, null, null)
        pages.next(start, 9, first)
        pages.next(start, 11, first)
        assertSame(start, pages.request)
        pages.next(start, 10, first)
        val second = pages.request
        assertEquals(2, second.number)
        pages.next(start, 10, last)
        pages.retry(start)
        pages.previous(start)
        pages.next(second, 10, first)
        assertSame(second, pages.request)
        pages.retry(second)
        val retry = pages.request
        assertNotSame(second, retry)
        assertEquals(first, retry.after)
        pages.next(retry, 10, last)
        val third = pages.request
        assertEquals(3, third.number)
        pages.previous(third)
        pages.previous(third)
        assertEquals(first, pages.request.after)
        pages.previous(pages.request)
        assertNull(pages.request.after)
    }
}
