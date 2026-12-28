@file:OptIn(ExperimentalMaterial3Api::class)

package com.rcodehub.creditkeepalive

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

@Composable
fun PairScreen(state: UiState, model: MainViewModel) {
    var address by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    val scan = rememberLauncherForActivityResult(ScanContract()) { r -> r.contents?.let { model.pair(PairLink.parse(it)) } }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Pair with your server", Modifier.padding(top = 24.dp).semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text("On a computer, open Credit-KeepAlive, go to Phones and create a pairing code. Then scan it here.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button({ scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt("Point at the code on the Phones page").setBeepEnabled(false).setOrientationLocked(false)) },
            Modifier.fillMaxWidth(), enabled = !state.busy) { Text(if (state.busy) "Pairing…" else "Scan Code") }
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Text("Or type it", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), label = { Text("Address") }, placeholder = { Text("192.168.1.50:8686") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
        OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Code") }, placeholder = { Text("ABCD-2345") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false))
        OutlinedButton({ model.pair(PairLink.typed(address, code)) }, Modifier.fillMaxWidth(), enabled = !state.busy && address.isNotBlank() && code.isNotBlank()) { Text("Pair Phone") }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 18.dp).semantics { heading() },
    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

@SuppressLint("BatteryLife") // installed directly, not through a store, and only when the user taps the button
@Composable
fun SettingsScreen(state: UiState, model: MainViewModel, changeAddress: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(true) }
    var unlimited by remember { mutableStateOf(true) }
    var leaving by rememberSaveable { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        allowed = Reminders.allowed(context)
        unlimited = context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        onPauseOrDispose { }
    }
    Scaffold(contentWindowInsets = WindowInsets.statusBars, topBar = { TopAppBar(title = { Text("Settings") }) }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            if (!allowed) {
                Heading("Notifications are off")
                Text("Reminders wait on the server until this is turned on.", color = muted)
                Button({ open(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }) { Text("Turn On Notifications") }
            }
            if (!unlimited) {
                Heading("Reminders may arrive late")
                Text("Android can hold back background checks to save power. Let the app run in the background to get reminders on time.", color = muted)
                OutlinedButton({
                    if (!open(context, Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())))
                        open(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }) { Text("Allow Background Checks") }
            }
            Heading("Show reminders for")
            Column {
                for ((who, text) in listOf("*" to "Everyone") + state.people.map { it to it }) {
                    val on = who.equals(state.remind, ignoreCase = true)
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = !state.busy, role = Role.RadioButton) { if (!on) model.remind(who) }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(on, null, Modifier.padding(end = 12.dp)); Text(text)
                    }
                }
            }
            Text("To choose between the app and ntfy for each person, use the Phones page on the web.", color = muted)
            OutlinedButton({ model.test() }, enabled = !state.busy) { Text("Send Test Reminder") }
            Heading("Connection")
            Text(state.connectedTo?.takeIf { state.problem == null }?.let { "Connected to $it" } ?: state.problem ?: "Checking…", color = muted)
            Text("App ${BuildConfig.VERSION_NAME}" + if (state.serverVersion.isNotBlank()) ", server ${state.serverVersion}" else "", color = muted)
            state.update?.let { UpdateNote(it, state, model) } ?: OutlinedButton(model::checkForUpdate, enabled = !state.busy) { Text("Check for Updates") }
            OutlinedButton(changeAddress, enabled = !state.busy) { Text("Change Address") }
            OutlinedButton({ leaving = true }, enabled = !state.busy, colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text("Unpair This Phone") }
        }
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Unpair this phone?") },
        text = {
            val waiting = state.cards.count { it.waiting }
            Text("Its reminders stop. Your cards stay on the server." + if (waiting > 0) " Uses still waiting to be sent ($waiting) will be lost." else "")
        },
        confirmButton = { TextButton({ leaving = false; model.unpair() }) { Text("Unpair") } },
        dismissButton = { TextButton({ leaving = false }) { Text("Cancel") } })
}

@Composable
fun AddressScreen(state: UiState, model: MainViewModel, snackbar: SnackbarHostState, back: () -> Unit) {
    var address by rememberSaveable { mutableStateOf("") }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold(topBar = { BackBar("Change Address", back) }, snackbarHost = { SnackbarHost(snackbar) }) { pad ->
        Column(Modifier.padding(pad).consumeWindowInsets(pad).imePadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Enter where your server is now. The app checks that it's yours first. Your cards and pairing stay as they are.")
            OutlinedTextField(address, { address = it; problem = null }, Modifier.fillMaxWidth(), label = { Text("Address") },
                placeholder = { Text("keepalive.example.com") }, singleLine = true, isError = problem != null, supportingText = problem?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false))
            Button({ model.changeAddress(address) { problem = it; if (it == null) back() } }, Modifier.fillMaxWidth(), enabled = !state.busy && address.isNotBlank()) {
                Text(if (state.busy) "Checking…" else "Use Address")
            }
            Text("This changes only this phone. To change every phone, use Save Addresses on the web's Phones page.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun open(context: Context, intent: Intent): Boolean = try { context.startActivity(intent); true } catch (_: ActivityNotFoundException) { false }
