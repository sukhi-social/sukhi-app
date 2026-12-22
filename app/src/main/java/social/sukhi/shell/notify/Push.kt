package social.sukhi.shell.notify

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.unifiedpush.android.connector.FailedReason
import org.unifiedpush.android.connector.PushService
import org.unifiedpush.android.connector.UnifiedPush
import org.unifiedpush.android.connector.data.PushEndpoint
import org.unifiedpush.android.connector.data.PushMessage
import social.sukhi.shell.MainActivity
import social.sukhi.shell.R
import social.sukhi.shell.data.*

/*
 * Pushes through UnifiedPush: a distributor app on the phone (ntfy and the like) keeps the one
 * connection, and the server sends Web Push (RFC 8291) to the endpoint it hands us. Each saved
 * account is its own UnifiedPush "instance" (its id), so each gets its own endpoint and keys.
 *
 * The server only ever pushes replies and follow requests, and only who and what kind: the words
 * wait in the app. So a push is shown from its payload alone, with no network call.
 * Everything else still arrives through the 15-minute check (Poller).
 */
object Push {
    const val EXTRA_ACCOUNT = "social.sukhi.shell.push.account"

    fun distributors(ctx: Context): List<String> = runCatching { UnifiedPush.getDistributors(ctx) }.getOrDefault(emptyList())
    fun current(ctx: Context): String? = runCatching { UnifiedPush.getAckDistributor(ctx) }.getOrNull()
    fun label(ctx: Context, pkg: String): String = runCatching {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    /** Pick the distributor (the system may ask which one) and register every account. */
    fun start(activity: Activity, vapid: String, accounts: List<SavedAccount>, done: (Boolean) -> Unit) {
        UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { ok ->
            if (ok) register(activity, vapid, accounts)
            done(ok)
        }
    }

    /** Register again, as the library asks on each start, in case the distributor changed. */
    fun refresh(ctx: Context, vapid: String, accounts: List<SavedAccount>) {
        if (current(ctx) != null) register(ctx, vapid, accounts)
    }

    private fun register(ctx: Context, vapid: String, accounts: List<SavedAccount>) {
        accounts.forEach { a -> runCatching { UnifiedPush.register(ctx, a.key, "sukhi ${a.handle}", vapid) } }
    }

    /** The distributor drops the endpoint; the server stops when its push service says 404/410. */
    fun forget(ctx: Context, accountId: String) { runCatching { UnifiedPush.unregister(ctx, accountId) } }

    fun stop(ctx: Context) { runCatching { UnifiedPush.removeDistributor(ctx) } }

    private const val CHANNEL = "push"

    /** A knock: who, and whether it is a reply or a follow request. Tapping opens the notifications. */
    fun show(ctx: Context, accountId: String, notifId: String, type: String, from: String?, multi: String?, said: String? = null) {
        if (!Poller.canShow(ctx)) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, "返信とフォローのリクエスト", NotificationManager.IMPORTANCE_DEFAULT))
        val who = from?.let { "@$it さん" } ?: "だれか"
        val title = when {
            // another server (Mastodon and the like) sends its own sentence, and no handle
            from == null && said != null -> said
            type == "follow_request" -> "${who}がフォローをリクエストしました"
            else -> "${who}から返信があります"
        }
        val open = PendingIntent.getActivity(
            ctx, notifId.hashCode(),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra(EXTRA_ACCOUNT, accountId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_fg).setContentTitle(title).setAutoCancel(true).setContentIntent(open)
            .setOnlyAlertOnce(true)
        if (multi != null) b.setSubText(multi)
        // the same number the 15-minute check would use, so the two never stack.
        NotificationManagerCompat.from(ctx).notify(notifId.hashCode(), b.build())
    }
}

/** Where the distributor hands us endpoints and messages. Declared in the manifest (not exported). */
class PushReceiver : PushService() {
    override fun onNewEndpoint(endpoint: PushEndpoint, instance: String) {
        val keys = endpoint.pubKeySet ?: return // the server encrypts to these; without them it can't send
        val store = Store(applicationContext)
        val old = store.pushEndpoint(instance)
        val same = old != null && old.url == endpoint.url && old.p256dh == keys.pubKey && old.auth == keys.auth
        if (!same) store.keepPushEndpoint(instance, PushTarget(endpoint.url, keys.pubKey, keys.auth))
        if (!same || old?.sent != true) PushSync.enqueue(applicationContext, instance)
    }

    override fun onMessage(message: PushMessage, instance: String) {
        if (!message.decrypted) return
        val store = Store(applicationContext)
        if (!store.notifyEnabled || !store.pushOn) return
        val accounts = store.accounts
        val me = accounts.firstOrNull { it.key == instance } ?: return // signed out since
        val o = runCatching { Json.parseToJsonElement(message.content.decodeToString()).jsonObject }.getOrNull() ?: return
        fun kotlinx.serialization.json.JsonObject.s(k: String) = (this[k] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val multi = if (accounts.size > 1) me.handle else null
        if (me.kind == MISSKEY) {
            // Misskey: {type: "notification", body: <the notification>}; other types (read marks and such) say nothing
            if (o.s("type") != "notification") return
            val b = o["body"] as? kotlinx.serialization.json.JsonObject ?: return
            val id = b.s("id") ?: return
            // the same calm rule as sukhi's: only replies and follow requests knock
            val type = when (b.s("type")) { "mention", "reply", "quote" -> "mention"; "receiveFollowRequest" -> "follow_request"; else -> return }
            val u = b["user"] as? kotlinx.serialization.json.JsonObject
            val from = u?.s("username")?.let { n -> u.s("host")?.let { "$n@$it" } ?: n }
            Push.show(applicationContext, me.key, id, type, from, multi)
            store.markPushShown(me.key, id)
            return
        }
        if (me.kind == HACKERSPUB) {
            // Hackers' Pub: {title, body, data: {notificationId, type, actorHandle, …}}; the same calm rule, replies only
            val d = o["data"] as? kotlinx.serialization.json.JsonObject ?: return
            if (d.s("type") !in setOf("mention", "reply", "quote")) return
            val id = d.s("notificationId") ?: return // the same uuid the list goes by
            Push.show(applicationContext, me.key, id, "mention", d.s("actorHandle")?.removePrefix("@"), multi)
            store.markPushShown(me.key, id)
            return
        }
        val id = o.s("notification_id") ?: return
        val type = o.s("notification_type") ?: return
        Push.show(applicationContext, me.key, id, type, o.s("from"), multi, o.s("title"))
        store.markPushShown(me.key, id)
    }

    override fun onRegistrationFailed(reason: FailedReason, instance: String) {
        // Nothing to do here: the next start registers again.
    }

    override fun onUnregistered(instance: String) {
        Store(applicationContext).keepPushEndpoint(instance, null)
    }
}

/** Tells the server about an account's endpoint. Not urgent, so it waits for the network. */
class PushSync(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result {
        val id = inputData.getString("account") ?: return Result.success()
        val store = Store(applicationContext)
        val a = store.accounts.firstOrNull { it.key == id } ?: return Result.success()
        val t = store.pushEndpoint(id) ?: return Result.success()
        if (t.sent) return Result.success()
        return try {
            Api.of(store, a.token, a.origin, a.kind).pushSubscribe(t.url, t.p256dh, t.auth)
            // only if it is still the same endpoint: a newer one may have come meanwhile
            if (store.pushEndpoint(id)?.url == t.url) store.keepPushEndpoint(id, t.copy(sent = true))
            Result.success()
        } catch (e: ApiException) {
            if (e.code in 400..499 && e.code != 429) Result.success() else Result.retry()
        } catch (e: Exception) { Result.retry() }
    }

    companion object {
        fun enqueue(ctx: Context, accountId: String) {
            val req = OneTimeWorkRequestBuilder<PushSync>()
                .setInputData(workDataOf("account" to accountId))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork("sukhi-push-$accountId", ExistingWorkPolicy.REPLACE, req)
        }
    }
}
