package com.rcodehub.creditkeepalive

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.encodeToString

/** Everything kept on the phone, in the app's private storage: the pairing, the last card list and uses not sent yet. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    private inline fun <reified T> read(key: String): T? =
        prefs.getString(key, null)?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }

    // commit, not apply: a use marked just before the phone kills the app must already be on disk
    private inline fun <reified T> write(key: String, value: T?) = prefs.edit(commit = true) {
        if (value == null) remove(key) else putString(key, json.encodeToString(value))
    }

    var pairing: Pairing?
        get() = read("pairing")
        set(v) = write("pairing", v)

    var saved: SyncReply?
        get() = read("saved")
        set(v) = write("saved", v)

    var catalog: Catalog?
        get() = read("catalog")
        set(v) = write("catalog", v)

    var syncedAt: Long
        get() = prefs.getLong("synced_at", 0)
        set(v) = prefs.edit { putLong("synced_at", v) }

    /** The newest version a notification was already shown for, so each update is announced once. */
    var announced: Int
        get() = prefs.getInt("announced", 0)
        set(v) = prefs.edit { putInt("announced", v) }

    @Synchronized fun pending(): List<PendingUse> = read("pending") ?: emptyList()
    @Synchronized fun addPending(use: PendingUse) = write("pending", pending() + use)
    @Synchronized fun removePending(requestId: String) = write("pending", pending().filter { it.requestId != requestId })

    fun clear() = prefs.edit(commit = true) { clear() }
}
