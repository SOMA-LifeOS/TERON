package com.yeonsik.fitness.shared.core.somaaccount

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant

/** The installation ID is local. The session proof lives only in this process. */
class TeronAccount(private val transport: SomaHttpTransport, private val installation: String) {
    data class Profile(val login: String, val email: String?, val verified: Boolean, val expiry: Instant)
    data class Ticket(val id: String, val until: Instant)
    class Failure(val reason: String) : Exception(reason)

    var profile: Profile? = null
        private set
    private var owner: String? = null
    val activeAccountId: String? get() = owner.takeIf { profile != null && !expired }
    private var proof: String? = null
    val expired get() = profile != null && (proof == null || profile!!.expiry <= Clock.System.now())

    private suspend fun post(route: String, signed: Boolean = false, body: JsonObjectBuilder.() -> Unit = {}): JsonObject {
        if (signed && (proof == null || expired)) throw Failure("expired")
        val payload = buildJsonObject {
            put("installation", installation)
            body()
        }
        val response = try {
            transport.send("POST", "/functions/v1/soma-teron/v1/$route", if (signed) proof else null, payload.toString())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            throw Failure("unavailable")
        }
        val json = runCatching { Json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            ?: throw Failure("unavailable")
        if (response.status != 200) {
            val code = json["error"]?.jsonPrimitive?.contentOrNull ?: "unavailable"
            if (signed && code == "expired") proof = null
            throw Failure(code)
        }
        if (signed && route != "me/email/request" && json["account"]?.jsonPrimitive?.content != owner) {
            proof = null
            throw Failure("expired")
        }
        return json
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
            profile = checkNotNull(profile).copy(email = email, verified = true)
        } else accept(email, reply)
    }

    private fun accept(name: String, reply: JsonObject) {
        val token = reply.getValue("token").jsonPrimitive.content
        val expiry = Instant.parse(reply.getValue("expires").jsonPrimitive.content)
        require(secret.matches(token) && expiry > Clock.System.now())
        require(uuid.matches(reply.getValue("account").jsonPrimitive.content))
        owner = reply.getValue("account").jsonPrimitive.content
        profile = Profile(name, reply["email"]?.jsonPrimitive?.contentOrNull,
            reply.getValue("emailVerified").jsonPrimitive.boolean, expiry)
        proof = token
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

    suspend fun checkSession() {
        post("me", true)
    }

    suspend fun logout(all: Boolean) {
        try {
            post(if (all) "sessions/revoke-all" else "sessions/end", true)
        } finally {
            owner = null
            profile = null
            proof = null
        }
    }

    private companion object {
        val secret = Regex("[a-f0-9]{64}")
        val uuid = Regex("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}")
    }
}
