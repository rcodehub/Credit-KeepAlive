@file:OptIn(ExperimentalMaterial3Api::class)

package com.rcodehub.creditkeepalive

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

fun niceDate(day: String?): String = day?.let {
    runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)) }.getOrNull()
} ?: "Never"

@Composable
fun CardArt(card: Card, model: MainViewModel, modifier: Modifier = Modifier) {
    val picture by produceState<ImageBitmap?>(null, card.image) {
        value = card.image?.takeIf { !card.genericImage }?.let { model.image(it) }
            ?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }.getOrNull() }
    }
    val (top, bottom) = CardColors[card.theme] ?: CardColors.getValue("graphite")
    Box(modifier.aspectRatio(1.586f).clip(RoundedCornerShape(8)).background(Brush.linearGradient(listOf(Color(top), Color(bottom))))) {
        picture?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        if (picture == null) {
            Box(Modifier.fillMaxWidth(0.34f).fillMaxHeight(0.48f).padding(start = 0.dp), contentAlignment = Alignment.BottomEnd) {
                Box(Modifier.fillMaxWidth(0.62f).aspectRatio(1.4f).clip(RoundedCornerShape(20)).background(Color.White.copy(alpha = 0.42f)))
            }
        }
    }
}

@Composable
fun StatusLabel(card: Card) {
    val (ink, fill) = statusColors(card)
    val text = when {
        card.waiting -> "Used, waiting to send"
        card.status == "auto" -> "Auto-charge"
        else -> card.label
    }
    Text(text, color = ink, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(fill).padding(horizontal = 8.dp, vertical = 3.dp))
}

/** Why the cards may be old. */
@Composable
fun ProblemNote(state: UiState, model: MainViewModel, changeAddress: () -> Unit) {
    if (state.problem == null) return
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(state.problem, fontWeight = FontWeight.SemiBold)
            if (!state.removed && state.syncedAt > 0) {
                val at = Instant.ofEpochMilli(state.syncedAt).atZone(ZoneId.systemDefault())
                Text("Showing cards from ${at.format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT))}. You can still mark cards as used.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.align(Alignment.End)) {
                if (!state.removed) TextButton(changeAddress) { Text("Change Address") }
                TextButton({ if (state.removed) model.unpair() else model.refresh() }) { Text(if (state.removed) "Pair Again" else "Try Again") }
            }
        }
    }
}

@Composable
fun UpdateNote(release: AppRelease, model: MainViewModel) {
    val context = LocalContext.current
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text("Version ${release.version} is ready", fontWeight = FontWeight.SemiBold)
            Text("It downloads in your browser. Open the finished download to install it.", style = MaterialTheme.typography.bodyMedium)
            TextButton({
                try { context.startActivity(Intent(Intent.ACTION_VIEW, release.download.toUri())) }
                catch (_: ActivityNotFoundException) { model.say("This phone has no browser to download with.") }
            }, Modifier.align(Alignment.End)) { Text("Download Update") }
        }
    }
}

@Composable
fun CardsScreen(state: UiState, model: MainViewModel, open: (Int) -> Unit, add: () -> Unit, changeAddress: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf("all") }
    val due = state.cards.count { it.isDue }
    val paused = state.cards.count { !it.active }
    val shown = state.cards.filter { when (filter) { "due" -> it.isDue; "paused" -> !it.active; else -> true } }
    val groups = shown.groupBy { it.owner }.toSortedMap(compareBy<String> { it.isBlank() }.thenBy { it.lowercase() })
    Scaffold(
        contentWindowInsets = WindowInsets.statusBars,
        topBar = {
            TopAppBar(title = {
                Column {
                    Text("Cards")
                    Text(if (due == 0) "Nothing due" else if (due == 1) "1 card due" else "$due cards due",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            })
        },
        floatingActionButton = { ExtendedFloatingActionButton(add) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(12.dp)); Text("Add Card") } },
    ) { pad ->
        PullToRefreshBox(state.refreshing, { model.refresh() }, Modifier.padding(pad).fillMaxSize()) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item(key = "note") { ProblemNote(state, model, changeAddress) }
                state.update?.let { item(key = "update") { UpdateNote(it, model) } }
                if (state.cards.isNotEmpty()) item(key = "filters") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((key, text) in listOf("all" to "All", "due" to "Due ($due)", "paused" to "Paused ($paused)"))
                            FilterChip(filter == key, { filter = key }, { Text(text) })
                    }
                }
                if (shown.isEmpty()) item(key = "empty") {
                    Text(
                        when {
                            state.cards.isEmpty() && state.syncedAt == 0L -> if (state.problem == null) "Loading your cards…" else ""
                            state.cards.isEmpty() -> "No cards yet. Tap Add Card to enter the first one."
                            filter == "due" -> "No cards are due. You'll get a reminder when one is."
                            else -> "No paused cards."
                        }, Modifier.padding(vertical = 24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                for ((owner, cards) in groups) {
                    item(key = "owner-$owner") {
                        Text(owner.ifBlank { "No Owner" }, Modifier.padding(top = 10.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    items(cards, key = { it.id }) { CardRow(it, model) { open(it.id) } }
                }
            }
        }
    }
}

@Composable
private fun CardRow(card: Card, model: MainViewModel, open: () -> Unit) {
    Surface(onClick = open, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CardArt(card, model, Modifier.width(76.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(card.nickname, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val detail = listOf(card.issuer, if (card.last4.isBlank()) "" else "•• ${card.last4}").filter { it.isNotBlank() }.joinToString("  ")
                    if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StatusLabel(card)
                }
            }
            if (card.isDue) Button(onClick = { model.markUsed(card) }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Mark Used") }
        }
    }
}

@Composable
fun BackBar(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    navigationIcon = { IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } }, actions = actions,
)

@Composable
private fun Fact(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(name, Modifier.weight(0.42f), color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, Modifier.weight(0.58f))
}

@Composable
fun CardScreen(state: UiState, model: MainViewModel, card: Card, snackbar: SnackbarHostState, back: () -> Unit, edit: () -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(card.id) { model.loadHistory(card.id) }
    Scaffold(topBar = { BackBar("Card", back) { TextButton(edit) { Text("Edit") } } }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp)) {
            CardArt(card, model, Modifier.widthIn(max = 260.dp))
            Text(card.nickname, Modifier.padding(top = 16.dp).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            if (card.issuer.isNotBlank()) Text(card.issuer, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.padding(vertical = 10.dp)) { StatusLabel(card) }
            Button({ model.markUsed(card) }, Modifier.fillMaxWidth()) { Text("Mark Used Today") }
            OutlinedButton({ picking = true }, Modifier.fillMaxWidth()) { Text("Used on Another Day") }
            Spacer(Modifier.height(10.dp))
            Fact("Owner", card.owner.ifBlank { "No owner" })
            if (card.last4.isNotBlank()) Fact("Last 4 digits", card.last4)
            Fact("Last used", niceDate(card.lastUsed))
            if (card.active && !card.autoCharge && !card.waiting) Fact("Next due", niceDate(card.nextDue))
            Fact("Days between uses", card.intervalDays.toString() + if (card.exactDay) ", fixed due date" else "")
            if (card.autoCharge) Text("A recurring charge counts as this card's use, so it has no due date. You'll be asked now and then if the charge is still running.",
                Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (card.notes.isNotBlank()) Fact("Notes", card.notes)
            Text("History", Modifier.padding(top = 18.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            HistoryList(state.history?.filter { it.cardId == card.id }, showCard = false, model)
        }
    }
    if (picking) DayPicker(card.lastUsed, "Mark Used", { picking = false }) { picking = false; model.markUsed(card, it) }
}

@Composable
fun DayPicker(start: String?, action: String, close: () -> Unit, picked: (LocalDate) -> Unit) {
    val today = LocalDate.now().toEpochDay() * 86_400_000
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = start?.let { runCatching { LocalDate.parse(it).toEpochDay() * 86_400_000 }.getOrNull() } ?: today,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= today
            override fun isSelectableYear(year: Int) = year <= LocalDate.now().year
        })
    DatePickerDialog(onDismissRequest = close,
        confirmButton = { TextButton({ picker.selectedDateMillis?.let { picked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) } }) { Text(action) } },
        dismissButton = { TextButton(close) { Text("Cancel") } }) { DatePicker(picker) }
}

@Composable
fun HistoryList(entries: List<HistoryEntry>?, showCard: Boolean, model: MainViewModel) {
    var removing by remember { mutableStateOf<HistoryEntry?>(null) }
    if (entries.isNullOrEmpty()) {
        Text(if (entries == null) "Loading history…" else "No uses logged yet.", Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Column {
        for (e in entries) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (showCard) listOf(e.issuer, e.nickname).filter { it.isNotBlank() }.joinToString(" ") else niceDate(e.usedOn))
                    val how = when (e.source) { "app" -> "Android app"; "link" -> "Notification link"; else -> "Web" }
                    Text(listOf(if (showCard) niceDate(e.usedOn) else "", if (showCard) e.owner else "", how).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton({ removing = e }) { Text("Undo") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
    removing?.let { e ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Undo this use?") },
            text = { Text("${e.nickname}, ${niceDate(e.usedOn)}. The card's last-used date is worked out again from what's left.") },
            confirmButton = { TextButton({ removing = null; model.undo(e) }) { Text("Undo Use") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancel") } })
    }
}

@Composable
fun HistoryScreen(state: UiState, model: MainViewModel) {
    LaunchedEffect(Unit) { model.loadHistory(null) }
    Scaffold(contentWindowInsets = WindowInsets.statusBars, topBar = { TopAppBar(title = { Text("History") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            HistoryList(state.history, showCard = true, model)
        }
    }
}

@Composable
private fun Choice(label: String, value: String, change: (String) -> Unit, options: List<String>, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val matches = options.filter { it.contains(value.trim(), ignoreCase = true) && !it.equals(value, ignoreCase = true) }.take(30)
    ExposedDropdownMenuBox(open && matches.isNotEmpty(), { open = it }, modifier) {
        OutlinedTextField(value, { change(it); open = true }, Modifier.fillMaxWidth().menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable),
            label = { Text(label) }, singleLine = true)
        ExposedDropdownMenu(open && matches.isNotEmpty(), { open = false }) {
            for (m in matches) DropdownMenuItem({ Text(m) }, { change(m); open = false })
        }
    }
}

@Composable
private fun Toggle(title: String, detail: String, on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(on, change)
    }

@Composable
fun EditScreen(state: UiState, model: MainViewModel, card: Card?, snackbar: SnackbarHostState, back: () -> Unit, saved: () -> Unit) {
    var issuer by rememberSaveable { mutableStateOf(card?.issuer ?: "") }
    var name by rememberSaveable { mutableStateOf(card?.nickname ?: "") }
    var owner by rememberSaveable { mutableStateOf(card?.owner ?: "") }
    var last4 by rememberSaveable { mutableStateOf(card?.last4 ?: "") }
    var days by rememberSaveable { mutableStateOf((card?.intervalDays ?: state.defaultInterval).toString()) }
    var lastUsed by rememberSaveable { mutableStateOf(card?.lastUsed) }
    var theme by rememberSaveable { mutableStateOf(card?.theme ?: "graphite") }
    var notes by rememberSaveable { mutableStateOf(card?.notes ?: "") }
    var active by rememberSaveable { mutableStateOf(card?.active ?: true) }
    var fixed by rememberSaveable { mutableStateOf(card?.exactDay ?: false) }
    var auto by rememberSaveable { mutableStateOf(card?.autoCharge ?: false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.loadCatalog() }

    val interval = days.toIntOrNull()?.takeIf { it in 1..3650 }
    val ready = name.isNotBlank() && interval != null && (last4.isEmpty() || last4.length == 4) && !state.busy
    fun save() = model.save(card?.id, CardInput(name.trim(), issuer.trim(), owner.trim(), last4, theme, interval ?: 45, lastUsed, notes.trim(), active, fixed, auto), saved)

    Scaffold(
        topBar = { BackBar(if (card == null) "Add Card" else "Edit Card", back) { TextButton(::save, enabled = ready) { Text(if (state.busy) "Saving…" else "Save") } } },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Choice("Issuer", issuer, { issuer = it }, state.catalog.issuers)
            Choice("Card name", name, { name = it }, state.catalog.cardTypes.filter { it.issuer.equals(issuer.trim(), ignoreCase = true) }.map { it.name })
            Choice("Owner (optional)", owner, { owner = it }, state.people)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val numbers = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
                OutlinedTextField(last4, { t -> last4 = t.filter { it in '0'..'9' }.take(4) }, Modifier.weight(1f), label = { Text("Last 4 digits") }, singleLine = true,
                    isError = last4.length in 1..3, keyboardOptions = numbers)
                OutlinedTextField(days, { t -> days = t.filter { it in '0'..'9' }.take(4) }, Modifier.weight(1f), label = { Text("Days between") }, singleLine = true,
                    isError = interval == null, keyboardOptions = numbers)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Last used")
                    Text(niceDate(lastUsed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (lastUsed != null) TextButton({ lastUsed = null }) { Text("Clear") }
                OutlinedButton({ picking = true }) { Text("Choose") }
            }
            Column {
                Text("Colour")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (key in CardColors.keys) FilterChip(theme == key, { theme = key }, { Text(key.replaceFirstChar(Char::uppercase)) },
                        leadingIcon = { val (a, b) = CardColors.getValue(key); Box(Modifier.size(24.dp, 16.dp).clip(RoundedCornerShape(4.dp)).background(Brush.linearGradient(listOf(Color(a), Color(b))))) })
                }
            }
            Column {
                Toggle("In rotation", "Turn off to pause this card.", active) { active = it }
                Toggle("Fixed due date", "Always due on the last day of its cycle.", fixed) { fixed = it }
                Toggle("Auto-charge", "A recurring charge counts as its use, so it gets no reminders.", auto) { auto = it }
            }
            OutlinedTextField(notes, { notes = it }, Modifier.fillMaxWidth(), label = { Text("Notes") }, minLines = 2)
            if (card != null) OutlinedButton({ deleting = true }, Modifier.fillMaxWidth(), enabled = !state.busy,
                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Delete Card") }
        }
    }
    if (picking) DayPicker(lastUsed, "Choose Date", { picking = false }) { lastUsed = it.toString(); picking = false }
    if (deleting && card != null) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete ${card.nickname}?") },
        text = { Text("The card and its history are removed for everyone.") },
        confirmButton = { TextButton({ deleting = false; model.delete(card.id, saved) }) { Text("Delete Card", color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } })
}
