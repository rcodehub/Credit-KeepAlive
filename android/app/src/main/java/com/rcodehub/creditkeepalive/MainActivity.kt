package com.rcodehub.creditkeepalive

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val model: MainViewModel by viewModels()
    private var openCard by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openCard = intent.getIntExtra(CARD, 0)
        setContent { AppTheme { Main(model, openCard) { openCard = 0 } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openCard = intent.getIntExtra(CARD, 0)
    }

    companion object { const val CARD = "card" }
}

/** Screens are plain names: cards, history, settings, card/ID, edit/ID, new, address. */
@Composable
fun Main(model: MainViewModel, openCard: Int = 0, opened: () -> Unit = {}) {
    val state by model.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf("cards") }
    var over by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }

    LifecycleResumeEffect(Unit) { model.refresh(); onPauseOrDispose { } }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); model.say(null) } }
    val context = LocalContext.current
    LaunchedEffect(state.install) {
        val file = state.install ?: return@LaunchedEffect
        // Android checks that the update is signed like the installed app, then asks before installing it.
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (_: ActivityNotFoundException) {
            model.say("This phone can't open the installer. Download the app from the Phones page on the web instead.")
        }
        model.installOpened()
    }
    LaunchedEffect(openCard) { if (openCard != 0) { tab = "cards"; over = "card/$openCard"; opened() } }
    LaunchedEffect(state.paired) { if (!state.paired) { tab = "cards"; over = null } }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.refresh() }
    LaunchedEffect(state.paired) {
        if (state.paired && Build.VERSION.SDK_INT >= 33) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    if (!state.paired) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad -> Box(Modifier.padding(pad).fillMaxSize().imePadding()) { PairScreen(state, model) } }
        return
    }
    fun back() { over = over?.takeIf { it.startsWith("edit/") }?.replace("edit/", "card/") }
    BackHandler(over != null || tab != "cards") { if (over != null) back() else tab = "cards" }

    val screen = over
    if (screen != null) {
        val id = screen.substringAfter("/", "").toIntOrNull()
        val card = state.cards.firstOrNull { it.id == id }
        when {
            screen == "new" -> EditScreen(state, model, null, snackbar, ::back) { over = null }
            screen == "address" -> AddressScreen(state, model, snackbar, ::back)
            card == null -> LaunchedEffect(screen) { over = null }
            screen.startsWith("edit/") -> EditScreen(state, model, card, snackbar, ::back) { over = null }
            else -> CardScreen(state, model, card, snackbar, ::back) { over = "edit/$id" }
        }
        return
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == "cards", { tab = "cards" }, { Icon(Icons.Default.Home, null) }, label = { Text("Cards") })
                NavigationBarItem(tab == "history", { tab = "history" }, { Icon(painterResource(R.drawable.ic_history), null) }, label = { Text("History") })
                NavigationBarItem(tab == "settings", { tab = "settings" }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
    ) { pad ->
        Box(Modifier.padding(bottom = pad.calculateBottomPadding())) {
            when (tab) {
                "history" -> HistoryScreen(state, model)
                "settings" -> SettingsScreen(state, model) { over = "address" }
                else -> CardsScreen(state, model, open = { over = "card/$it" }, add = { over = "new" }, changeAddress = { over = "address" })
            }
        }
    }
}
