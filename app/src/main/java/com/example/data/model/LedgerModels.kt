package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

enum class LedgerScopeType {
  COMPANY,
  PERSONAL,
}

enum class LedgerDirection {
  /** Money given by the relationship creator to the contact. */
  GIVEN,

  /** Money received by the relationship creator from the contact. */
  RECEIVED,
}

enum class LedgerEntryType {
  ENTRY,
  REVERSAL,
}

enum class LedgerShareStatus {
  PRIVATE,
  INVITED,
  CONNECTED,
  REVOKED,
}

enum class LedgerRelationshipLabel(val label: String) {
  CUSTOMER("Customer"),
  SUPPLIER("Supplier"),
  EMPLOYEE("Employee"),
  PARTNER("Partner"),
  PERSONAL("Personal"),
  OTHER("Other"),
}

enum class PredefinedLedgerCategory(val id: String, val displayName: String) {
  TRAVEL("travel", "Travel"),
  FOOD("food", "Food"),
  FUEL("fuel", "Fuel"),
  SHOPPING("shopping", "Shopping"),
  MEDICAL("medical", "Medical"),
  SALARY("salary", "Salary"),
  ADVANCE("advance", "Advance"),
  OTHER("other", "Other"),
}

/** Unified category option shown in entry creation sheets (predefined + scoped custom). */
data class LedgerCategoryOption(
  val id: String,
  val name: String,
  val isCustom: Boolean,
)

@Keep
@IgnoreExtraProperties
data class LedgerCategory(
  @DocumentId val id: String = "",
  val ownerUid: String = "",
  val scopeType: String = LedgerScopeType.PERSONAL.name,
  val companyId: String? = null,
  val name: String = "",
  val slug: String = "",
  val createdAt: Timestamp? = null,
) {
  fun toCreateMap(): Map<String, Any> = buildMap {
    put("ownerUid", ownerUid)
    put("scopeType", scopeType)
    if (!companyId.isNullOrBlank()) put("companyId", companyId)
    put("name", name.trim())
    put("slug", slug)
    put("createdAt", FieldValue.serverTimestamp())
  }
}

@Keep
@IgnoreExtraProperties
data class LedgerRelationship(
  @DocumentId val id: String = "",
  val ownerUid: String = "",
  val scopeType: String = LedgerScopeType.PERSONAL.name,
  val companyId: String? = null,
  val ownerDisplayName: String = "",
  val contactName: String = "",
  val contactMobile: String = "",
  val contactMobileNormalized: String = "",
  val contactEmail: String? = null,
  val contactEmailNormalized: String? = null,
  val pendingEmail: String? = null,
  val relationshipLabel: String = LedgerRelationshipLabel.PERSONAL.name,
  val linkedEmployeeId: String? = null,
  val shareStatus: String = LedgerShareStatus.PRIVATE.name,
  val activeInviteCode: String? = null,
  val linkedUid: String? = null,
  val linkedEmail: String? = null,
  val linkedAt: Timestamp? = null,
  val totalGivenPaise: Long = 0L,
  val totalReceivedPaise: Long = 0L,
  val netPaise: Long = 0L,
  val entryCount: Long = 0L,
  val createdAt: Timestamp? = null,
  val updatedAt: Timestamp? = null,
) {
  fun toCreateMap(): Map<String, Any> = buildMap {
    put("ownerUid", ownerUid)
    put("scopeType", scopeType)
    if (!companyId.isNullOrBlank()) put("companyId", companyId)
    put("ownerDisplayName", ownerDisplayName.trim().take(120))
    put("contactName", contactName.trim().take(120))
    put("contactMobile", contactMobile.trim().take(24))
    put("contactMobileNormalized", contactMobileNormalized.take(20))
    if (!contactEmail.isNullOrBlank()) put("contactEmail", contactEmail.trim().take(150))
    if (!contactEmailNormalized.isNullOrBlank()) put("contactEmailNormalized", contactEmailNormalized.take(150))
    put("relationshipLabel", relationshipLabel)
    if (!linkedEmployeeId.isNullOrBlank()) put("linkedEmployeeId", linkedEmployeeId)
    put("shareStatus", LedgerShareStatus.PRIVATE.name)
    put("totalGivenPaise", 0L)
    put("totalReceivedPaise", 0L)
    put("netPaise", 0L)
    put("entryCount", 0L)
    put("createdAt", FieldValue.serverTimestamp())
    put("updatedAt", FieldValue.serverTimestamp())
  }
}

@Keep
@IgnoreExtraProperties
data class LedgerEntry(
  @DocumentId val id: String = "",
  val relationshipId: String = "",
  val ownerUid: String = "",
  val entryType: String = LedgerEntryType.ENTRY.name,
  val direction: String = LedgerDirection.GIVEN.name,
  val amountPaise: Long = 0L,
  val categoryId: String = PredefinedLedgerCategory.OTHER.id,
  val categoryName: String = PredefinedLedgerCategory.OTHER.displayName,
  val date: String = "",
  val note: String? = null,
  val createdByUid: String = "",
  val createdByName: String = "",
  val reversesEntryId: String? = null,
  val reversedByEntryId: String? = null,
  val reversalReason: String? = null,
  val reversedAt: Timestamp? = null,
  val createdAt: Timestamp? = null,
) {
  val isReversal: Boolean get() = entryType == LedgerEntryType.REVERSAL.name
  val isReversed: Boolean get() = !reversedByEntryId.isNullOrBlank()

  fun toCreateMap(): Map<String, Any> = buildMap {
    put("relationshipId", relationshipId)
    put("ownerUid", ownerUid)
    put("entryType", entryType)
    put("direction", direction)
    put("amountPaise", amountPaise)
    put("categoryId", categoryId.take(80))
    put("categoryName", categoryName.trim().take(60))
    put("date", date.take(20))
    if (!note.isNullOrBlank()) put("note", note.trim().take(300))
    put("createdByUid", createdByUid)
    put("createdByName", createdByName.trim().take(120))
    if (!reversesEntryId.isNullOrBlank()) put("reversesEntryId", reversesEntryId)
    if (!reversalReason.isNullOrBlank()) put("reversalReason", reversalReason.trim().take(300))
    put("createdAt", FieldValue.serverTimestamp())
  }
}

@Keep
@IgnoreExtraProperties
data class LedgerAuditEvent(
  @DocumentId val id: String = "",
  val relationshipId: String = "",
  val actorUid: String = "",
  val actorName: String = "",
  val action: String = "",
  val summary: String = "",
  val createdAt: Timestamp? = null,
) {
  fun toCreateMap(): Map<String, Any> = mapOf(
    "relationshipId" to relationshipId,
    "actorUid" to actorUid,
    "actorName" to actorName.trim().take(120).ifBlank { "User" },
    "action" to action.take(60),
    "summary" to summary.trim().take(500),
    "createdAt" to FieldValue.serverTimestamp(),
  )
}

@Keep
@IgnoreExtraProperties
data class LedgerInvite(
  @DocumentId val id: String = "",
  val inviteCode: String = "",
  val ownerUid: String = "",
  val relationshipId: String = "",
  val ownerDisplayName: String = "",
  val contactName: String = "",
  val scopeType: String = LedgerScopeType.PERSONAL.name,
  val status: String = "OPEN",
  val claimedByUid: String? = null,
  val claimedAt: Timestamp? = null,
  val expiresAt: Timestamp? = null,
  val createdAt: Timestamp? = null,
  val updatedAt: Timestamp? = null,
) {
  fun toCreateMap(expiresAtTimestamp: Timestamp): Map<String, Any> = mapOf(
    "inviteCode" to inviteCode,
    "ownerUid" to ownerUid,
    "relationshipId" to relationshipId,
    "ownerDisplayName" to ownerDisplayName.trim().take(120),
    "contactName" to contactName.trim().take(120),
    "scopeType" to scopeType,
    "status" to "OPEN",
    "expiresAt" to expiresAtTimestamp,
    "createdAt" to FieldValue.serverTimestamp(),
    "updatedAt" to FieldValue.serverTimestamp(),
  )
}
