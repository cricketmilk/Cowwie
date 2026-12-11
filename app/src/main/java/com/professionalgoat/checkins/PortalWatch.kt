package com.professionalgoat.checkins

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.professionalgoat.MainActivity
import com.professionalgoat.R
import com.professionalgoat.TalkActivity
import com.professionalgoat.data.Settings
import java.util.concurrent.TimeUnit

/**
 * What the app knows about the link to the computer right now, for any screen
 * to show: whether the computer's page is up, how much has arrived unread,
 * and whether the site's plugin is too old for any of it.
 */
object PortalLink {
    /** True while the computer's page asked the site within the last few seconds. */
    var here by mutableStateOf(false)
    var old by mutableStateOf(false)
    var unread by mutableIntStateOf(0)

    /** The update version the approval dialog has already opened itself for since the app started. */
    var dialogShownFor: String = ""

    fun heard(settings: Settings, round: TalkLink.Round) {
        here = round.there != null && round.there <= TalkLink.HERE_SECONDS
        old = round.old
        unread = settings.talkUnread
    }
}

/**
 * Looking in on the site while the app is closed, about every fifteen minutes,
 * so that an update waiting for approval, or something sent from the computer,
 * reaches the phone as a notification rather than waiting to be noticed.
 */
object PortalWatch {
    private const val CHANNEL = "portal"
    private const val WORK = "portal-watch"
    private const val ID_UPDATE = 4101
    private const val ID_ARRIVED = 4102
    const val EXTRA_REVIEW_UPDATE = "review_portal_update"

    fun schedule(context: Context) {
        try {
            val work = PeriodicWorkRequestBuilder<PortalWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, work)
        } catch (_: Exception) {
            // No background work on this device: the app still checks whenever it is open.
        }
    }

    fun cancel(context: Context) {
        try { WorkManager.getInstance(context).cancelUniqueWork(WORK) } catch (_: Exception) {}
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** True when [update] has not been announced yet; a version is announced once. */
    fun shouldAnnounce(update: PortalUpdate?, alreadyAnnounced: String): Boolean = update != null && update.version != alreadyAnnounced

    /** Posts the "waiting for your approval" notification, once for each version. */
    fun announceUpdate(context: Context, settings: Settings) {
        val update = PortalUpdate.parse(settings.dropUpdate)
        if (!shouldAnnounce(update, settings.dropUpdateNotified) || !canNotify(context)) return
        val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_REVIEW_UPDATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        post(
            context, ID_UPDATE, "Portal update ${update!!.version} is waiting for your approval",
            "Nothing is installed on the site until you approve it here.", open,
        )
        settings.dropUpdateNotified = update.version
    }

    /** Says that something came from the computer, and never what. */
    fun announceArrived(context: Context, count: Int) {
        if (count <= 0 || !canNotify(context)) return
        val open = Intent(context, TalkActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        post(context, ID_ARRIVED, "Something arrived from your computer", if (count == 1) "1 new item in the portal chat." else "$count new items in the portal chat.", open)
    }

    fun clearArrived(context: Context) {
        try { context.getSystemService(NotificationManager::class.java)?.cancel(ID_ARRIVED) } catch (_: Exception) {}
    }

    fun clearUpdate(context: Context) {
        try { context.getSystemService(NotificationManager::class.java)?.cancel(ID_UPDATE) } catch (_: Exception) {}
    }

    private fun post(context: Context, id: Int, title: String, text: String, open: Intent) {
        try {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) {
                manager.createNotificationChannel(NotificationChannel(CHANNEL, "Portal", NotificationManager.IMPORTANCE_DEFAULT))
            }
            val tap = PendingIntent.getActivity(context, id, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            manager.notify(
                id,
                NotificationCompat.Builder(context, CHANNEL)
                    .setSmallIcon(R.drawable.ic_portal_eye)
                    .setContentTitle(title).setContentText(text)
                    .setContentIntent(tap).setAutoCancel(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                    .build(),
            )
        } catch (_: Exception) {
            // Refused by the system: the banner inside the app still shows.
        }
    }
}

class PortalWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val settings = Settings(applicationContext)
        if (!settings.dropPaired) return Result.success()
        DropInbox.collect(settings)
        PortalWatch.announceUpdate(applicationContext, settings)
        // Quietly: the phone is not "here" for the computer's eye while its screen is off.
        val round = TalkLink.sync(settings, TalkStore(applicationContext, settings), quiet = true)
        PortalWatch.announceArrived(applicationContext, round.arrived)
        return Result.success()
    }
}
