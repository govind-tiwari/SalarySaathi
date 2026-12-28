package com.example.notifications

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.io.IOException
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Dispatches authenticated notification hints to the optional external Node.js webhook
 * (deployed on a free host such as Render, Koyeb, or Railway) so real FCM push + in-app
 * notifications work on Firebase's free Spark plan without Cloud Functions / Blaze billing.
 *
 * Security: The client never sends notification text or recipients. The server verifies the
 * caller's Firebase Auth ID token, checks company membership/role, reads the authoritative
 * Firestore document, and dispatches notifications via Firebase Admin SDK.
 */
object NotificationWebhookClient {
  private const val TAG = "NotifyWebhook"
  private const val PLACEHOLDER_PREFIX = "MY_NOTIFICATION_"
  private val RETRY_DELAYS_MS = longArrayOf(1_000L, 2_500L)
  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  fun webhookUrlOrNull(): String? = sanitizeUrl(BuildConfig.NOTIFICATION_WEBHOOK_URL)

  fun isConfigured(): Boolean = webhookUrlOrNull() != null

  internal fun sanitizeUrl(raw: String?): String? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isBlank() || trimmed.startsWith(PLACEHOLDER_PREFIX) || trimmed.equals("null", ignoreCase = true)) {
      return null
    }
    return if (trimmed.startsWith("https://", ignoreCase = true)) trimmed.trimEnd('/') else null
  }

  /**
   * Non-blocking, best-effort webhook trigger called right after a Firestore write succeeds.
   * No-ops cleanly in local tests or whenever NOTIFICATION_WEBHOOK_URL is not configured.
   */
  fun notifyAsync(
    ownerUid: String,
    companyId: String,
    kind: String,
    docId: String,
    created: Boolean = false,
    beforeStatus: String? = null,
    beforeNetPayable: Double? = null,
    eventId: String? = null,
    beforeAttendanceStatus: String? = null,
    beforeRangeAuditId: String? = null,
    beforeOvertimeHours: Double? = null,
    beforePay: Map<String, Any>? = null,
    cancelled: Boolean = false,
  ) {
    val baseUrl = webhookUrlOrNull() ?: return
    if (ownerUid.isBlank() || companyId.isBlank() || docId.isBlank()) return

    scope.launch {
      runCatching {
        val token = Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
        if (token.isNullOrBlank()) return@runCatching

        val payload = JSONObject().apply {
          put("ownerUid", ownerUid)
          put("companyId", companyId)
          put("kind", kind)
          put("docId", docId)
          put("created", created)
          beforeStatus?.let { put("beforeStatus", it) }
          beforeNetPayable?.let { put("beforeNetPayable", it) }
          beforeAttendanceStatus?.let { put("beforeAttendanceStatus", it) }
          beforeRangeAuditId?.let { put("beforeRangeAuditId", it) }
          beforeOvertimeHours?.let { put("beforeOvertimeHours", it) }
          beforePay?.let { put("beforePay", JSONObject(it)) }
          if (cancelled) put("cancelled", true)
          eventId?.let { put("eventId", it) }
        }

        postPayload(baseUrl, token, payload, "$kind/$docId")
      }.onFailure { err ->
        Log.w(TAG, "Webhook dispatch skipped/failed for $kind/$docId", err)
      }
    }
  }

  /**
   * Triggers server-verified notification dispatch for a Shared Personal or Business Ledger event.
   * Sends only opaque IDs; the backend reads the authoritative audit event and relationship.
   */
  fun notifyLedgerAsync(relationshipId: String, auditEventId: String) {
    val baseUrl = webhookUrlOrNull() ?: return
    if (relationshipId.isBlank() || auditEventId.isBlank()) return

    scope.launch {
      runCatching {
        val token = Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
        if (token.isNullOrBlank()) return@runCatching
        val payload = JSONObject().apply {
          put("kind", "ledger_audit_events")
          put("relationshipId", relationshipId)
          put("auditEventId", auditEventId)
        }
        postPayload(baseUrl, token, payload, "ledger/$relationshipId/$auditEventId")
      }.onFailure { err ->
        Log.w(TAG, "Ledger webhook dispatch skipped/failed for $relationshipId/$auditEventId", err)
      }
    }
  }

  private suspend fun postPayload(baseUrl: String, token: String, payload: JSONObject, label: String) {
    val maxAttempts = RETRY_DELAYS_MS.size + 1
    for (attempt in 1..maxAttempts) {
      val conn = (URL("$baseUrl/api/notify").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 8_000
        readTimeout = 12_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Authorization", "Bearer $token")
      }
      var shouldRetry = false
      try {
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
          writer.write(payload.toString())
        }
        val code = conn.responseCode
        if (code in 200..299) {
          return
        }
        shouldRetry = (code == 429 || code in 500..599) && attempt < maxAttempts
        if (!shouldRetry) {
          Log.w(TAG, "Webhook returned HTTP $code for $label (attempt $attempt/$maxAttempts)")
          return
        }
        Log.w(TAG, "Webhook transient HTTP $code for $label (attempt $attempt/$maxAttempts), retrying")
      } catch (e: IOException) {
        shouldRetry = attempt < maxAttempts
        if (!shouldRetry) {
          Log.w(TAG, "Webhook I/O failure for $label (attempt $attempt/$maxAttempts)", e)
          return
        }
        Log.w(TAG, "Webhook transient I/O failure for $label (attempt $attempt/$maxAttempts), retrying", e)
      } finally {
        conn.disconnect()
      }
      if (shouldRetry) {
        delay(RETRY_DELAYS_MS[attempt - 1])
      }
    }
  }
}
