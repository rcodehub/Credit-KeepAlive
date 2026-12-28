package com.rcodehub.creditkeepalive

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Unknown fields are ignored, so an older app keeps working when the server adds something. */
val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; encodeDefaults = true }

@Serializable
data class Card(
    val id: Int,
    val nickname: String,
    val issuer: String = "",
    val owner: String = "",
    val last4: String = "",
    val theme: String = "graphite",
    @SerialName("interval_days") val intervalDays: Int = 45,
    @SerialName("last_used") val lastUsed: String? = null,
    val notes: String = "",
    val active: Boolean = true,
    @SerialName("exact_day") val exactDay: Boolean = false,
    @SerialName("auto_charge") val autoCharge: Boolean = false,
    @SerialName("next_due") val nextDue: String = "",
    val days: Int = 0,
    /** ok, soon, due, overdue, paused or auto */
    val status: String = "ok",
    val label: String = "",
    val pct: Int = 0,
    val image: String? = null,
    @SerialName("generic_image") val genericImage: Boolean = false,
    /** Set on this phone only: a use is saved here and still has to reach the server. */
    val waiting: Boolean = false,
) {
    val isDue get() = active && !autoCharge && days <= 0 && !waiting
    val title get() = listOf(issuer, nickname).filter { it.isNotBlank() }.joinToString(" ")
}

/** What the add and edit form sends. */
@Serializable
data class CardInput(
    val nickname: String,
    val issuer: String,
    val owner: String,
    val last4: String,
    val theme: String,
    @SerialName("interval_days") val intervalDays: Int,
    @SerialName("last_used") val lastUsed: String?,
    val notes: String,
    val active: Boolean,
    @SerialName("exact_day") val exactDay: Boolean,
    @SerialName("auto_charge") val autoCharge: Boolean,
)

@Serializable data class CardReply(val card: Card)

@Serializable
data class Notice(
    val id: Int,
    /** use, check or test */
    val kind: String,
    @SerialName("card_id") val cardId: Int? = null,
    val title: String,
    val text: String,
)

/** The app version the server carries. */
@Serializable
data class AppRelease(val code: Int, val version: String, val url: String = "") {
    val isNewer get() = code > BuildConfig.VERSION_CODE

    /** Where the browser downloads it. The app doesn't install it itself: that needs a permission Play Protect
     *  treats as a sign of malware. Only this project's own GitHub page is ever opened. */
    val download get() = url.takeIf { it.startsWith("$PROJECT/") } ?: "$PROJECT/releases/latest/download/Credit-KeepAlive.apk"

    companion object { const val PROJECT = "https://github.com/rcodehub/credit-keepalive" }
}

@Serializable
data class NoticesReply(
    val notices: List<Notice> = emptyList(),
    val due: List<Int> = emptyList(),
    val addresses: List<String> = emptyList(),
    val android: AppRelease? = null,
)

@Serializable data class DeviceInfo(val name: String = "", val remind: String = "*")

@Serializable
data class SyncReply(
    val cards: List<Card> = emptyList(),
    val notices: List<Notice> = emptyList(),
    val due: List<Int> = emptyList(),
    val people: List<String> = emptyList(),
    val today: String = "",
    @SerialName("default_interval") val defaultInterval: Int = 45,
    val addresses: List<String> = emptyList(),
    val version: String = "",
    val device: DeviceInfo = DeviceInfo(),
    val android: AppRelease? = null,
)

@Serializable data class CardType(val issuer: String, val name: String)

@Serializable
data class Catalog(
    val issuers: List<String> = emptyList(),
    @SerialName("card_types") val cardTypes: List<CardType> = emptyList(),
)

@Serializable
data class HistoryEntry(
    val id: Int,
    @SerialName("card_id") val cardId: Int,
    @SerialName("used_on") val usedOn: String,
    val source: String = "",
    val nickname: String = "",
    val issuer: String = "",
    val owner: String = "",
)

@Serializable data class HistoryReply(val entries: List<HistoryEntry> = emptyList())

@Serializable
data class PairReply(@SerialName("device_id") val deviceId: Int, val key: String, val addresses: List<String> = emptyList())

@Serializable data class Hello(val app: String = "", val paired: Boolean = false, val proof: String? = null)

/** This phone's link to the server. */
@Serializable
data class Pairing(
    val deviceId: Int,
    val key: String,
    /** Set on the web and refreshed at every check. */
    val addresses: List<String>,
    /** Typed on this phone. Kept apart, so a refresh with an out-of-date list from the server can't remove it. */
    val typed: String? = null,
) {
    val all get() = (addresses + listOfNotNull(typed)).distinct()
}

/** A use marked on this phone that the server hasn't confirmed yet. */
@Serializable
data class PendingUse(
    @SerialName("card_id") val cardId: Int,
    @SerialName("used_on") val usedOn: String,
    @SerialName("request_id") val requestId: String,
    /** For a date picked by hand: the last use shown at the time ("" for never). It may then be set to an earlier day. */
    val replaces: String? = null,
) {
    /** The card's last use once this one is counted. The server decides the same way (api_used in app.py). */
    fun applyTo(lastUsed: String?): String = if (replaces == (lastUsed ?: "")) usedOn else maxOf(usedOn, lastUsed ?: "")
}
