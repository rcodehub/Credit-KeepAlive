package com.rcodehub.creditkeepalive

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.time.LocalDate

data class UiState(
    val paired: Boolean = false,
    val cards: List<Card> = emptyList(),
    val people: List<String> = emptyList(),
    val catalog: Catalog = Catalog(),
    val history: List<HistoryEntry>? = null,
    val remind: String = "*",
    val defaultInterval: Int = 45,
    val syncedAt: Long = 0,
    val connectedTo: String? = null,
    val serverVersion: String = "",
    /** A refresh is running. */
    val refreshing: Boolean = false,
    /** Something the user asked for is being sent. */
    val busy: Boolean = false,
    /** Why the shown cards may be old, or null when the last refresh worked. */
    val problem: String? = null,
    val removed: Boolean = false,
    /** A newer version of this app, or null. */
    val update: AppRelease? = null,
    val downloading: Boolean = false,
    /** A checked download, ready for Android's installer. */
    val install: File? = null,
    /** Shown once at the bottom of the screen. */
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val repo = app.repo
    private val io: CoroutineDispatcher = Dispatchers.IO
    private val _state = MutableStateFlow(fromStore(UiState()))
    val state = _state.asStateFlow()

    private fun fromStore(s: UiState): UiState {
        val saved = repo.store.saved
        return s.copy(
            paired = repo.store.pairing != null, cards = repo.cards(), people = saved?.people.orEmpty(),
            catalog = repo.store.catalog ?: s.catalog, remind = saved?.device?.remind ?: "*",
            defaultInterval = saved?.defaultInterval ?: 45, syncedAt = repo.store.syncedAt,
            connectedTo = repo.api.connectedTo, serverVersion = saved?.version.orEmpty(),
            update = repo.update,
        )
    }

    fun say(text: String?) = _state.update { it.copy(message = text) }

    fun refresh() {
        if (repo.store.pairing == null || _state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            val error = attempt { repo.refresh() }
            _state.update { fromStore(it).copy(refreshing = false, problem = error?.message, removed = error is NotPaired) }
        }
    }

    fun checkForUpdate() = change(null, done = {
        say(repo.update?.let { "Version ${it.version} is ready." } ?: "You have the newest version.")
        _state.update { fromStore(it) }
    }) { repo.refresh() }

    fun downloadUpdate() {
        if (_state.value.downloading) return
        _state.update { it.copy(downloading = true) }
        viewModelScope.launch {
            var file: File? = null
            val error = attempt { file = repo.downloadUpdate() }
            _state.update { it.copy(downloading = false, install = file, message = error?.message ?: it.message) }
        }
    }

    fun installOpened() = _state.update { it.copy(install = null) }

    private suspend fun attempt(block: () -> Unit): IOException? = withContext(io) {
        try { block(); null } catch (e: IOException) { e }
    }

    /** Runs a change on the server, then refreshes. [done] runs only if it worked. */
    private fun change(success: String?, done: () -> Unit = {}, block: () -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val error = attempt(block)
            _state.update { it.copy(busy = false, message = error?.message ?: success) }
            if (error == null) { done(); refresh() }
        }
    }

    fun pair(link: PairLink?) {
        if (link == null) { say("That isn't a Credit-KeepAlive pairing code."); return }
        val model = Build.MODEL ?: "Android phone"
        change("Phone paired.", done = {
            CheckWorker.schedule(getApplication())
            _state.update { fromStore(it).copy(removed = false, problem = null) }
        }) { repo.api.pair(link, model) }
    }

    /** Works without a connection: the use is kept on the phone and sent when the server can be reached. */
    fun markUsed(card: Card, picked: LocalDate? = null) {
        viewModelScope.launch {
            withContext(io) { repo.markUsed(card.id, picked ?: LocalDate.now(), picked != null) }
            _state.update { fromStore(it) }
            val error = attempt { repo.refresh() }
            _state.update {
                fromStore(it).copy(
                    problem = error?.message, removed = error is NotPaired,
                    message = if (error == null) "Marked ${card.nickname} as used${picked?.let { d -> " on ${niceDate(d.toString())}" } ?: ""}." else "Saved on this phone. It will be sent when Credit-KeepAlive can be reached.",
                )
            }
            if (error is Offline) CheckWorker.now(getApplication())
            if (historyShown) loadHistory(historyCard)
        }
    }

    private var historyShown = false
    private var historyCard: Int? = null

    fun save(id: Int?, input: CardInput, done: () -> Unit) =
        change(if (id == null) "Card added." else "Card saved.", done) {
            repo.sendPending() // an older waiting use must not land after this edit
            if (id == null) repo.api.add(input) else repo.api.edit(id, input)
        }

    fun delete(id: Int, done: () -> Unit) = change("Card deleted.", done) { repo.api.delete(id) }

    fun loadCatalog() {
        viewModelScope.launch {
            attempt { repo.store.catalog = repo.api.catalog() }
            _state.update { it.copy(catalog = repo.store.catalog ?: it.catalog) }
        }
    }

    fun loadHistory(cardId: Int?) {
        historyShown = true
        if (historyCard != cardId) _state.update { it.copy(history = null) }
        historyCard = cardId
        viewModelScope.launch {
            var entries: List<HistoryEntry>? = null
            val error = attempt { entries = repo.api.history(cardId) }
            if (historyCard != cardId) return@launch // another card was opened meanwhile
            _state.update { it.copy(history = entries ?: it.history, message = error?.message ?: it.message) }
        }
    }

    fun undo(entry: HistoryEntry) = change("Entry removed.", done = { loadHistory(historyCard) }) { repo.api.undo(entry.id) }

    /** [result] gets null when it worked, or what to show. */
    fun changeAddress(text: String, result: (String?) -> Unit) {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val error = attempt { repo.api.useAddress(text) }
            _state.update { it.copy(busy = false, message = if (error == null) "Address changed." else it.message) }
            result(error?.message)
            if (error == null) refresh()
        }
    }

    fun remind(who: String) = change("Reminders changed.") { repo.api.remind(who) }

    fun test() = change("Test sent.") { repo.api.test() }

    fun unpair() {
        if (_state.value.busy) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val error = attempt { repo.unpair() }
            // Offline: still forget it here. The user asked, and the Phones page can remove the other half.
            if (error != null) withContext(io) { repo.forget() }
            _state.value = UiState(message = if (error == null) "Phone unpaired." else "Unpaired here. Also remove this phone on the Phones page.")
        }
    }

    suspend fun image(file: String): ByteArray? = withContext(io) {
        val cache = getApplication<Application>().cacheDir.resolve("cards").apply { mkdirs() }.resolve(Integer.toHexString(file.hashCode()))
        // Pictures can be replaced on the server under the same name, so look again after a day.
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 86_400_000) return@withContext cache.readBytes()
        try { repo.api.image(file).also(cache::writeBytes) } catch (_: IOException) { if (cache.exists()) cache.readBytes() else null }
    }
}
