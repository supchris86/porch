package com.williamsfyi.porch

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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class PackagesException(message: String, val signedOut: Boolean = false) : Exception(message)

/** Notification settings. */
data class Alerts(
    val outForDelivery: Boolean = true, val delivered: Boolean = true, val delayed: Boolean = true, val found: Boolean = true,
    /** Quiet hours: notifications between [quietFrom] and [quietTo] (hours, 0-23) wait until morning. */
    val quiet: Boolean = true, val quietFrom: Int = 22, val quietTo: Int = 8,
) {
    fun isQuiet(hour: Int) = quiet && quietFrom != quietTo &&
        (if (quietFrom < quietTo) hour in quietFrom until quietTo else hour >= quietFrom || hour < quietTo)
}

/**
 * Your packages, kept in Post's Package Tracking (found in your shipping emails, followed live through 17TRACK):
 * the list, changes to it, what you haven't looked at yet, and a notification when one is found, goes out for
 * delivery, is delivered or is delayed. A copy is kept on the phone, so Porch opens instantly and works offline.
 */
object Packages {
    private const val CHANNEL = "deliveries"
    private const val PERIODIC = "porch-check"
    private const val SOON = "porch-soon"
    private val JSON_TYPE = "application/json; charset=utf-8".toMediaType()

    private lateinit var app: Context
    private val _list = MutableStateFlow<List<Pkg>>(emptyList())
    val list: StateFlow<List<Pkg>> = _list
    private val _syncing = MutableStateFlow(false)
    val syncing: StateFlow<Boolean> = _syncing
    private val _syncedAt = MutableStateFlow(0L)
    val syncedAt: StateFlow<Long> = _syncedAt
    private val _alerts = MutableStateFlow(Alerts())
    val alerts: StateFlow<Alerts> = _alerts
    /** Packages changed since you last opened them (the blue dot). */
    private val _unseen = MutableStateFlow<Set<String>>(emptySet())
    val unseen: StateFlow<Set<String>> = _unseen

    private fun prefs() = app.getSharedPreferences("packages", Context.MODE_PRIVATE)

    fun init(context: Context) {
        app = context.applicationContext
        val p = prefs()
        _list.value = parsePackages(p.getString("cache", "") ?: "")
        _syncedAt.value = p.getLong("syncedAt", 0)
        _unseen.value = p.getStringSet("unseen", emptySet())!!.toSet()
        _alerts.value = Alerts(p.getBoolean("a_ofd", true), p.getBoolean("a_del", true), p.getBoolean("a_exc", true), p.getBoolean("a_new", true),
            p.getBoolean("a_quiet", true), p.getInt("a_qfrom", 22), p.getInt("a_qto", 8))
    }

    fun setAlerts(a: Alerts) {
        _alerts.value = a
        prefs().edit().putBoolean("a_ofd", a.outForDelivery).putBoolean("a_del", a.delivered).putBoolean("a_exc", a.delayed).putBoolean("a_new", a.found)
            .putBoolean("a_quiet", a.quiet).putInt("a_qfrom", a.quietFrom).putInt("a_qto", a.quietTo).apply()
    }

    fun seen(id: String) {
        if (id !in _unseen.value) return
        _unseen.value = _unseen.value - id
        prefs().edit().putStringSet("unseen", _unseen.value).apply()
    }

    fun clear() {
        prefs().edit().remove("cache").remove("syncedAt").remove("statuses").remove("unseen").apply()
        _list.value = emptyList(); _syncedAt.value = 0; _unseen.value = emptySet()
    }

    /** list, add, update or delete on /packages/api. Returns the whole list after the change. */
    private suspend fun call(op: String, body: JSONObject? = null): List<Pkg> = withContext(Dispatchers.IO) {
        val a = Accounts.account.value ?: throw PackagesException("Sign in to Post to see your packages.", signedOut = true)
        // X-Post-Client: while Porch looks, it notifies you itself, so the Worker's Chrome/ntfy alerts step aside.
        val req = Request.Builder().url("${a.origin}/packages/api/$op").header("Authorization", "Bearer ${a.key}")
            .header("Accept", "application/json").header("X-Post-Client", "android")
        if (op == "list") req.get() else req.post((body ?: JSONObject()).toString().toRequestBody(JSON_TYPE))
        val (code, text) = try {
            Accounts.http.newCall(req.build()).execute().use { it.code to it.body?.string().orEmpty() }
        } catch (e: Exception) {
            throw PackagesException("Couldn't reach Post. Check your connection.")
        }
        if (code == 401 || code == 403) throw PackagesException("Post didn't accept Porch's sign-in. Sign in again.", signedOut = true)
        if (code !in 200..299) throw PackagesException(runCatching { JSONObject(text).optString("error") }.getOrNull()?.ifEmpty { null } ?: "Post answered $code.")
        val list = parsePackages(text)
        remember(text, list)
        list
    }

    /** Remembers the list, and which packages changed since the last look (they get the blue dot). */
    private fun remember(raw: String, list: List<Pkg>): List<Pair<Pkg, String?>> {
        val p = prefs()
        val before = p.getString("statuses", null)?.let { s -> runCatching { JSONObject(s) }.getOrNull() }
        val changed = list.mapNotNull { pk ->
            val was = before?.optString(pk.id)?.ifEmpty { null }
            if (before != null && was != pk.status) pk to was else null
        }
        val statuses = JSONObject().apply { list.forEach { put(it.id, it.status) } }
        val unseen = (_unseen.value + changed.map { it.first.id }).filter { id -> list.any { it.id == id } }.toSet()
        p.edit().putString("cache", raw).putString("statuses", statuses.toString()).putLong("syncedAt", System.currentTimeMillis())
            .putStringSet("unseen", unseen).apply()
        _list.value = list; _syncedAt.value = System.currentTimeMillis(); _unseen.value = unseen
        runCatching { Widgets.update(app) }
        return changed
    }

    suspend fun refresh(): Result<List<Pkg>> {
        _syncing.value = true
        return try { Result.success(call("list")) } catch (e: PackagesException) { Result.failure(e) } finally { _syncing.value = false }
    }

    suspend fun add(number: String, title: String, carrier: String?): Result<List<Pkg>> = runCatching {
        call("add", JSONObject().put("number", number.trim().uppercase().replace(Regex("\\s+"), "")).apply {
            if (title.isNotBlank()) put("title", title.trim())
            if (carrier != null) put("carrier", carrier)
        })
    }

    suspend fun rename(p: Pkg, title: String) = runCatching { call("update", JSONObject().put("id", p.id).put("title", title)) }
    suspend fun archive(p: Pkg, archived: Boolean) = runCatching { call("update", JSONObject().put("id", p.id).put("archived", archived)) }
    suspend fun delete(p: Pkg) = runCatching { call("delete", JSONObject().put("id", p.id)) }

    // ----- in the background -----

    /** Looks at the list and tells you what changed. The first look only remembers. */
    suspend fun check() {
        if (Accounts.account.value == null) return
        val first = !prefs().contains("statuses")
        val before = prefs().getString("statuses", null)
        val list = runCatching { call("list") }.getOrNull()
        flushHeld()
        list ?: return
        if (first) return
        val was = runCatching { JSONObject(before ?: "{}") }.getOrDefault(JSONObject())
        val a = _alerts.value
        for (p in list) {
            if (p.archived) continue
            val old = was.optString(p.id).ifEmpty { null }
            if (old == p.status) continue
            val msg = when {
                old == null && a.found -> "New package" to listOf(p.title, p.byLine).filter { it.isNotBlank() }.joinToString(" · ")
                p.status == "out_for_delivery" && a.outForDelivery -> "Out for delivery 🚚" to "${p.title} arrives today" + (p.carrierName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                p.status == "delivered" && a.delivered -> "Delivered 🎉" to "${p.title} was delivered" + (p.carrierName.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                p.status == "exception" && a.delayed -> "Delivery problem" to "${p.title}: " + (p.timeline.firstOrNull()?.what ?: "delayed")
                else -> null
            } ?: continue
            notify(p, msg.first, msg.second)
        }
    }

    private fun quietNow() = _alerts.value.isQuiet(java.time.LocalTime.now().hour)

    /** During quiet hours a notification waits (the newest per package) and is shown at the first check after. */
    private fun hold(p: Pkg, title: String, text: String) {
        val held = runCatching { JSONObject(prefs().getString("held", "{}")!!) }.getOrDefault(JSONObject())
        held.put(p.id, JSONObject().put("title", title).put("text", text))
        prefs().edit().putString("held", held.toString()).apply()
    }

    private fun flushHeld() {
        if (quietNow()) return
        val raw = prefs().getString("held", null) ?: return
        prefs().edit().remove("held").apply()
        val held = runCatching { JSONObject(raw) }.getOrNull() ?: return
        held.keys().forEach { id ->
            val p = _list.value.firstOrNull { it.id == id } ?: return@forEach
            val n = held.optJSONObject(id) ?: return@forEach
            notify(p, n.optString("title"), n.optString("text"))
        }
    }

    private fun notify(p: Pkg, title: String, text: String) {
        if (quietNow()) { hold(p, title, text); return }
        if (Build.VERSION.SDK_INT >= 33 && app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = app.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Deliveries", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "New packages, out for delivery, delivered and delays" },
        )
        val open = Intent(app, MainActivity::class.java).putExtra(MainActivity.EXTRA_PACKAGE, p.id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val n = NotificationCompat.Builder(app, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(0xFFE8743B.toInt())
            .setContentIntent(PendingIntent.getActivity(app, p.id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setAutoCancel(true)
            .build()
        // One notification per package: Delivered replaces Out for delivery.
        runCatching { NotificationManagerCompat.from(app).notify("package", p.id.hashCode(), n) }
    }

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Every 15 minutes (Android's shortest), kept across restarts. */
    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<CheckWorker>(15, TimeUnit.MINUTES).setConstraints(online).build())
    }

    fun checkSoon(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(SOON, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<CheckWorker>().setInitialDelay(5, TimeUnit.SECONDS).setConstraints(online).build())
    }

    class CheckWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
        override suspend fun doWork(): Result {
            runCatching { check() }
            return Result.success()
        }
    }
}

/** Post says new mail came in (maybe a shipping email): look again in a moment. */
class MailNudgeReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.post.porch.CHECK" && Accounts.account.value != null) Packages.checkSoon(context)
    }
}
