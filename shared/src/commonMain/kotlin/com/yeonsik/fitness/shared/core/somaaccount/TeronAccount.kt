package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant

internal class AccountSummary(val profile: TeronAccount.Profile, private val revoked: Boolean) {
    fun expiredAt(now: Instant) = revoked || profile.expiry <= now
}

/** The installation ID is local. The session proof lives only in this process. */
class TeronAccount(private val transport: SomaHttpTransport, private val installation: String) {
    data class Profile(val login: String, val email: String?, val verified: Boolean, val expiry: Instant)
    data class Ticket(val id: String, val until: Instant)
    class Failure(val reason: String) : Exception(reason)

    // A new login must always replace the previous instance, even with identical profile fields.
    private class Session(val owner: String, val profile: Profile, val proof: String?) {
        val summary = AccountSummary(profile, proof == null)
    }
    private val session = MutableStateFlow<Session?>(null)
    val profile: Profile? get() = session.value?.profile
    val activeAccountId: String? get() = session.value?.takeUnless { it.summary.expiredAt(Clock.System.now()) }?.owner
    val expired get() = currentSummary?.expiredAt(Clock.System.now()) == true

    // Settings observes only display data, never the proof or the record owner.
    internal val settings = session.map { it?.summary }
    internal val currentSummary get() = session.value?.summary

    private suspend fun post(
        route: String,
        signed: Boolean = false,
        expected: Profile? = null,
        body: JsonObjectBuilder.() -> Unit = {}
    ): JsonObject {
        val initial = session.value
        if (expected != null && initial?.profile !== expected) throw Failure("expired")
        if (signed && initial?.summary?.expiredAt(Clock.System.now()) != false) throw Failure("expired")
        val payload = buildJsonObject {
            put("installation", installation)
            body()
        }
        val response = try {
            transport.send("POST", "/functions/v1/soma-teron/v1/$route", if (signed) initial?.proof else null, payload.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw Failure("unavailable")
        }
        if (signed && initial !== session.value) throw Failure("expired")
        val json = runCatching { Json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            ?: throw Failure("unavailable")
        if (response.status != 200) {
            val code = json["error"]?.jsonPrimitive?.contentOrNull ?: "unavailable"
            if (signed && code == "expired") revoke(initial)
            throw Failure(code)
        }
        if (signed && route != "me/email/request" && json["account"]?.jsonPrimitive?.content != initial?.owner) {
            revoke(initial)
            throw Failure("expired")
        }
        return json
    }

    private fun revoke(initial: Session?) {
        if (initial != null) session.compareAndSet(initial, Session(initial.owner, initial.profile, null))
    }

    suspend fun methods(): Set<String> {
        val result = post("accounts/options")
        return setOf("email", "invite").filterTo(mutableSetOf()) { result[it]?.jsonPrimitive?.booleanOrNull == true }
    }

    suspend fun request(email: String, link: Boolean): Ticket {
        val reply = post(if (link) "me/email/request" else "accounts/request", link) { put("email", email) }
        val id = reply.getValue("challenge").jsonPrimitive.content
        val ttl = reply.getValue("expiresIn").jsonPrimitive.int
        require(ttl in 1..600 && secret.matches(id))
        return Ticket(id, Instant.fromEpochSeconds(Clock.System.now().epochSeconds + ttl))
    }

    suspend fun login(name: String, password: String) {
        accept(name, post("sessions") {
            put(if ('@' in name) "email" else "login", name)
            put("password", password)
        })
    }

    suspend fun invite(name: String, password: String, invite: String, email: String) {
        accept(name, post("accounts/invite") {
            put("login", name)
            put("password", password)
            put("invite", invite)
            put("email", email.ifEmpty { null })
        })
    }

    suspend fun confirm(email: String, ticket: Ticket, code: String, password: String?) {
        val link = password == null
        val reply = post(if (link) "me/email/confirm" else "accounts", link) {
            put("email", email)
            put("challenge", ticket.id)
            put("code", code)
            if (password != null) put("password", password)
        }
        if (link) {
            require(reply["emailVerified"]?.jsonPrimitive?.boolean == true && reply["email"]?.jsonPrimitive?.content == email)
            val current = checkNotNull(session.value)
            session.value = Session(current.owner, current.profile.copy(email = email, verified = true), current.proof)
        } else accept(email, reply)
    }

    private fun accept(name: String, reply: JsonObject) {
        val token = reply.getValue("token").jsonPrimitive.content
        val expiry = Instant.parse(reply.getValue("expires").jsonPrimitive.content)
        require(secret.matches(token) && expiry > Clock.System.now())
        require(uuid.matches(reply.getValue("account").jsonPrimitive.content))
        val profile = Profile(name, reply["email"]?.jsonPrimitive?.contentOrNull,
            reply.getValue("emailVerified").jsonPrimitive.boolean, expiry)
        session.value = Session(reply.getValue("account").jsonPrimitive.content, profile, token)
    }

    suspend fun saveRecords(expected: Profile, records: List<JsonObject>) {
        if (profile !== expected || expired) throw Failure("expired")
        require(records.size in 1..50)
        val result = post("records/save", true) {
            put("consent", "android-records-v1")
            put("records", JsonArray(records))
        }
        if (profile !== expected || result["saved"]?.jsonPrimitive?.intOrNull != records.size)
            throw Failure("unavailable")
    }

    internal suspend fun listRecords(expected: Profile, kind: RecordKind, after: String? = null): List<RecordLine> =
        listPage(expected, "records/list", kind.wire, after, kind::line)

    internal suspend fun listLibrary(expected: Profile, kind: LibraryKind, after: String? = null): List<LibraryLine> =
        listPage(expected, "library/list", kind.wire, after, kind::line)

    private suspend fun <T> listPage(
        expected: Profile, route: String, kind: String, after: String?, project: (String, JsonObject) -> T
    ): List<T> {
        require(after == null || uuid.matches(after))
        val result = post(route, signed = true, expected = expected) {
            put("kind", kind)
            put("limit", RECORD_PAGE_SIZE)
            if (route == "records/list") put("summary", true)
            if (after != null) put("after", after)
        }
        if (profile !== expected || expired) throw Failure("expired")
        val rows = result.getValue("records").jsonArray
        require(rows.size <= RECORD_PAGE_SIZE)
        var cursor = after.orEmpty()
        return rows.map { element ->
            val row = element.jsonObject
            val id = row.getValue("id").jsonPrimitive.content
            require(uuid.matches(id) && id > cursor)
            cursor = id
            project(id, row)
        }
    }

    suspend fun checkSession() {
        post("me", true)
    }

    suspend fun logout(all: Boolean) {
        val initial = session.value
        try {
            post(if (all) "sessions/revoke-all" else "sessions/end", true)
        } finally {
            // A failed revocation may have invalidated this session while keeping its profile.
            val current = session.value
            if (current?.profile === initial?.profile) session.compareAndSet(current, null)
        }
    }

    private companion object {
        val secret = Regex("[a-f0-9]{64}")
        val uuid = Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    }
}
