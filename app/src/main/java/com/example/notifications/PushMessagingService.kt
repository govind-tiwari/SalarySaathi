package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.AppNotification
import com.example.data.repository.SalarySaathiRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

/** Where a tapped notification should take the user. Keys match the FCM data payload. */
data class NotificationTarget(
  val notificationId: String?,
  val route: String,
  val companyId: String?,
  val periodKey: String?,
  val type: String? = null,
  val entityId: String? = null,
)

data class ForegroundNotificationBanner(
  val title: String,
  val body: String,
  val target: NotificationTarget,
)

object NotificationNavigation {
  const val CHANNEL_ID = "salarysaathi_events"
  const val CHANNEL_PAYROLL = "salarysaathi_payroll"
  const val CHANNEL_APPROVALS = "salarysaathi_approvals"
  const val CHANNEL_ATTENDANCE = "salarysaathi_attendance"
  const val CHANNEL_SECURITY = "salarysaathi_security"
  const val CHANNEL_LEDGER = "salarysaathi_ledger"
  const val CHANNEL_REMINDERS = "salarysaathi_reminders"

  private data class ChannelSpec(
    val id: String,
    val name: String,
    val description: String,
    val importance: Int,
  )

  private val channelSpecs: List<ChannelSpec> by lazy {
    listOf(
      ChannelSpec(
        id = CHANNEL_ID,
        name = "General & Company",
        description = "General company updates and announcements",
        importance = NotificationManager.IMPORTANCE_HIGH,
      ),
      ChannelSpec(
        id = CHANNEL_PAYROLL,
        name = "Payroll & Salaries",
        description = "Salary credited, finalized, and reversal alerts",
        importance = NotificationManager.IMPORTANCE_HIGH,
      ),
      ChannelSpec(
        id = CHANNEL_APPROVALS,
        name = "Approvals & Requests",
        description = "Expense, advance, and team approval requests",
        importance = NotificationManager.IMPORTANCE_HIGH,
      ),
      ChannelSpec(
        id = CHANNEL_ATTENDANCE,
        name = "Attendance Updates",
        description = "Attendance marking and range update notifications",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
      ),
      ChannelSpec(
        id = CHANNEL_SECURITY,
        name = "Payments & Security",
        description = "Payment alerts, bank detail changes, and account security",
        importance = NotificationManager.IMPORTANCE_HIGH,
      ),
      ChannelSpec(
        id = CHANNEL_LEDGER,
        name = "Shared Ledger",
        description = "Shared personal and business ledger updates",
        importance = NotificationManager.IMPORTANCE_HIGH,
      ),
      ChannelSpec(
        id = CHANNEL_REMINDERS,
        name = "Reminders",
        description = "Pending approvals and periodic reminders",
        importance = NotificationManager.IMPORTANCE_DEFAULT,
      ),
    )
  }

  /** Maps a notification category (or type prefix fallback) to its Android notification channel ID. */
  fun channelIdFor(category: String?, type: String?): String {
    when (category?.trim()?.uppercase()) {
      "PAYROLL" -> return CHANNEL_PAYROLL
      "EXPENSE", "ADVANCE", "TEAM" -> return CHANNEL_APPROVALS
      "ATTENDANCE" -> return CHANNEL_ATTENDANCE
      "SECURITY", "PAYMENT" -> return CHANNEL_SECURITY
      "LEDGER" -> return CHANNEL_LEDGER
      "REMINDER" -> return CHANNEL_REMINDERS
    }
    val normalizedType = type?.trim()?.uppercase().orEmpty()
    return when {
      normalizedType.startsWith("SALARY_") -> CHANNEL_PAYROLL
      normalizedType.startsWith("EXPENSE_") || normalizedType.startsWith("ADVANCE_") -> CHANNEL_APPROVALS
      normalizedType.startsWith("ATTENDANCE_") -> CHANNEL_ATTENDANCE
      normalizedType.startsWith("PAYMENT_") || normalizedType == "MEMBER_REMOVED" -> CHANNEL_SECURITY
      normalizedType.startsWith("LEDGER_") -> CHANNEL_LEDGER
      normalizedType.endsWith("_REMINDER") || normalizedType == "APPROVALS_PENDING" -> CHANNEL_REMINDERS
      else -> CHANNEL_ID
    }
  }

  internal fun notificationPriorityFor(channelId: String, rawPriority: String?): Int {
    when (rawPriority?.trim()?.lowercase()) {
      "high", "urgent", "max" -> return NotificationCompat.PRIORITY_HIGH
      "low", "min" -> return NotificationCompat.PRIORITY_LOW
      "default", "normal" -> return NotificationCompat.PRIORITY_DEFAULT
    }
    return when (channelId) {
      CHANNEL_ATTENDANCE, CHANNEL_REMINDERS -> NotificationCompat.PRIORITY_DEFAULT
      else -> NotificationCompat.PRIORITY_HIGH
    }
  }

  private val _pending = MutableStateFlow<NotificationTarget?>(null)
  val pending: StateFlow<NotificationTarget?> = _pending

  private val _foregroundBanner = MutableStateFlow<ForegroundNotificationBanner?>(null)
  val foregroundBanner: StateFlow<ForegroundNotificationBanner?> = _foregroundBanner

  @Volatile
  var isAppInForeground: Boolean = false
    private set

  fun setAppInForeground(foreground: Boolean) {
    isAppInForeground = foreground
  }

  fun showForegroundBanner(banner: ForegroundNotificationBanner) {
    _foregroundBanner.value = banner
  }

  fun consumeForegroundBanner() {
    _foregroundBanner.value = null
  }

  fun fromIntent(intent: Intent?) {
    val route = intent?.getStringExtra("route") ?: return
    _pending.value = NotificationTarget(
      notificationId = intent.getStringExtra("notificationId"),
      route = route,
      companyId = intent.getStringExtra("companyId")?.takeIf { it.isNotBlank() },
      periodKey = intent.getStringExtra("periodKey")?.takeIf { it.isNotBlank() },
      type = intent.getStringExtra("type")?.takeIf { it.isNotBlank() },
      entityId = intent.getStringExtra("entityId")?.takeIf { it.isNotBlank() },
    )
  }

  /** Opens an in-app notification the same way as a tapped push. */
  fun open(n: AppNotification) {
    _pending.value = NotificationTarget(
      notificationId = n.id,
      route = n.route,
      companyId = n.companyId.takeIf { it.isNotBlank() },
      periodKey = n.periodKey?.takeIf { it.isNotBlank() },
      type = n.type.takeIf { it.isNotBlank() },
      entityId = n.entityId.takeIf { it.isNotBlank() },
    )
  }

  fun openTarget(target: NotificationTarget) {
    _pending.value = target
  }

  fun consume() {
    _pending.value = null
  }

  fun ensureChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    channelSpecs.forEach { spec ->
      if (manager.getNotificationChannel(spec.id) == null) {
        manager.createNotificationChannel(
          NotificationChannel(spec.id, spec.name, spec.importance).apply {
            description = spec.description
          }
        )
      }
    }
  }

  /** Registers this device's FCM token for the signed-in user. Safe to call on every launch. */
  suspend fun registerCurrentToken(context: Context) {
    if (Firebase.auth.currentUser == null) return
    runCatching {
      // The last sign-out could not drop its token, so messages for that user would still reach this phone.
      if (prefs(context).getBoolean(KEY_OLD_TOKEN, false)) dropToken(context)
      val token = FirebaseMessaging.getInstance().token.await()
      SalarySaathiRepository(context).registerDeviceToken(token, appVersion(context)).getOrThrow()
    }.onFailure { Log.w("PushRegistration", "Could not register push token", it) }
  }

  /** Removes this device from the signed-in user, then drops the token so the next user gets a fresh one. */
  suspend fun unregisterCurrentToken(context: Context) {
    if (Firebase.auth.currentUser == null) return
    prefs(context).edit().putBoolean(KEY_OLD_TOKEN, true).apply()
    // Offline these calls wait for the server without an end, and sign-out must still work.
    runCatching {
      withTimeout(SIGN_OUT_STEP_MS) {
        val token = FirebaseMessaging.getInstance().token.await()
        SalarySaathiRepository(context).unregisterDeviceToken(token).getOrThrow()
      }
    }.onFailure { Log.w("PushRegistration", "Could not remove this device from the account", it) }
    runCatching {
      withTimeout(SIGN_OUT_STEP_MS) { dropToken(context) }
    }.onFailure { Log.w("PushRegistration", "Could not unregister push token", it) }
  }

  private suspend fun dropToken(context: Context) {
    FirebaseMessaging.getInstance().deleteToken().await()
    prefs(context).edit().putBoolean(KEY_OLD_TOKEN, false).apply()
  }

  private fun prefs(context: Context) = context.getSharedPreferences("push_token", Context.MODE_PRIVATE)

  private const val KEY_OLD_TOKEN = "old_token_left"
  private const val SIGN_OUT_STEP_MS = 2_000L

  internal fun appVersion(context: Context): String =
    runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "unknown"
}

/**
 * FCM shows notification messages itself while the app is in the background; this service
 * shows them while the app is in the foreground and keeps the device token up to date.
 */
class PushMessagingService : FirebaseMessagingService() {
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  override fun onNewToken(token: String) {
    if (Firebase.auth.currentUser == null) return // registered after sign-in instead
    scope.launch {
      SalarySaathiRepository(applicationContext)
        .registerDeviceToken(token, NotificationNavigation.appVersion(applicationContext))
        .onFailure { Log.w("PushMessagingService", "Token refresh upload failed", it) }
    }
  }

  override fun onMessageReceived(message: RemoteMessage) {
    val title = message.notification?.title ?: message.data["title"] ?: return
    val body = message.notification?.body ?: message.data["body"].orEmpty()
    val channelId = NotificationNavigation.channelIdFor(message.data["category"], message.data["type"])
    val priority = NotificationNavigation.notificationPriorityFor(channelId, message.data["priority"])
    NotificationNavigation.ensureChannel(this)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) {
      return // permission denied: the in-app notification panel still has the item
    }
    val intent = Intent(this, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      message.data.forEach { (k, v) -> putExtra(k, v) }
    }
    val notifId = message.data["notificationId"] ?: message.messageId ?: title
    val pending = PendingIntent.getActivity(
      this,
      notifId.hashCode(),
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
    val notification = NotificationCompat.Builder(this, channelId)
      .setSmallIcon(R.drawable.ic_notification)
      .setContentTitle(title)
      .setContentText(body)
      .setStyle(NotificationCompat.BigTextStyle().bigText(body))
      .setGroup(channelId)
      .setPriority(priority)
      .setAutoCancel(true)
      .setContentIntent(pending)
      .build()
    // Same id for the same event, so a re-delivered push replaces instead of duplicating.
    NotificationManagerCompat.from(this).notify(notifId.hashCode(), notification)
  }
}
