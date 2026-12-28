package com.example.data.repository

import com.example.data.model.LedgerAuditEvent
import com.example.data.model.LedgerCategory
import com.example.data.model.LedgerDirection
import com.example.data.model.LedgerEntry
import com.example.data.model.LedgerEntryType
import com.example.data.model.LedgerInvite
import com.example.data.model.LedgerRelationship
import com.example.data.model.LedgerRelationshipLabel
import com.example.data.model.LedgerScopeType
import com.example.data.model.LedgerShareStatus
import com.example.data.remote.OperationType
import com.example.data.remote.handleFirestoreError
import com.example.domain.LedgerCalculator
import com.example.notifications.NotificationWebhookClient
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Date
import java.util.Locale

class LedgerRepository(
  private val db: FirebaseFirestore,
  private val auth: FirebaseAuth,
) {
  private val relationshipsCol get() = db.collection("ledger_relationships")
  private val invitesCol get() = db.collection("ledger_invites")

  private fun entriesCol(relationshipId: String) =
    relationshipsCol.document(relationshipId).collection("entries")

  private fun auditCol(relationshipId: String) =
    relationshipsCol.document(relationshipId).collection("audit_events")

  private fun personalCategoriesCol(uid: String) =
    db.collection("users").document(uid).collection("ledger_categories")

  private fun companyCategoriesCol(ownerUid: String, companyId: String) =
    db.collection("users").document(ownerUid).collection("companies")
      .document(companyId).collection("ledger_categories")

  private fun requireUserId(): String =
    auth.currentUser?.uid?.takeIf { it.isNotBlank() }
      ?: throw IllegalStateException("Please sign in to access your ledger.")

  private fun currentDisplayName(): String {
    val user = auth.currentUser
    return user?.displayName?.trim()?.takeIf { it.isNotEmpty() }
      ?: user?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
      ?: "User"
  }

  private fun verifiedEmail(): String? {
    val user = auth.currentUser ?: return null
    if (!user.isEmailVerified) return null
    return LedgerCalculator.normalizeEmail(user.email)
  }

  private fun DocumentSnapshot.toRelationship(): LedgerRelationship? {
    val data = getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    return LedgerRelationship(
      id = id,
      ownerUid = data["ownerUid"] as? String ?: return null,
      scopeType = data["scopeType"] as? String ?: LedgerScopeType.PERSONAL.name,
      companyId = data["companyId"] as? String,
      ownerDisplayName = data["ownerDisplayName"] as? String ?: "",
      contactName = data["contactName"] as? String ?: "",
      contactMobile = data["contactMobile"] as? String ?: "",
      contactMobileNormalized = data["contactMobileNormalized"] as? String ?: "",
      contactEmail = data["contactEmail"] as? String,
      contactEmailNormalized = data["contactEmailNormalized"] as? String,
      pendingEmail = data["pendingEmail"] as? String,
      relationshipLabel = data["relationshipLabel"] as? String ?: LedgerRelationshipLabel.PERSONAL.name,
      linkedEmployeeId = data["linkedEmployeeId"] as? String,
      shareStatus = data["shareStatus"] as? String ?: LedgerShareStatus.PRIVATE.name,
      activeInviteCode = data["activeInviteCode"] as? String,
      linkedUid = data["linkedUid"] as? String,
      linkedEmail = data["linkedEmail"] as? String,
      linkedAt = data["linkedAt"] as? Timestamp,
      totalGivenPaise = (data["totalGivenPaise"] as? Number)?.toLong() ?: 0L,
      totalReceivedPaise = (data["totalReceivedPaise"] as? Number)?.toLong() ?: 0L,
      netPaise = (data["netPaise"] as? Number)?.toLong() ?: 0L,
      entryCount = (data["entryCount"] as? Number)?.toLong() ?: 0L,
      createdAt = data["createdAt"] as? Timestamp,
      updatedAt = data["updatedAt"] as? Timestamp,
    )
  }

  private fun DocumentSnapshot.toEntry(): LedgerEntry? {
    val data = getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    return LedgerEntry(
      id = id,
      relationshipId = data["relationshipId"] as? String ?: return null,
      ownerUid = data["ownerUid"] as? String ?: return null,
      entryType = data["entryType"] as? String ?: LedgerEntryType.ENTRY.name,
      direction = data["direction"] as? String ?: LedgerDirection.GIVEN.name,
      amountPaise = (data["amountPaise"] as? Number)?.toLong() ?: 0L,
      categoryId = data["categoryId"] as? String ?: "other",
      categoryName = data["categoryName"] as? String ?: "Other",
      date = data["date"] as? String ?: "",
      note = data["note"] as? String,
      createdByUid = data["createdByUid"] as? String ?: "",
      createdByName = data["createdByName"] as? String ?: "",
      reversesEntryId = data["reversesEntryId"] as? String,
      reversedByEntryId = data["reversedByEntryId"] as? String,
      reversalReason = data["reversalReason"] as? String,
      reversedAt = data["reversedAt"] as? Timestamp,
      createdAt = data["createdAt"] as? Timestamp,
    )
  }

  private fun DocumentSnapshot.toAuditEvent(): LedgerAuditEvent? {
    val data = getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    return LedgerAuditEvent(
      id = id,
      relationshipId = data["relationshipId"] as? String ?: return null,
      actorUid = data["actorUid"] as? String ?: "",
      actorName = data["actorName"] as? String ?: "",
      action = data["action"] as? String ?: "",
      summary = data["summary"] as? String ?: "",
      createdAt = data["createdAt"] as? Timestamp,
    )
  }

  private fun DocumentSnapshot.toCategory(): LedgerCategory? {
    val data = getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    return LedgerCategory(
      id = id,
      ownerUid = data["ownerUid"] as? String ?: return null,
      scopeType = data["scopeType"] as? String ?: LedgerScopeType.PERSONAL.name,
      companyId = data["companyId"] as? String,
      name = data["name"] as? String ?: return null,
      slug = data["slug"] as? String ?: id,
      createdAt = data["createdAt"] as? Timestamp,
    )
  }

  private fun DocumentSnapshot.toInvite(): LedgerInvite? {
    val data = getData(DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) ?: return null
    return LedgerInvite(
      id = id,
      inviteCode = data["inviteCode"] as? String ?: id,
      ownerUid = data["ownerUid"] as? String ?: return null,
      relationshipId = data["relationshipId"] as? String ?: return null,
      ownerDisplayName = data["ownerDisplayName"] as? String ?: "",
      contactName = data["contactName"] as? String ?: "",
      scopeType = data["scopeType"] as? String ?: LedgerScopeType.PERSONAL.name,
      status = data["status"] as? String ?: "OPEN",
      claimedByUid = data["claimedByUid"] as? String,
      claimedAt = data["claimedAt"] as? Timestamp,
      expiresAt = data["expiresAt"] as? Timestamp,
      createdAt = data["createdAt"] as? Timestamp,
      updatedAt = data["updatedAt"] as? Timestamp,
    )
  }

  /** Observes all ledger relationships owned by the signed-in user (both personal and owned companies). */
  fun observeOwnedRelationships(uid: String): Flow<List<LedgerRelationship>> = callbackFlow {
    if (uid.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg: ListenerRegistration = relationshipsCol
      .whereEqualTo("ownerUid", uid)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, relationshipsCol.path)
          close(error)
          return@addSnapshotListener
        }
        val items = snap?.documents.orEmpty().mapNotNull { it.toRelationship() }
          .sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
        trySend(items)
      }
    awaitClose { reg.remove() }
  }

  /** Observes ledger relationships explicitly accepted by the signed-in user as the recipient. */
  fun observeSharedWithMe(uid: String): Flow<List<LedgerRelationship>> = callbackFlow {
    if (uid.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg: ListenerRegistration = relationshipsCol
      .whereEqualTo("linkedUid", uid)
      .whereEqualTo("shareStatus", LedgerShareStatus.CONNECTED.name)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, relationshipsCol.path)
          close(error)
          return@addSnapshotListener
        }
        val items = snap?.documents.orEmpty().mapNotNull { it.toRelationship() }
          .sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
        trySend(items)
      }
    awaitClose { reg.remove() }
  }

  /** Observes verified-email invitations waiting for explicit recipient consent (no entries exposed yet). */
  fun observePendingEmailInvites(uid: String): Flow<List<LedgerRelationship>> = callbackFlow {
    val email = verifiedEmail()
    if (uid.isBlank() || email.isNullOrBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg: ListenerRegistration = relationshipsCol
      .whereEqualTo("pendingEmail", email)
      .whereEqualTo("shareStatus", LedgerShareStatus.INVITED.name)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, relationshipsCol.path)
          // Fail softly so an unverified/token edge case doesn't crash owned ledgers
          trySend(emptyList())
          return@addSnapshotListener
        }
        val items = snap?.documents.orEmpty().mapNotNull { it.toRelationship() }
          .filter { it.ownerUid != uid }
          .sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
        trySend(items)
      }
    awaitClose { reg.remove() }
  }

  fun observeEntries(relationshipId: String): Flow<List<LedgerEntry>> = callbackFlow {
    if (relationshipId.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg = entriesCol(relationshipId)
      .orderBy("createdAt", Query.Direction.DESCENDING)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, entriesCol(relationshipId).path)
          close(error)
          return@addSnapshotListener
        }
        val list = snap?.documents.orEmpty().mapNotNull { it.toEntry() }
          .sortedWith(compareByDescending<LedgerEntry> { it.date }.thenByDescending { it.createdAt?.toDate()?.time ?: 0L })
        trySend(list)
      }
    awaitClose { reg.remove() }
  }

  fun observeAuditEvents(relationshipId: String): Flow<List<LedgerAuditEvent>> = callbackFlow {
    if (relationshipId.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg = auditCol(relationshipId)
      .orderBy("createdAt", Query.Direction.DESCENDING)
      .limit(100)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, auditCol(relationshipId).path)
          trySend(emptyList())
          return@addSnapshotListener
        }
        trySend(snap?.documents.orEmpty().mapNotNull { it.toAuditEvent() })
      }
    awaitClose { reg.remove() }
  }

  fun observePersonalCategories(uid: String): Flow<List<LedgerCategory>> = callbackFlow {
    if (uid.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg = personalCategoriesCol(uid)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, personalCategoriesCol(uid).path)
          trySend(emptyList())
          return@addSnapshotListener
        }
        trySend(snap?.documents.orEmpty().mapNotNull { it.toCategory() })
      }
    awaitClose { reg.remove() }
  }

  fun observeCompanyCategories(ownerUid: String, companyId: String): Flow<List<LedgerCategory>> = callbackFlow {
    if (ownerUid.isBlank() || companyId.isBlank()) {
      trySend(emptyList())
      awaitClose {}
      return@callbackFlow
    }
    val reg = companyCategoriesCol(ownerUid, companyId)
      .addSnapshotListener { snap, error ->
        if (error != null) {
          handleFirestoreError(error, OperationType.LIST, companyCategoriesCol(ownerUid, companyId).path)
          trySend(emptyList())
          return@addSnapshotListener
        }
        trySend(snap?.documents.orEmpty().mapNotNull { it.toCategory() })
      }
    awaitClose { reg.remove() }
  }

  /** Creates a new Ledger contact relationship (no account required on the other person's side). */
  suspend fun createContact(
    scopeType: LedgerScopeType,
    companyId: String?,
    ownerDisplayName: String,
    contactName: String,
    contactMobile: String,
    contactEmail: String?,
    relationshipLabel: LedgerRelationshipLabel,
    linkedEmployeeId: String? = null,
    linkedStaffUid: String? = null,
    linkedStaffEmail: String? = null,
  ): Result<String> = runSafely(OperationType.CREATE, relationshipsCol.path) {
    val uid = requireUserId()
    val cleanName = contactName.trim()
    require(cleanName.length in 1..120) { "Enter a valid name." }
    val cleanMobile = contactMobile.trim()
    val normMobile = LedgerCalculator.normalizeMobile(cleanMobile)
    require(normMobile.length in 5..20) { "Enter a valid mobile number." }
    val cleanEmail = contactEmail?.trim()?.takeIf { it.isNotEmpty() }
    if (cleanEmail != null) {
      require(LedgerCalculator.isValidEmail(cleanEmail)) { "Enter a valid email address." }
    }
    if (scopeType == LedgerScopeType.COMPANY) {
      require(!companyId.isNullOrBlank()) { "Select a company first." }
    }

    val relRef = relationshipsCol.document()
    val cleanEmpId = linkedEmployeeId?.takeIf { it.isNotBlank() }
    val model = LedgerRelationship(
      id = relRef.id,
      ownerUid = uid,
      scopeType = scopeType.name,
      companyId = if (scopeType == LedgerScopeType.COMPANY) companyId else null,
      ownerDisplayName = ownerDisplayName.trim().ifBlank { currentDisplayName() }.take(120),
      contactName = cleanName,
      contactMobile = cleanMobile.take(24),
      contactMobileNormalized = normMobile,
      contactEmail = cleanEmail,
      contactEmailNormalized = LedgerCalculator.normalizeEmail(cleanEmail),
      relationshipLabel = relationshipLabel.name,
      linkedEmployeeId = cleanEmpId,
      shareStatus = LedgerShareStatus.PRIVATE.name,
    )
    val auditRef = auditCol(relRef.id).document()
    val batch = db.batch()
    batch.set(relRef, model.toCreateMap())
    batch.set(
      auditRef,
      LedgerAuditEvent(
        relationshipId = relRef.id,
        actorUid = uid,
        actorName = currentDisplayName(),
        action = "CONTACT_CREATED",
        summary = "Added $cleanName (${relationshipLabel.label.lowercase(Locale.ROOT)})",
      ).toCreateMap(),
    )
    batch.commit().await()

    val cleanStaffUid = linkedStaffUid?.takeIf { it.isNotBlank() }
    if (scopeType == LedgerScopeType.COMPANY && !companyId.isNullOrBlank() && cleanEmpId != null && cleanStaffUid != null) {
      runCatching {
        val updates = mutableMapOf<String, Any>(
          "shareStatus" to LedgerShareStatus.CONNECTED.name,
          "linkedUid" to cleanStaffUid,
          "linkedEmployeeId" to cleanEmpId,
          "linkedAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        LedgerCalculator.normalizeEmail(linkedStaffEmail)?.let { updates["linkedEmail"] = it }
        val linkAuditRef = auditCol(relRef.id).document()
        val linkBatch = db.batch()
        linkBatch.update(relRef, updates)
        linkBatch.set(
          linkAuditRef,
          LedgerAuditEvent(
            relationshipId = relRef.id,
            actorUid = uid,
            actorName = currentDisplayName(),
            action = "EMPLOYEE_LINKED",
            summary = "Linked $cleanName to their approved company account",
          ).toCreateMap(),
        )
        linkBatch.commit().await()
      }.onFailure { err ->
        if (err is CancellationException) throw err
        handleFirestoreError(err, OperationType.UPDATE, relRef.path)
      }
    }

    NotificationWebhookClient.notifyLedgerAsync(relRef.id, auditRef.id)
    relRef.id
  }

  /** Creates a custom category strictly scoped to a company OR personal account. */
  suspend fun createCustomCategory(
    scopeType: LedgerScopeType,
    companyId: String?,
    name: String,
    existingCustom: List<LedgerCategory>,
  ): Result<LedgerCategory> = runSafely(OperationType.CREATE, "ledger_categories") {
    val uid = requireUserId()
    val cleanName = name.trim().replace(Regex("\\s+"), " ")
    require(cleanName.length in 1..40) { "Category name must be between 1 and 40 characters." }
    require(!LedgerCalculator.isDuplicateCategory(cleanName, existingCustom)) {
      "\"$cleanName\" already exists."
    }
    val slug = LedgerCalculator.normalizeCategorySlug(cleanName)
    require(slug.isNotBlank()) { "Use letters or numbers in the category name." }
    val col = if (scopeType == LedgerScopeType.COMPANY) {
      require(!companyId.isNullOrBlank()) { "Select a company first." }
      companyCategoriesCol(uid, companyId)
    } else {
      personalCategoriesCol(uid)
    }
    val docRef = col.document(slug)
    val category = LedgerCategory(
      id = slug,
      ownerUid = uid,
      scopeType = scopeType.name,
      companyId = if (scopeType == LedgerScopeType.COMPANY) companyId else null,
      name = cleanName,
      slug = slug,
    )
    docRef.set(category.toCreateMap()).await()
    category
  }

  /**
   * Records a new immutable financial entry inside an atomic transaction.
   * Uses [clientRequestId] as the document ID so retries/double-taps cannot duplicate money entries.
   */
  suspend fun addEntry(
    relationshipId: String,
    direction: LedgerDirection,
    amountPaise: Long,
    categoryId: String,
    categoryName: String,
    date: String,
    note: String?,
    clientRequestId: String = LedgerCalculator.generateRequestId(),
  ): Result<String> = runSafely(OperationType.CREATE, entriesCol(relationshipId).path) {
    val uid = requireUserId()
    require(amountPaise in LedgerCalculator.MIN_AMOUNT_PAISE..LedgerCalculator.MAX_AMOUNT_PAISE) {
      "Enter a valid amount greater than ₹0."
    }
    val cleanDate = date.trim()
    require(cleanDate.length in 8..20) { "Choose a valid date." }
    val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }?.take(300)
    val actorName = currentDisplayName()

    val relRef = relationshipsCol.document(relationshipId)
    val entryRef = entriesCol(relationshipId).document(clientRequestId)
    val auditRef = auditCol(relationshipId).document()

    db.runTransaction { tx ->
      val relSnap = tx.get(relRef)
      val rel = relSnap.toRelationship() ?: throw IllegalStateException("Ledger contact not found.")
      require(rel.ownerUid == uid) { "Only the creator can add entries to this ledger." }

      val existingEntry = tx.get(entryRef)
      if (existingEntry.exists()) {
        // Idempotent retry — already saved.
        return@runTransaction
      }

      val updated = LedgerCalculator.applyDelta(
        currentGivenPaise = rel.totalGivenPaise,
        currentReceivedPaise = rel.totalReceivedPaise,
        currentEntryCount = rel.entryCount,
        entryType = LedgerEntryType.ENTRY,
        direction = direction,
        amountPaise = amountPaise,
      )

      val entry = LedgerEntry(
        id = clientRequestId,
        relationshipId = relationshipId,
        ownerUid = uid,
        entryType = LedgerEntryType.ENTRY.name,
        direction = direction.name,
        amountPaise = amountPaise,
        categoryId = categoryId.take(80),
        categoryName = categoryName.trim().take(60),
        date = cleanDate,
        note = cleanNote,
        createdByUid = uid,
        createdByName = actorName,
      )

      tx.set(entryRef, entry.toCreateMap())
      tx.update(
        relRef,
        mapOf(
          "totalGivenPaise" to updated.totalGivenPaise,
          "totalReceivedPaise" to updated.totalReceivedPaise,
          "netPaise" to updated.netPaise,
          "entryCount" to updated.entryCount,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      tx.set(
        auditRef,
        LedgerAuditEvent(
          relationshipId = relationshipId,
          actorUid = uid,
          actorName = actorName,
          action = if (direction == LedgerDirection.GIVEN) "ENTRY_GIVEN" else "ENTRY_RECEIVED",
          summary = "${if (direction == LedgerDirection.GIVEN) "Given to" else "Received from"} ${rel.contactName}: ${LedgerCalculator.formatPaise(amountPaise)} ($categoryName)",
        ).toCreateMap(),
      )
    }.await()

    NotificationWebhookClient.notifyLedgerAsync(relationshipId, auditRef.id)
    clientRequestId
  }

  /**
   * Append-only reversal of an accidental entry.
   * Never deletes or modifies financial values on the original entry — appends a paired REVERSAL entry
   * and atomically updates the running balance inside one Firestore transaction.
   */
  suspend fun reverseEntry(
    relationshipId: String,
    originalEntry: LedgerEntry,
    reason: String,
  ): Result<String> = runSafely(OperationType.WRITE, entriesCol(relationshipId).path) {
    val uid = requireUserId()
    val cleanReason = reason.trim().take(300)
    require(cleanReason.length >= 3) { "Enter a short reason (at least 3 characters)." }
    require(originalEntry.entryType == LedgerEntryType.ENTRY.name) { "A reversal cannot be reversed." }
    require(!originalEntry.isReversed) { "This entry has already been reversed." }

    val reversalId = LedgerCalculator.generateRequestId("rev")
    val relRef = relationshipsCol.document(relationshipId)
    val origRef = entriesCol(relationshipId).document(originalEntry.id)
    val revRef = entriesCol(relationshipId).document(reversalId)
    val auditRef = auditCol(relationshipId).document()
    val actorName = currentDisplayName()

    db.runTransaction { tx ->
      val rel = tx.get(relRef).toRelationship() ?: throw IllegalStateException("Ledger contact not found.")
      require(rel.ownerUid == uid) { "Only the creator can reverse entries." }
      val orig = tx.get(origRef).toEntry() ?: throw IllegalStateException("Original entry not found.")
      require(orig.entryType == LedgerEntryType.ENTRY.name) { "A reversal cannot be reversed." }
      require(!orig.isReversed) { "This entry has already been reversed." }

      val origDir = if (orig.direction == LedgerDirection.RECEIVED.name) {
        LedgerDirection.RECEIVED
      } else {
        LedgerDirection.GIVEN
      }
      val revDir = LedgerCalculator.oppositeDirection(origDir)
      val updated = LedgerCalculator.applyDelta(
        currentGivenPaise = rel.totalGivenPaise,
        currentReceivedPaise = rel.totalReceivedPaise,
        currentEntryCount = rel.entryCount,
        entryType = LedgerEntryType.REVERSAL,
        direction = revDir,
        amountPaise = orig.amountPaise,
        reversedOriginalDirection = origDir,
      )

      val reversalEntry = LedgerEntry(
        id = reversalId,
        relationshipId = relationshipId,
        ownerUid = uid,
        entryType = LedgerEntryType.REVERSAL.name,
        direction = revDir.name,
        amountPaise = orig.amountPaise,
        categoryId = orig.categoryId,
        categoryName = orig.categoryName,
        date = orig.date,
        note = orig.note,
        createdByUid = uid,
        createdByName = actorName,
        reversesEntryId = orig.id,
        reversalReason = cleanReason,
      )

      tx.set(revRef, reversalEntry.toCreateMap())
      tx.update(
        origRef,
        mapOf(
          "reversedByEntryId" to reversalId,
          "reversalReason" to cleanReason,
          "reversedAt" to FieldValue.serverTimestamp(),
        ),
      )
      tx.update(
        relRef,
        mapOf(
          "totalGivenPaise" to updated.totalGivenPaise,
          "totalReceivedPaise" to updated.totalReceivedPaise,
          "netPaise" to updated.netPaise,
          "entryCount" to updated.entryCount,
          "updatedAt" to FieldValue.serverTimestamp(),
        ),
      )
      tx.set(
        auditRef,
        LedgerAuditEvent(
          relationshipId = relationshipId,
          actorUid = uid,
          actorName = actorName,
          action = "ENTRY_REVERSED",
          summary = "Reversed ${LedgerCalculator.formatPaise(orig.amountPaise)} (${orig.categoryName}): $cleanReason",
        ).toCreateMap(),
      )
    }.await()

    NotificationWebhookClient.notifyLedgerAsync(relationshipId, auditRef.id)
    reversalId
  }

  /** Deletes a contact ONLY if it has zero entries and is PRIVATE (matches firestore.rules). */
  suspend fun deleteEmptyContact(relationship: LedgerRelationship): Result<Unit> =
    runSafely(OperationType.DELETE, relationshipsCol.document(relationship.id).path) {
      val uid = requireUserId()
      require(relationship.ownerUid == uid) { "Only the creator can delete this contact." }
      require(relationship.entryCount == 0L && relationship.shareStatus == LedgerShareStatus.PRIVATE.name) {
        "Only an unlinked contact with no entries can be deleted."
      }
      relationshipsCol.document(relationship.id).delete().await()
    }

  /** Generates a single-use high-entropy invite code (14-day expiry). */
  suspend fun createInviteCode(relationship: LedgerRelationship): Result<String> =
    runSafely(OperationType.CREATE, invitesCol.path) {
      val uid = requireUserId()
      require(relationship.ownerUid == uid) { "Only the creator can invite someone." }
      val code = LedgerCalculator.generateInviteCode()
      val expiresAt = Timestamp(Date(System.currentTimeMillis() + 14L * 24L * 60L * 60L * 1000L))
      val relRef = relationshipsCol.document(relationship.id)
      val inviteRef = invitesCol.document(code)
      val oldCode = relationship.activeInviteCode
      val auditRef = auditCol(relationship.id).document()

      db.runTransaction { tx ->
        val oldSnap = if (!oldCode.isNullOrBlank()) tx.get(invitesCol.document(oldCode)) else null
        if (oldSnap != null && oldSnap.exists()) {
          tx.update(
            invitesCol.document(oldCode!!),
            mapOf("status" to "REVOKED", "updatedAt" to FieldValue.serverTimestamp()),
          )
        }
        tx.set(
          inviteRef,
          LedgerInvite(
            id = code,
            inviteCode = code,
            ownerUid = uid,
            relationshipId = relationship.id,
            ownerDisplayName = relationship.ownerDisplayName,
            contactName = relationship.contactName,
            scopeType = relationship.scopeType,
            status = "OPEN",
          ).toCreateMap(expiresAt),
        )
        val relUpdate = mutableMapOf<String, Any>(
          "shareStatus" to LedgerShareStatus.INVITED.name,
          "activeInviteCode" to code,
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (relationship.shareStatus == LedgerShareStatus.REVOKED.name) {
          relUpdate["linkedUid"] = FieldValue.delete()
          relUpdate["linkedEmail"] = FieldValue.delete()
          relUpdate["linkedAt"] = FieldValue.delete()
        }
        tx.update(relRef, relUpdate)
        tx.set(
          auditRef,
          LedgerAuditEvent(
            relationshipId = relationship.id,
            actorUid = uid,
            actorName = currentDisplayName(),
            action = "SHARE_INVITE_CREATED",
            summary = "Created a single-use invite code for ${relationship.contactName}",
          ).toCreateMap(),
        )
      }.await()
      NotificationWebhookClient.notifyLedgerAsync(relationship.id, auditRef.id)
      code
    }

  /** Sends a verified-email invitation requiring explicit recipient consent before any entries show. */
  suspend fun sendEmailInvite(relationship: LedgerRelationship, email: String): Result<Unit> =
    runSafely(OperationType.UPDATE, relationshipsCol.document(relationship.id).path) {
      val uid = requireUserId()
      require(relationship.ownerUid == uid) { "Only the creator can invite someone." }
      val cleanEmail = email.trim()
      require(LedgerCalculator.isValidEmail(cleanEmail)) { "Enter a valid email address." }
      val normEmail = LedgerCalculator.normalizeEmail(cleanEmail)!!
      val myEmail = verifiedEmail()
      require(myEmail == null || myEmail != normEmail) { "You cannot invite your own account." }

      val relRef = relationshipsCol.document(relationship.id)
      val auditRef = auditCol(relationship.id).document()
      val batch = db.batch()
      val update = mutableMapOf<String, Any>(
        "shareStatus" to LedgerShareStatus.INVITED.name,
        "pendingEmail" to normEmail,
        "updatedAt" to FieldValue.serverTimestamp(),
      )
      if (relationship.shareStatus == LedgerShareStatus.REVOKED.name) {
        update["linkedUid"] = FieldValue.delete()
        update["linkedEmail"] = FieldValue.delete()
        update["linkedAt"] = FieldValue.delete()
      }
      batch.update(relRef, update)
      batch.set(
        auditRef,
        LedgerAuditEvent(
          relationshipId = relationship.id,
          actorUid = uid,
          actorName = currentDisplayName(),
          action = "SHARE_EMAIL_INVITED",
          summary = "Sent ledger invitation to $normEmail",
        ).toCreateMap(),
      )
      batch.commit().await()
      NotificationWebhookClient.notifyLedgerAsync(relationship.id, auditRef.id)
    }

  /** Revokes an active share or cancels an open invitation immediately. */
  suspend fun revokeOrCancelShare(relationship: LedgerRelationship): Result<Unit> =
    runSafely(OperationType.UPDATE, relationshipsCol.document(relationship.id).path) {
      val uid = requireUserId()
      require(relationship.ownerUid == uid) { "Only the creator can manage access." }
      val relRef = relationshipsCol.document(relationship.id)
      val auditRef = auditCol(relationship.id).document()
      val oldCode = relationship.activeInviteCode
      val nextStatus = if (relationship.shareStatus == LedgerShareStatus.CONNECTED.name) {
        LedgerShareStatus.REVOKED.name
      } else {
        LedgerShareStatus.PRIVATE.name
      }
      val actorName = currentDisplayName()
      db.runTransaction { tx ->
        val oldSnap = if (!oldCode.isNullOrBlank()) tx.get(invitesCol.document(oldCode)) else null
        if (oldSnap != null && oldSnap.exists()) {
          tx.update(
            invitesCol.document(oldCode!!),
            mapOf("status" to "REVOKED", "updatedAt" to FieldValue.serverTimestamp()),
          )
        }
        tx.update(
          relRef,
          mapOf(
            "shareStatus" to nextStatus,
            "pendingEmail" to FieldValue.delete(),
            "activeInviteCode" to FieldValue.delete(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        tx.set(
          auditRef,
          LedgerAuditEvent(
            relationshipId = relationship.id,
            actorUid = uid,
            actorName = actorName,
            action = if (nextStatus == LedgerShareStatus.REVOKED.name) "SHARE_REVOKED" else "SHARE_CANCELLED",
            summary = if (nextStatus == LedgerShareStatus.REVOKED.name) {
              "Removed shared access for ${relationship.contactName}"
            } else {
              "Cancelled pending invite for ${relationship.contactName}"
            },
          ).toCreateMap(),
        )
      }.await()
      NotificationWebhookClient.notifyLedgerAsync(relationship.id, auditRef.id)
    }

  /** Looks up a single invite token preview (does NOT expose balances or contact phone/email). */
  suspend fun lookupInviteCode(rawCode: String): Result<LedgerInvite> =
    runSafely(OperationType.GET, invitesCol.path) {
      val uid = requireUserId()
      val code = rawCode.trim().uppercase(Locale.ROOT)
      require(code.length in 6..24 && Regex("^[A-Z0-9_-]+$").matches(code)) { "Enter a valid invite code." }
      val snap = invitesCol.document(code).get().await()
      val invite = snap.toInvite() ?: throw IllegalStateException("Invite code not found.")
      require(invite.ownerUid != uid) { "You created this invite code." }
      require(invite.status == "OPEN") { "This invite code has already been used or cancelled." }
      val expMs = invite.expiresAt?.toDate()?.time ?: 0L
      require(expMs > System.currentTimeMillis()) { "This invite code has expired. Ask for a new one." }
      invite
    }

  /** Atomically claims a single-use invite code and connects the signed-in account. */
  suspend fun acceptInviteCode(invite: LedgerInvite): Result<String> =
    runSafely(OperationType.UPDATE, invitesCol.document(invite.inviteCode).path) {
      val uid = requireUserId()
      require(invite.ownerUid != uid) { "You cannot connect to your own ledger." }
      val email = verifiedEmail()
      val inviteRef = invitesCol.document(invite.inviteCode)
      val relRef = relationshipsCol.document(invite.relationshipId)
      val auditRef = auditCol(invite.relationshipId).document()
      val actorName = currentDisplayName()

      db.runTransaction { tx ->
        val snap = tx.get(inviteRef)
        val live = snap.toInvite() ?: throw IllegalStateException("Invite code not found.")
        require(live.status == "OPEN") { "This invite code is no longer valid." }
        val expMs = live.expiresAt?.toDate()?.time ?: 0L
        require(expMs > System.currentTimeMillis()) { "This invite code has expired." }

        tx.update(
          inviteRef,
          mapOf(
            "status" to "CLAIMED",
            "claimedByUid" to uid,
            "claimedAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        val relUpdate = mutableMapOf<String, Any>(
          "shareStatus" to LedgerShareStatus.CONNECTED.name,
          "linkedUid" to uid,
          "linkedAt" to FieldValue.serverTimestamp(),
          "pendingEmail" to FieldValue.delete(),
          "activeInviteCode" to FieldValue.delete(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        if (!email.isNullOrBlank()) relUpdate["linkedEmail"] = email
        tx.update(relRef, relUpdate)
        tx.set(
          auditRef,
          LedgerAuditEvent(
            relationshipId = invite.relationshipId,
            actorUid = uid,
            actorName = actorName,
            action = "SHARE_ACCEPTED",
            summary = "$actorName accepted the shared ledger via invite code",
          ).toCreateMap(),
        )
      }.await()

      NotificationWebhookClient.notifyLedgerAsync(invite.relationshipId, auditRef.id)
      invite.relationshipId
    }

  /** Accepts a verified-email invitation after explicit user consent. */
  suspend fun acceptEmailInvite(relationship: LedgerRelationship): Result<Unit> =
    runSafely(OperationType.UPDATE, relationshipsCol.document(relationship.id).path) {
      val uid = requireUserId()
      val email = verifiedEmail() ?: throw IllegalStateException("A verified Google email is required.")
      require(relationship.pendingEmail == email) { "This invitation is for a different email address." }
      val relRef = relationshipsCol.document(relationship.id)
      val auditRef = auditCol(relationship.id).document()
      val actorName = currentDisplayName()

      db.runTransaction { tx ->
        val update = mutableMapOf<String, Any>(
          "shareStatus" to LedgerShareStatus.CONNECTED.name,
          "linkedUid" to uid,
          "linkedEmail" to email,
          "linkedAt" to FieldValue.serverTimestamp(),
          "pendingEmail" to FieldValue.delete(),
          "activeInviteCode" to FieldValue.delete(),
          "updatedAt" to FieldValue.serverTimestamp(),
        )
        tx.update(relRef, update)
        tx.set(
          auditRef,
          LedgerAuditEvent(
            relationshipId = relationship.id,
            actorUid = uid,
            actorName = actorName,
            action = "SHARE_ACCEPTED",
            summary = "$actorName accepted the shared ledger invitation",
          ).toCreateMap(),
        )
      }.await()
      NotificationWebhookClient.notifyLedgerAsync(relationship.id, auditRef.id)
    }

  /** Declines a verified-email invitation without granting access. */
  suspend fun declineEmailInvite(relationship: LedgerRelationship): Result<Unit> =
    runSafely(OperationType.UPDATE, relationshipsCol.document(relationship.id).path) {
      val uid = requireUserId()
      val relRef = relationshipsCol.document(relationship.id)
      val auditRef = auditCol(relationship.id).document()
      val actorName = currentDisplayName()

      db.runTransaction { tx ->
        tx.update(
          relRef,
          mapOf(
            "shareStatus" to LedgerShareStatus.PRIVATE.name,
            "pendingEmail" to FieldValue.delete(),
            "activeInviteCode" to FieldValue.delete(),
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        tx.set(
          auditRef,
          LedgerAuditEvent(
            relationshipId = relationship.id,
            actorUid = uid,
            actorName = actorName,
            action = "SHARE_DECLINED",
            summary = "$actorName declined the shared ledger invitation",
          ).toCreateMap(),
        )
      }.await()
      NotificationWebhookClient.notifyLedgerAsync(relationship.id, auditRef.id)
    }

  /** Connected recipient disconnects from a shared ledger (revokes their own read access). */
  suspend fun disconnectSharedLedger(relationship: LedgerRelationship): Result<Unit> =
    runSafely(OperationType.UPDATE, relationshipsCol.document(relationship.id).path) {
      val uid = requireUserId()
      require(relationship.linkedUid == uid) { "You are not linked to this ledger." }
      val relRef = relationshipsCol.document(relationship.id)
      val auditRef = auditCol(relationship.id).document()
      val actorName = currentDisplayName()

      db.runTransaction { tx ->
        tx.update(
          relRef,
          mapOf(
            "shareStatus" to LedgerShareStatus.REVOKED.name,
            "updatedAt" to FieldValue.serverTimestamp(),
          ),
        )
        tx.set(
          auditRef,
          LedgerAuditEvent(
            relationshipId = relationship.id,
            actorUid = uid,
            actorName = actorName,
            action = "SHARE_DISCONNECTED",
            summary = "$actorName disconnected from this shared ledger",
          ).toCreateMap(),
        )
      }.await()
      NotificationWebhookClient.notifyLedgerAsync(relationship.id, auditRef.id)
    }

  private suspend fun <T> runSafely(
    op: OperationType,
    path: String,
    block: suspend () -> T,
  ): Result<T> = try {
    Result.success(block())
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    handleFirestoreError(e, op, path)
    Result.failure(e)
  }
}
