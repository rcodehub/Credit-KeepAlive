package com.rcodehub.creditkeepalive

import android.app.Application
import android.content.Context
import java.io.File
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

class App : Application() {
    val repo by lazy { Repo(this) }

    override fun onCreate() {
        super.onCreate()
        Reminders.createChannels(this)
        if (repo.store.pairing != null) CheckWorker.schedule(this)
        if (repo.update == null) { // this version is the newest, so the file it was installed from isn't needed
            repo.updates.deleteRecursively()
            Reminders.cancelUpdate(this)
        }
    }
}

val Context.repo get() = (applicationContext as App).repo

/** The one place that reads and changes cards, shared by the screens, the notification button and the background check. */
class Repo(private val context: Context) {
    val store = Store(context)
    val api = Api(store)

    /** A newer version of this app that the server carries, or null. */
    val update: AppRelease? get() = store.saved?.android?.takeIf { it.isNewer }
    val updates get() = File(context.cacheDir, "updates")

    /** Downloads the update, checks it and returns the file. A finished download is used again. */
    fun downloadUpdate(): File {
        val release = update ?: throw Refused(0, "You already have the newest version.")
        val file = File(updates, "Credit-KeepAlive-${release.code}.apk")
        fun matches(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } == release.sha256
        if (file.exists() && matches(file.readBytes())) return file
        val bytes = api.app()
        if (!matches(bytes)) throw Refused(0, "The download was incomplete or the server was just updated. Refresh and try again.")
        updates.deleteRecursively(); updates.mkdirs()
        file.writeBytes(bytes)
        return file
    }

    private fun announce(release: AppRelease?) {
        if (release == null || !release.isNewer || release.code <= store.announced || !Reminders.allowed(context)) return
        Reminders.showUpdate(context, release)
        store.announced = release.code
    }

    /** Saved cards, with uses still waiting to be sent already applied. */
    fun cards(): List<Card> {
        val waiting = store.pending().groupBy { it.cardId }
        return store.saved?.cards.orEmpty().map { card ->
            val uses = waiting[card.id] ?: return@map card
            card.copy(lastUsed = uses.fold(card.lastUsed) { last, use -> use.applyTo(last) }, waiting = true)
        }
    }

    /** Saved on the phone first, so it is never lost if there is no connection. [picked]: the user chose the day. */
    fun markUsed(cardId: Int, day: LocalDate = LocalDate.now(), picked: Boolean = false) {
        val shown = if (picked) cards().firstOrNull { it.id == cardId }?.lastUsed ?: "" else null
        store.addPending(PendingUse(cardId, day.toString(), UUID.randomUUID().toString(), shown))
        Reminders.cancel(context, cardId)
    }

    /** Sends waiting uses. The server ignores a repeat, so a lost reply does no harm. */
    @Synchronized
    fun sendPending() {
        for (use in store.pending()) {
            try {
                val card = api.used(use)
                // Saved before the waiting use is dropped, so the old date never shows again in between.
                store.saved = store.saved?.let { s -> s.copy(cards = s.cards.map { if (it.id == card.id) card else it }) }
            } catch (e: Refused) {
                // The card was deleted, or the date is refused: trying again would never work.
                if (e.status != 404 && e.status != 400) throw e
            }
            store.removePending(use.requestId)
        }
    }

    fun refresh() {
        sendPending()
        val reply = api.sync()
        store.saved = reply
        reply.android?.let { store.announced = maxOf(store.announced, it.code) } // the app is open and shows it on screen
        store.syncedAt = System.currentTimeMillis()
        saveAddresses(reply.addresses)
        showReminders(reply.notices, reply.due)
    }

    /** The background check: send waiting uses, then show any reminders. */
    fun check() {
        sendPending()
        val reply = api.notices()
        saveAddresses(reply.addresses)
        showReminders(reply.notices, reply.due)
        store.saved = store.saved?.copy(android = reply.android)
        announce(reply.android)
    }

    private fun showReminders(notices: List<Notice>, due: List<Int>) {
        Reminders.cancelExcept(context, due.toSet())
        // Without permission nothing would show, so leave the reminders waiting on the server.
        if (notices.isEmpty() || !Reminders.allowed(context)) return
        val waiting = store.pending().map { it.cardId }.toSet()
        notices.filter { it.kind != "use" || it.cardId !in waiting }.forEach { Reminders.show(context, it) }
        api.ack(notices.map { it.id })
    }

    private fun saveAddresses(addresses: List<String>) {
        val pairing = store.pairing ?: return
        if (addresses.isNotEmpty() && addresses != pairing.addresses) store.pairing = pairing.copy(addresses = addresses)
    }

    fun unpair() {
        try { api.unpair() } catch (_: NotPaired) { }
        forget()
    }

    /** Clears this phone only. The server drops an unused phone's reminders back to ntfy by itself. */
    fun forget() {
        CheckWorker.stop(context)
        Reminders.cancelAll(context)
        api.forgetAddress()
        store.clear()
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
    }
}
