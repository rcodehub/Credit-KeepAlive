package com.rcodehub.creditkeepalive

import kotlinx.serialization.encodeToString
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The server can't be reached right now. */
class Offline(message: String) : IOException(message)

/** The server no longer knows this phone. */
class NotPaired : IOException("This phone was removed from Credit-KeepAlive. Pair it again.")

/** The server answered and said no. [message] is meant to be shown. */
class Refused(val status: Int, message: String) : IOException(message)

/** Talks to the container. Every call blocks, so call it off the main thread. */
class Api(private val store: Store) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).callTimeout(40, TimeUnit.SECONDS)
        .followRedirects(false) // a redirect is a proxy's login page, never this app
        .build()
    // Away from home the home address never answers, so give up on it quickly.
    private val probe = client.newBuilder().connectTimeout(2500, TimeUnit.MILLISECONDS)
        .readTimeout(8, TimeUnit.SECONDS).callTimeout(10, TimeUnit.SECONDS).build()

    // The app itself is several megabytes, which can take minutes on a slow connection.
    private val download = client.newBuilder().readTimeout(60, TimeUnit.SECONDS).callTimeout(15, TimeUnit.MINUTES).build()

    @Volatile private var chosen: Pair<String, Long>? = null

    /** The address that last worked, for the Settings screen. */
    @Volatile var connectedTo: String? = null
        private set

    fun forgetAddress() { chosen = null }

    private enum class Answer { OURS, REMOVED, OTHER, NONE }

    /** Whether this phone's own server answers at [address]. The key itself is never sent here.
     *  On another network, 192.168.1.50 is someone else's device, so an address counts only once it proves itself. */
    private fun ask(pairing: Pairing, address: String): Answer {
        val nonce = randomText()
        val hello = try {
            val request = Request.Builder().url("$address/api/v1/hello?device=${pairing.deviceId}&nonce=$nonce").build()
            probe.newCall(request).execute().use { r ->
                if (r.code != 200) return Answer.OTHER
                json.decodeFromString<Hello>(r.body.string())
            }
        } catch (_: IOException) { return Answer.NONE } catch (_: IllegalArgumentException) { return Answer.OTHER }
        if (hello.app != "credit-keepalive") return Answer.OTHER
        if (!hello.paired) return Answer.REMOVED
        val expected = proof(pairing.key, nonce).toByteArray()
        return if (hello.proof != null && MessageDigest.isEqual(expected, hello.proof.toByteArray())) Answer.OURS else Answer.OTHER
    }

    private fun use(address: String) { chosen = address to System.currentTimeMillis(); connectedTo = address }

    /** The first known address where this phone's server answers. */
    private fun base(pairing: Pairing): String {
        chosen?.let { (address, at) -> if (System.currentTimeMillis() - at < 60_000) return address }
        var removed = false
        for (address in pairing.all.filter(::allowedAddress)) when (ask(pairing, address)) {
            Answer.OURS -> { use(address); return address }
            Answer.REMOVED -> removed = true
            else -> {}
        }
        connectedTo = null
        if (removed) throw NotPaired()
        throw Offline("Can't reach Credit-KeepAlive.")
    }

    /** Adds an address typed on this phone, but only if this phone's own server answers there. */
    fun useAddress(text: String) {
        val pairing = store.pairing ?: throw NotPaired()
        val address = PairLink.typed(text, "").addresses.firstOrNull()
        if (address == null || !allowedAddress(address))
            throw Refused(0, "Use an https address, or a home address such as 192.168.1.50:8686.")
        when (ask(pairing, address)) {
            Answer.OURS -> {
                store.pairing = pairing.copy(typed = address.takeIf { it !in pairing.addresses })
                use(address)
            }
            Answer.NONE -> throw Offline("Nothing answered at $address. Check the address and that this phone is online.")
            Answer.REMOVED -> throw Refused(0, "That server doesn't know this phone. Pair it again from the Phones page.")
            Answer.OTHER -> throw Refused(0, "Something answered at $address, but it isn't your Credit-KeepAlive. A login page in front can cause this.")
        }
    }

    private fun raw(method: String, path: String, body: String? = null, via: OkHttpClient = client): ByteArray {
        val pairing = store.pairing ?: throw NotPaired()
        val request = Request.Builder().url(base(pairing) + "/api/v1/" + path)
            .header("Authorization", "Bearer ${pairing.key}")
            .method(method, if (method == "GET") null else (body ?: "{}").toRequestBody(JSON_TYPE)).build()
        return send(request, via)
    }

    private fun send(request: Request, via: OkHttpClient = client): ByteArray {
        try {
            via.newCall(request).execute().use { r ->
                val bytes = r.body.bytes()
                if (r.isSuccessful) return bytes
                val message = runCatching { json.decodeFromString<Map<String, String>>(bytes.decodeToString())["error"] }.getOrNull()
                if (r.code == 401 && message != null) throw NotPaired()
                if (message == null) {
                    chosen = null
                    throw Offline("The server answered with an error (${r.code}).")
                }
                throw Refused(r.code, message)
            }
        } catch (e: IOException) {
            if (e is Offline || e is NotPaired || e is Refused) throw e
            chosen = null
            throw Offline("Lost the connection to Credit-KeepAlive.")
        }
    }

    private inline fun <reified T> call(method: String, path: String, body: String? = null): T = parse(raw(method, path, body))

    private inline fun <reified T> parse(bytes: ByteArray): T = try {
        json.decodeFromString<T>(bytes.decodeToString())
    } catch (_: IllegalArgumentException) {
        throw Offline("The server's answer wasn't understood. Update the app and the container.")
    }

    fun pair(link: PairLink, deviceName: String): Pairing {
        val usable = link.addresses.filter(::allowedAddress)
        if (usable.isEmpty()) throw Refused(0, "Use an https address, or a home address such as http://192.168.1.50:8686.")
        val body = json.encodeToString(mapOf("code" to link.code, "name" to deviceName))
        var last: IOException = Offline("Can't reach Credit-KeepAlive.")
        for (address in usable) {
            try {
                val reply = parse<PairReply>(send(Request.Builder().url("$address/api/v1/pair").post(body.toRequestBody(JSON_TYPE)).build()))
                chosen = null
                return Pairing(reply.deviceId, reply.key, reply.addresses.ifEmpty { listOf(address) }).also { store.pairing = it }
            } catch (e: Offline) { last = e }
        }
        throw last
    }

    fun sync(): SyncReply = call("GET", "sync")
    fun notices(): NoticesReply = call("GET", "notices")
    fun ack(ids: List<Int>) { raw("POST", "notices/ack", json.encodeToString(mapOf("ids" to ids))) }
    fun catalog(): Catalog = call("GET", "catalog")
    fun add(card: CardInput): Card = call<CardReply>("POST", "cards", json.encodeToString(card)).card
    fun edit(id: Int, card: CardInput): Card = call<CardReply>("PUT", "cards/$id", json.encodeToString(card)).card
    fun delete(id: Int) { raw("DELETE", "cards/$id") }
    fun used(use: PendingUse): Card = call<CardReply>("POST", "cards/${use.cardId}/used", json.encodeToString(use)).card
    fun history(cardId: Int?): List<HistoryEntry> = call<HistoryReply>("GET", "history" + (cardId?.let { "?card=$it" } ?: "")).entries
    fun undo(entryId: Int) { raw("DELETE", "history/$entryId") }
    fun remind(who: String) { raw("PUT", "device", json.encodeToString(mapOf("remind" to who))) }
    fun test() { raw("POST", "device/test") }
    fun unpair() { raw("DELETE", "device") }
    fun app(): ByteArray = raw("GET", "app.apk", via = download)
    fun image(file: String): ByteArray = raw("GET", "images/$file")

    companion object {
        private val JSON_TYPE = "application/json".toMediaType()

        fun randomText(): String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

        /** Must match api_hello in app.py: HMAC-SHA256 of the nonce, keyed with the hex SHA-256 of the phone's key. */
        fun proof(key: String, nonce: String): String {
            val hash = hex(MessageDigest.getInstance("SHA-256").digest(key.toByteArray()))
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(hash.toByteArray(), "HmacSHA256")) }
            return hex(mac.doFinal(nonce.toByteArray()))
        }

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        /** https anywhere, but plain http only on a home network. */
        fun allowedAddress(address: String): Boolean {
            val url = address.toHttpUrlOrNull() ?: return false
            return url.isHttps || isPrivateHost(url.host)
        }

        fun isPrivateHost(host: String): Boolean {
            val parts = host.split(".").map { it.toIntOrNull() }
            if (parts.size == 4 && parts.all { it != null && it in 0..255 }) {
                val (a, b) = parts.map { it!! }
                return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127)
            }
            if (":" in host) return host == "::1" || host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")
            return "." !in host || listOf(".local", ".lan", ".home", ".internal", ".home.arpa").any(host::endsWith)
        }
    }
}

/** What the pairing square holds, or what was typed instead. */
data class PairLink(val code: String, val addresses: List<String>) {
    companion object {
        fun parse(text: String): PairLink? {
            if (!text.startsWith("creditkeepalive://pair?")) return null
            val url = ("https://pair/?" + text.substringAfter("?")).toHttpUrlOrNull() ?: return null
            val code = url.queryParameter("code") ?: return null
            val addresses = url.queryParameterValues("a").filterNotNull()
            return if (addresses.isEmpty()) null else PairLink(code, addresses)
        }

        /** "192.168.1.50:8686" becomes "http://192.168.1.50:8686"; a public name gets https. */
        fun typed(address: String, code: String): PairLink {
            val text = address.trim().trimEnd('/')
            val full = when {
                "://" in text -> text
                Api.isPrivateHost(text.substringBefore("/").substringBefore(":")) -> "http://$text"
                else -> "https://$text"
            }
            val url = full.toHttpUrlOrNull()
            return PairLink(code, listOfNotNull(url?.let { full.substringBefore("://") + "://" + full.substringAfter("://").substringBefore("/") }))
        }
    }
}
