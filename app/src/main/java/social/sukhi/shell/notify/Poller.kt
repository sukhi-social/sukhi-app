package social.sukhi.shell.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.*
import java.util.concurrent.TimeUnit
import social.sukhi.shell.MainActivity
import social.sukhi.shell.R
import social.sukhi.shell.data.*

/** Checks for new notifications every ~15 minutes (the least WorkManager allows) and shows them. */
class Poller(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val store = Store(applicationContext)
        if (store.token == null || !store.notifyEnabled) return Result.success()
        val api = Api.of(store)
        return try {
            val since = store.pushedNotif
            val list = api.notificationsSince(since)
            val shown = store.activeId?.let(store::pushShown).orEmpty() // already announced by a push
            val fresh = list.filter { idNewer(it.id, since) }.sortedWith(compareBy({ it.id.length }, { it.id }))
            if (fresh.isNotEmpty()) {
                // The first run only learns where "now" is, so an old backlog doesn't flood the shade.
                if (since != null) fresh.filter { it.id !in shown }.takeLast(5).forEach { show(applicationContext, it) }
                store.pushedNotif = fresh.last().id
            }
            Result.success()
        } catch (e: ApiException) {
            if (e.code == 401) Result.success() else Result.retry()
        } catch (e: Exception) { Result.retry() }
    }

    companion object {
        private const val CHANNEL = "reactions"
        private const val WORK = "sukhi-poll"

        fun schedule(ctx: Context, on: Boolean) {
            val wm = WorkManager.getInstance(ctx)
            if (!on) { wm.cancelUniqueWork(WORK); return }
            val req = PeriodicWorkRequestBuilder<Poller>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
            wm.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        fun canShow(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        private fun text(n: Notification): String {
            val who = n.account.display_name.ifBlank { n.account.username }
            return when (n.type) {
                "favourite" -> "$who さんがお気に入りにしました"; "reblog" -> "$who さんがブーストしました"
                "follow" -> "$who さんがフォローしました"; "follow_request" -> "$who さんがフォローをリクエストしました"
                "mention" -> "$who さんから返信があります"; "reaction" -> "$who さんが ${n.reaction ?: ""} でリアクションしました"; "poll" -> "投票が終わりました"; "update" -> "$who さんが投稿を編集しました"
                "status" -> "$who さんが投稿しました"; else -> "$who さんから通知があります"
            }
        }

        fun show(ctx: Context, n: Notification) {
            if (!canShow(ctx)) return
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "通知", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val body = n.status?.content?.let { androidx.core.text.HtmlCompat.fromHtml(it, 0).toString().trim() }
            val b = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_fg).setContentTitle(text(n)).setAutoCancel(true).setContentIntent(open)
            if (!body.isNullOrBlank()) b.setContentText(body.take(120))
            NotificationManagerCompat.from(ctx).notify(n.id.hashCode(), b.build())
        }
    }
}
