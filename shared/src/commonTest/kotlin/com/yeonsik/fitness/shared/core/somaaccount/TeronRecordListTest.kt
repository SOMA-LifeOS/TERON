package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import kotlin.test.*

class TeronRecordListTest {
    private val user = "4ddf1a03-5114-4cd2-a39a-47c890acf0af"
    private val installation = "d8022a34-59b8-407b-a93a-aca782252687"
    private val token = "a".repeat(64)
    private val first = "00000000-0000-4000-8000-000000000001"
    private val second = "00000000-0000-4000-8000-000000000002"

    private suspend fun authenticated(list: suspend (JsonObject) -> String): TeronAccount {
        val client = TeronAccount(object : SomaHttpTransport {
            override suspend fun send(method: String, path: String, bearer: String?, jsonBody: String?): SomaHttpResponse {
                if (path.endsWith("/sessions")) return SomaHttpResponse(200,
                    """{"account":"$user","expires":"2099-01-01T00:00:00Z","token":"$token","emailVerified":false}""")
                assertEquals("POST", method)
                assertEquals("/functions/v1/soma-teron/v1/records/list", path)
                assertEquals(token, bearer)
                val body = Json.parseToJsonElement(checkNotNull(jsonBody)).jsonObject
                assertEquals(installation, body["installation"]?.jsonPrimitive?.content)
                assertEquals(10, body["limit"]?.jsonPrimitive?.int)
                assertEquals(true, body["summary"]?.jsonPrimitive?.boolean)
                return SomaHttpResponse(200, list(body))
            }
        }, installation)
        client.login("sample", "synthetic-only")
        return client
    }

    private fun row(kind: String, data: String, id: String = first) =
        """{"kind":"$kind","day":"2026-11-20","updated":"2026-11-21T14:33:00Z","id":"$id","snapshot":{"record":{$data}}}"""
    private fun page(vararg rows: String) = """{"account":"$user","records":[${rows.joinToString(",")}]}"""

    @Test fun requestsOnlySummariesAndProjectsTypedRows() = runTest {
        val client = authenticated { body ->
            val kind = body.getValue("kind").jsonPrimitive.content
            val after = body["after"]?.jsonPrimitive?.content
            when (kind) {
                "meal" -> if (after == null) {
                    assertEquals(setOf("installation", "limit", "summary", "kind"), body.keys)
                    page(row(kind, """"menu":"잡곡밥","calories":null,"notes":"hidden""""))
                } else {
                    assertEquals(first, after)
                    page(row(kind, """"menu":"두유","calories":135""", second))
                }
                "workout" -> page(row(kind, """"exercise_name":"걷기","duration_seconds":1500"""))
                "weight" -> page(row(kind, """"weight_kg":72.5"""))
                else -> fail("unexpected kind")
            }
        }
        val profile = checkNotNull(client.profile)
        val meal = client.listRecords(profile, RecordKind.MEAL).single()
        assertEquals("잡곡밥", meal.summary)
        assertEquals("2026-11-20", meal.day.toString())
        assertEquals("두유 · 135 kcal", client.listRecords(profile, RecordKind.MEAL, meal.id).single().summary)
        assertEquals("걷기 · 25분", client.listRecords(profile, RecordKind.WORKOUT).single().summary)
        assertEquals("72.5 kg", client.listRecords(profile, RecordKind.WEIGHT).single().summary)
    }

    @Test fun refusesForeignOwnersOrInvalidPages() = runTest {
        val valid = row("workout", "")
        for (body in listOf(page(row("meal", "")), page(valid, valid), page(valid.replace("2026-11-20", "2026-11-40")),
            page(valid.replace(first, "not-an-id")), page(valid.replace("record", "secret")), page(*Array(11) { valid }))) {
            val client = authenticated { body }
            assertFails { client.listRecords(client.profile!!, RecordKind.WORKOUT) }
        }
        val client = authenticated { page(valid) }
        assertFails { client.listRecords(client.profile!!, RecordKind.WORKOUT, first) }
        assertFails { client.listRecords(client.profile!!, RecordKind.WORKOUT, "arbitrary-cursor") }
        val foreign = authenticated { page(valid).replace(user, installation) }
        assertFailsWith<TeronAccount.Failure> { foreign.listRecords(foreign.profile!!, RecordKind.WORKOUT) }
        assertTrue(foreign.expired)
    }

    @Test fun latePageCannotAppearAfterASecondLogin() = runTest {
        val reply = CompletableDeferred<String>()
        val client = authenticated { reply.await() }
        val initial = checkNotNull(client.profile)
        val request = launch {
            assertFailsWith<TeronAccount.Failure> { client.listRecords(initial, RecordKind.WORKOUT) }
        }
        testScheduler.runCurrent()
        client.login("sample", "synthetic-only")
        reply.complete(page())
        request.join()
        assertNotSame(initial, client.profile)
        assertFalse(client.expired)
        assertFailsWith<TeronAccount.Failure> { client.listRecords(initial, RecordKind.WORKOUT) }
    }
}
