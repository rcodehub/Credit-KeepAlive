package com.rcodehub.creditkeepalive

import android.app.NotificationManager
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.ServerSocket
import java.time.LocalDate
import kotlin.concurrent.thread

private const val SERVER = "http://127.0.0.1:18686"

/** Runs the real app against tests/app_test_server.py. Skipped when that server isn't running.
 *  One screen test per class: Gradle gives each class its own process (forkEvery), and Compose needs that here. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
abstract class AppTest {
    @get:Rule val ui = createEmptyComposeRule()
    protected val app get() = ApplicationProvider.getApplicationContext<App>()
    protected val repo get() = app.repo
    protected val shown get() = app.getSystemService(NotificationManager::class.java).activeNotifications

    protected fun post(path: String) = OkHttpClient().newCall(Request.Builder().url("$SERVER/api/v1/$path").post(ByteArray(0).toRequestBody()).build())
        .execute().use { check(it.code == 200) { "$path: ${it.code}" } }

    @Before fun start() {
        assumeTrue("test server not running", runCatching { post("test-reset"); post("test-release/0") }.isSuccess)
        WorkManagerTestInitHelper.initializeTestWorkManager(app)
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
    }

    protected fun pair() = repo.api.pair(PairLink("TESTCODE", listOf(SERVER)), "Test phone")
    protected fun card(name: String) = repo.cards().first { it.nickname == name }
    protected fun check() = runBlocking { TestListenableWorkerBuilder<CheckWorker>(app).build().doWork() }

    protected lateinit var scene: ActivityScenario<MainActivity>
    protected fun launch(intent: Intent = Intent(app, MainActivity::class.java)) = ActivityScenario.launch<MainActivity>(intent).also { scene = it }

    protected fun shot(name: String) {
        ui.waitForIdle()
        val dir = System.getenv("CK_SHOTS") ?: return
        File(dir).mkdirs()
        val image = Bitmap.createBitmap(1233, 2673, Bitmap.Config.ARGB_8888)
        scene.onActivity { it.window.decorView.draw(android.graphics.Canvas(image)) }
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    protected fun see(text: String) = ui.waitUntil("see $text", 15_000) { ui.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    protected fun tap(text: String) { see(text); ui.onAllNodesWithText(text).onFirst().performClick() }
}

class PairTest : AppTest() {
    @Test fun pairsAndShowsCards() {
        launch().use {
            see("Pair with your server"); shot("1-pair")
            ui.onNodeWithText("Address").performTextInput("127.0.0.1:18686")
            ui.onNodeWithText("Code").performTextInput("test-code")
            tap("Pair Phone")
            see("Gold Card"); see("3 cards due"); see("Ann")
            ui.waitUntil(15_000) { ui.waitForIdle(); ui.onAllNodesWithText("Phone paired.").fetchSemanticsNodes().isEmpty() }
            shot("2-cards")
            ui.onAllNodesWithText("Mark Used").onFirst().performClick()
            see("2 cards due")
            assertEquals(LocalDate.now().toString(), card("Gold Card").lastUsed)
            ui.waitUntil(15_000) { ui.waitForIdle(); repo.store.pending().isEmpty() }
            tap("Gold Card"); see("Mark Used Today"); see("Android app"); shot("3-card")
            tap("Edit"); see("Fixed due date"); shot("4-edit")
            ui.onNodeWithText("Gold Card").performTextReplacement("Gold Card Plus")
            tap("Save"); see("Gold Card Plus")
            tap("History"); see("Undo"); shot("5-history")
            tap("Settings"); see("Show reminders for"); see("Connected to $SERVER"); shot("6-settings")
            tap("Bob"); ui.waitUntil(15_000) { ui.waitForIdle(); repo.store.saved?.device?.remind == "Bob" }
        }
    }
}

class EditTest : AppTest() {
    @Test fun addsAndDeletesACard() {
        pair()
        launch().use {
            tap("Add Card"); see("Days between")
            ui.onNodeWithText("Issuer").performTextInput("Zed Bank")
            ui.onNodeWithText("Card name").performTextInput("Everyday")
            ui.onNodeWithText("Last 4 digits").performTextInput("12x34567")
            tap("Save")
            ui.waitUntil(15_000) { ui.waitForIdle(); repo.cards().any { it.nickname == "Everyday" && it.last4 == "1234" && it.issuer == "Zed Bank" } }
            see("Add Card")
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Everyday"))
            tap("Everyday"); tap("Edit")
            ui.waitUntil(15_000) { ui.onAllNodesWithText("Card added.").fetchSemanticsNodes().isEmpty() }
            ui.onNodeWithText("Delete Card").performScrollTo().performClick()
            see("Delete Everyday?"); ui.onAllNodesWithText("Delete Card").onLast().performClick()
            ui.waitUntil(15_000) { ui.waitForIdle(); repo.cards().none { it.nickname == "Everyday" } }
        }
    }
}

class OfflineTest : AppTest() {
    @Test @Config(qualifiers = "+night") fun worksOffline() {
        val pairing = pair(); repo.refresh()
        val gold = card("Gold Card")
        repo.store.pairing = pairing.copy(addresses = listOf("http://127.0.0.1:1")); repo.api.forgetAddress()
        launch().use {
            see("Can't reach Credit-KeepAlive"); see("Gold Card")
            ui.onAllNodesWithText("Mark Used").onFirst().performClick()
            see("Used, waiting to send"); see("2 cards due"); shot("7-offline-dark")
        }
        assertEquals(1, repo.store.pending().size)
        repo.store.pairing = pairing; repo.api.forgetAddress()
        assertEquals(ListenableWorker.Result.success(), check())
        assertTrue(repo.store.pending().isEmpty())
        assertEquals(LocalDate.now().toString(), repo.api.sync().cards.first { it.id == gold.id }.lastUsed)
        assertEquals(1, repo.api.history(gold.id).size)
    }
}

class ReminderTest : AppTest() {
    @Test fun remindsAndMarksFromTheNotification() {
        pair(); repo.refresh(); post("test-remind")
        check()
        assertEquals(4, shown.size) // 3 due cards and the auto-charge check-in
        val gold = card("Gold Card")
        val n = shown.first { it.id == gold.id && it.tag == "use" }.notification
        assertEquals("Use Gold Card", n.extras.getString("android.title"))
        assertEquals("Mark Used", n.actions.single().title)
        assertNull(shown.first { it.tag == "check" }.notification.actions)
        check(); assertEquals(4, shown.size) // collected once
        MarkUsedReceiver().onReceive(app, shadowOf(n.actions.single().actionIntent).savedIntent)
        assertEquals(1, repo.store.pending().size)
        check()
        assertFalse(shown.any { it.id == gold.id && it.tag == "use" })
        assertEquals(LocalDate.now().toString(), repo.api.sync().cards.first { it.id == gold.id }.lastUsed)
        // used somewhere else: the reminder here goes away
        val other = card("it Cash Back")
        repo.api.used(PendingUse(other.id, LocalDate.now().toString(), "elsewhere")); check()
        assertFalse(shown.any { it.id == other.id && it.tag == "use" })
    }

    /** Away from home, the home address may belong to a stranger's device. It must never receive the key. */
    @Test fun neverSendsTheKeyToAnotherServer() {
        val pairing = pair()
        val got = StringBuffer()
        ServerSocket(0).use { fake ->
            thread(isDaemon = true) {
                runCatching { while (true) fake.accept().use { s ->
                    val r = s.getInputStream().bufferedReader(); while (true) { val l = r.readLine() ?: break; if (l.isEmpty()) break; got.append(l).append('\n') }
                    val body = """{"app":"credit-keepalive","paired":true,"proof":"${"0".repeat(64)}"}"""
                    s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body".toByteArray())
                } }
            }
            repo.store.pairing = pairing.copy(addresses = listOf("http://127.0.0.1:${fake.localPort}", SERVER)); repo.api.forgetAddress()
            repo.api.notices()
            assertEquals(SERVER, repo.api.connectedTo) // fell through to the real one
        }
        assertTrue(got.contains("/api/v1/hello")); assertFalse(got.contains(pairing.key)); assertFalse(got.contains("Authorization"))
    }
}

class OpenTest : AppTest() {
    @Test fun tappingAReminderOpensTheCard() {
        pair(); repo.refresh()
        val i = Intent(app, MainActivity::class.java).putExtra(MainActivity.CARD, card("Venture X").id)
        launch(i).use { see("Mark Used Today"); see("3051") }
    }
}

class RemovedTest : AppTest() {
    @Test fun removedPhoneIsToldToPairAgain() {
        pair(); repo.refresh(); repo.api.unpair(); repo.api.forgetAddress()
        launch().use { see("This phone was removed"); tap("Pair Again"); see("Pair with your server") }
        assertNull(repo.store.pairing)
    }
}

class AddressTest : AppTest() {
    /** Away from home after the public address changed: the only way back is typing the new one. */
    @Test fun changesTheAddressWhenNothingAnswers() {
        val dead = "http://127.0.0.1:1"
        val pairing = pair(); repo.refresh()
        repo.store.pairing = pairing.copy(addresses = listOf(dead)); repo.api.forgetAddress()
        launch().use {
            see("Can't reach Credit-KeepAlive"); tap("Change Address"); see("Enter where your server is now");
            ui.onNodeWithText("Address").performTextInput("127.0.0.1:2"); tap("Use Address"); see("Nothing answered at"); shot("8-address")
            assertNull(repo.store.pairing!!.typed)
            ui.onNode(hasSetTextAction()).performTextReplacement("127.0.0.1:18686"); tap("Use Address")
            ui.waitUntil(15_000) { ui.waitForIdle(); repo.api.connectedTo == SERVER }
            see("3 cards due") // back on the list, refreshed from the new address
            ui.waitUntil(15_000) { ui.waitForIdle(); ui.onAllNodesWithText("Can't reach", substring = true).fetchSemanticsNodes().isEmpty() }
        }
        // A server still handing out an out-of-date list must not cut the phone off again.
        repo.store.pairing = repo.store.pairing!!.copy(addresses = listOf(dead), typed = SERVER); repo.api.forgetAddress()
        assertEquals(6, repo.api.sync().cards.size)
        assertEquals(pairing.key, repo.store.pairing!!.key)
        // and http to a public address is refused before anything is sent
        assertTrue(runCatching { repo.api.useAddress("http://keepalive.example.com") }.exceptionOrNull() is Refused)
    }
}

class OtherDayTest : AppTest() {
    /** The calendar opens on this month, and a date picked by hand counts even when it is earlier than the last use. */
    @Test fun usedOnAnEarlierDay() {
        pair(); repo.refresh()
        // The card's last use is moved two months back: the calendar must still open on this month.
        val today = LocalDate.now()
        repo.markUsed(card("Venture X").id, today.minusMonths(2), picked = true); repo.refresh()
        val picked = if (today.dayOfMonth > 1) today.withDayOfMonth(1) else today
        launch(Intent(app, MainActivity::class.java).putExtra(MainActivity.CARD, card("Venture X").id)).use {
            tap("Used on Another Day")
            val name = picked.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", java.util.Locale.US))
            see(name); ui.onAllNodesWithText(name, substring = true).onLast().performClick()
            ui.onNode(hasText("Choose Date") or hasText("Mark Used")).performClick()
            ui.waitUntil(15_000) { ui.waitForIdle(); card("Venture X").lastUsed == picked.toString() && repo.store.pending().isEmpty() }
            assertEquals(picked.toString(), repo.api.sync().cards.first { it.nickname == "Venture X" }.lastUsed)
            ui.waitUntil(15_000) { ui.waitForIdle(); card("Venture X").lastUsed == picked.toString() }
            see("as used on ${niceDate(picked.toString())}. Next due ${niceDate(card("Venture X").nextDue)}.")
        }
        // The same without a connection: shown at once, and right after it is sent.
        val pairing = repo.store.pairing!!; val gold = card("Gold Card")
        repo.store.pairing = pairing.copy(addresses = listOf("http://127.0.0.1:1")); repo.api.forgetAddress()
        val day = LocalDate.parse(gold.lastUsed!!).minusDays(10)
        repo.markUsed(gold.id, day, picked = true)
        assertEquals(day.toString(), card("Gold Card").lastUsed)
        repo.store.pairing = pairing; repo.api.forgetAddress(); check()
        assertEquals(day.toString(), repo.api.sync().cards.first { it.id == gold.id }.lastUsed)
    }
}

class UpdateTest : AppTest() {
    @Test fun offersTheUpdateInTheBrowser() {
        pair(); repo.refresh()
        check(); assertFalse(shown.any { it.tag == "update" })
        post("test-release/${BuildConfig.VERSION_CODE}"); check(); assertNull(repo.update) // the same version is no update
        post("test-release/999"); check(); check()
        assertEquals(1, shown.count { it.tag == "update" })
        app.getSystemService(NotificationManager::class.java).cancelAll(); check()
        assertFalse("announced twice", shown.any { it.tag == "update" })
        launch().use {
            see("Version 9.9 is ready"); shot("9-update"); tap("Download Update"); ui.waitForIdle()
            val started = shadowOf(app).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, started.action)
            assertTrue(started.data.toString(), started.data.toString().startsWith("https://github.com/rcodehub/credit-keepalive/"))
        }
        assertEquals("https://github.com/rcodehub/credit-keepalive/releases/latest/download/Credit-KeepAlive.apk", AppRelease(9, "9", "https://evil.example/x.apk").download)
        // Play Protect warns about apps that can install others.
        val asked = app.packageManager.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertFalse(asked.contains("android.permission.REQUEST_INSTALL_PACKAGES"))
    }
}
