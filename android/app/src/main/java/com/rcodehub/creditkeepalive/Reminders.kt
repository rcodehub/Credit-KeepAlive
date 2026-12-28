package com.rcodehub.creditkeepalive

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

object Reminders {
    private const val CHANNEL = "reminders"
    private const val UPDATES = "updates"
    private const val USE = "use"
    private const val UPDATE = "update"

    fun createChannels(context: Context) {
        val channel = NotificationChannel(CHANNEL, "Card reminders", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "Tells you when it's time to use a card."
        val updates = NotificationChannel(UPDATES, "App updates", NotificationManager.IMPORTANCE_LOW)
        updates.description = "Tells you once when a new version of this app is ready."
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(channel, updates))
    }

    fun allowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED) && NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL)?.importance !=
            NotificationManager.IMPORTANCE_NONE

    @SuppressLint("MissingPermission") // callers check allowed()
    fun show(context: Context, notice: Notice) {
        val id = notice.cardId ?: 0
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).putExtra(MainActivity.CARD, id)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify).setColor(0xFF3B6CF6.toInt())
            .setContentTitle(notice.title).setContentText(notice.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(notice.text))
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_HIGH)
        if (notice.kind == USE && notice.cardId != null) {
            val used = PendingIntent.getBroadcast(
                context, id, Intent(context, MarkUsedReceiver::class.java).putExtra(MainActivity.CARD, id),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "Mark Used", used)
        }
        NotificationManagerCompat.from(context).notify(notice.kind, id, builder.build())
    }

    @SuppressLint("MissingPermission") // callers check allowed()
    fun showUpdate(context: Context, release: AppRelease) {
        val open = PendingIntent.getActivity(context, -1, Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        NotificationManagerCompat.from(context).notify(UPDATE, 0, NotificationCompat.Builder(context, UPDATES)
            .setSmallIcon(R.drawable.ic_notify).setColor(0xFF3B6CF6.toInt()).setContentTitle("App update ready")
            .setContentText("Open Credit-KeepAlive to install version ${release.version}.").setContentIntent(open).setAutoCancel(true).build())
    }

    fun cancelUpdate(context: Context) = NotificationManagerCompat.from(context).cancel(UPDATE, 0)

    fun cancel(context: Context, cardId: Int) = NotificationManagerCompat.from(context).cancel(USE, cardId)

    /** Clears reminders for cards that were used somewhere else, such as on the web or another phone. */
    fun cancelExcept(context: Context, due: Set<Int>) {
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .filter { it.tag == USE && it.id !in due }.forEach { cancel(context, it.id) }
    }

    fun cancelAll(context: Context) = NotificationManagerCompat.from(context).cancelAll()
}

/** The Mark Used button on a reminder. */
class MarkUsedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val card = intent.getIntExtra(MainActivity.CARD, 0)
        if (card == 0 || context.repo.store.pairing == null) return
        context.repo.markUsed(card)
        CheckWorker.now(context)
    }
}

/** Runs in the background about every 15 minutes, which is the shortest Android allows. */
class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val repo = applicationContext.repo
        if (repo.store.pairing == null) return@withContext Result.success()
        try {
            repo.check()
            Result.success()
        } catch (_: NotPaired) {
            Result.success()
        } catch (_: IOException) {
            // Marked uses wait on the phone. The next scheduled check tries again.
            if (tags.contains(ONCE) && runAttemptCount < 5) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "check"
        private const val ONCE = "check-now"
        private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) = WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).setConstraints(online).build(),
        )

        fun now(context: Context) = WorkManager.getInstance(context).enqueueUniqueWork(
            ONCE, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<CheckWorker>().addTag(ONCE).setConstraints(online)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS).build(),
        )

        fun stop(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
            WorkManager.getInstance(context).cancelUniqueWork(ONCE)
        }
    }
}
