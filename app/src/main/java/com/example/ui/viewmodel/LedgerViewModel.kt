package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.LedgerAuditEvent
import com.example.data.model.LedgerCategory
import com.example.data.model.LedgerDirection
import com.example.data.model.LedgerEntry
import com.example.data.model.LedgerInvite
import com.example.data.model.LedgerRelationship
import com.example.data.model.LedgerRelationshipLabel
import com.example.data.model.LedgerScopeType
import com.example.data.repository.LedgerRepository
import com.example.utils.AppErrorHandler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LedgerUiState(
  val ownedRelationships: List<LedgerRelationship> = emptyList(),
  val sharedWithMe: List<LedgerRelationship> = emptyList(),
  val pendingEmailInvites: List<LedgerRelationship> = emptyList(),
  val personalCategories: List<LedgerCategory> = emptyList(),
  val companyCategories: List<LedgerCategory> = emptyList(),
  val selectedRelationshipId: String? = null,
  val entries: List<LedgerEntry> = emptyList(),
  val auditEvents: List<LedgerAuditEvent> = emptyList(),
  val isLoading: Boolean = true,
  val errorMessage: String? = null,
) {
  fun companyRelationships(companyId: String?): List<LedgerRelationship> =
    if (companyId.isNullOrBlank()) emptyList()
    else ownedRelationships.filter { it.scopeType == LedgerScopeType.COMPANY.name && it.companyId == companyId }

  fun sharedCompanyRelationships(companyId: String?): List<LedgerRelationship> =
    if (companyId.isNullOrBlank()) emptyList()
    else sharedWithMe.filter { it.scopeType == LedgerScopeType.COMPANY.name && it.companyId == companyId }

  fun sharedPersonalRelationships(companyId: String?): List<LedgerRelationship> =
    if (companyId.isNullOrBlank()) sharedWithMe
    else sharedWithMe.filterNot { it.scopeType == LedgerScopeType.COMPANY.name && it.companyId == companyId }

  val personalRelationships: List<LedgerRelationship>
    get() = ownedRelationships.filter { it.scopeType == LedgerScopeType.PERSONAL.name }

  val selectedRelationship: LedgerRelationship?
    get() = selectedRelationshipId?.let { id ->
      ownedRelationships.firstOrNull { it.id == id } ?: sharedWithMe.firstOrNull { it.id == id }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LedgerViewModel(
  private val repository: LedgerRepository,
  private val currentUserId: String,
) : ViewModel() {

  private val activeCompanyId = MutableStateFlow<String?>(null)
  private val selectedRelId = MutableStateFlow<String?>(null)
  private val refreshTick = MutableStateFlow(0L)
  private val _errorMessage = MutableStateFlow<String?>(null)
  private val _inviteLookup = MutableStateFlow<LedgerInvite?>(null)
  private val _inviteLookupError = MutableStateFlow<String?>(null)
  private val _isBusy = MutableStateFlow(false)

  val inviteLookup: StateFlow<LedgerInvite?> = _inviteLookup.asStateFlow()
  val inviteLookupError: StateFlow<String?> = _inviteLookupError.asStateFlow()
  val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

  private val ownedFlow = refreshTick.flatMapLatest {
    repository.observeOwnedRelationships(currentUserId)
      .catch { err ->
        if (err is CancellationException) throw err
        _errorMessage.value = AppErrorHandler.handle("load ledger contacts", err, "LedgerViewModel").message
        emit(emptyList())
      }
  }

  private val sharedFlow = refreshTick.flatMapLatest {
    repository.observeSharedWithMe(currentUserId)
      .catch { err ->
        if (err is CancellationException) throw err
        _errorMessage.value = AppErrorHandler.handle("load shared ledgers", err, "LedgerViewModel").message
        emit(emptyList())
      }
  }

  private val pendingInvitesFlow = refreshTick.flatMapLatest {
    repository.observePendingEmailInvites(currentUserId)
      .catch { err ->
        if (err is CancellationException) throw err
        emit(emptyList())
      }
  }

  private val personalCatsFlow = refreshTick.flatMapLatest {
    repository.observePersonalCategories(currentUserId)
      .catch { err ->
        if (err is CancellationException) throw err
        emit(emptyList())
      }
  }

  private val companyCatsFlow = combine(activeCompanyId, refreshTick) { compId, _ -> compId }
    .flatMapLatest { compId ->
      if (compId.isNullOrBlank()) flowOf(emptyList())
      else repository.observeCompanyCategories(currentUserId, compId)
        .catch { err ->
          if (err is CancellationException) throw err
          emit(emptyList())
        }
    }

  private val entriesFlow = combine(selectedRelId, refreshTick) { relId, _ -> relId }
    .flatMapLatest { relId ->
      if (relId.isNullOrBlank()) flowOf(emptyList())
      else repository.observeEntries(relId)
        .catch { err ->
          if (err is CancellationException) throw err
          _errorMessage.value = AppErrorHandler.handle("load ledger entries", err, "LedgerViewModel").message
          emit(emptyList())
        }
    }

  private val auditFlow = combine(selectedRelId, refreshTick) { relId, _ -> relId }
    .flatMapLatest { relId ->
      if (relId.isNullOrBlank()) flowOf(emptyList())
      else repository.observeAuditEvents(relId)
        .catch { err ->
          if (err is CancellationException) throw err
          emit(emptyList())
        }
    }

  val uiState: StateFlow<LedgerUiState> = combine(
    combine(ownedFlow, sharedFlow, pendingInvitesFlow) { owned, shared, pending -> Triple(owned, shared, pending) },
    combine(personalCatsFlow, companyCatsFlow) { p, c -> p to c },
    combine(selectedRelId, entriesFlow, auditFlow, _errorMessage) { id, e, a, err -> Quad(id, e, a, err) },
  ) { (owned, shared, pending), (personalCats, companyCats), (selId, entries, audit, err) ->
    val safeEntries = if (selId == null) emptyList() else entries.filter { it.relationshipId == selId }
    val safeAudit = if (selId == null) emptyList() else audit.filter { it.relationshipId == selId }
    LedgerUiState(
      ownedRelationships = owned,
      sharedWithMe = shared,
      pendingEmailInvites = pending,
      personalCategories = personalCats,
      companyCategories = companyCats,
      selectedRelationshipId = selId,
      entries = safeEntries,
      auditEvents = safeAudit,
      isLoading = false,
      errorMessage = err,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = LedgerUiState(isLoading = true),
  )

  private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

  fun setCompanyContext(companyId: String?) {
    activeCompanyId.value = companyId
  }

  fun selectRelationship(relationshipId: String?) {
    selectedRelId.value = relationshipId
  }

  fun retrySync() {
    _errorMessage.value = null
    refreshTick.value += 1L
  }

  fun clearError() {
    _errorMessage.value = null
  }

  fun clearInviteLookup() {
    _inviteLookup.value = null
    _inviteLookupError.value = null
  }

  fun createContact(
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
    onResult: (id: String?, error: String?) -> Unit,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.createContact(
        scopeType = scopeType,
        companyId = companyId,
        ownerDisplayName = ownerDisplayName,
        contactName = contactName,
        contactMobile = contactMobile,
        contactEmail = contactEmail,
        relationshipLabel = relationshipLabel,
        linkedEmployeeId = linkedEmployeeId,
        linkedStaffUid = linkedStaffUid,
        linkedStaffEmail = linkedStaffEmail,
      )
      _isBusy.value = false
      res.onSuccess { onResult(it, null) }
        .onFailure { err ->
          onResult(null, AppErrorHandler.handle("add ledger contact", err, "LedgerViewModel").message)
        }
    }
  }

  fun addEntry(
    relationshipId: String,
    direction: LedgerDirection,
    amountPaise: Long,
    categoryId: String,
    categoryName: String,
    date: String,
    note: String?,
    clientRequestId: String,
    onResult: (error: String?) -> Unit,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.addEntry(
        relationshipId = relationshipId,
        direction = direction,
        amountPaise = amountPaise,
        categoryId = categoryId,
        categoryName = categoryName,
        date = date,
        note = note,
        clientRequestId = clientRequestId,
      )
      _isBusy.value = false
      res.onSuccess { onResult(null) }
        .onFailure { err ->
          onResult(AppErrorHandler.handle("save ledger entry", err, "LedgerViewModel").message)
        }
    }
  }

  fun reverseEntry(
    relationshipId: String,
    originalEntry: LedgerEntry,
    reason: String,
    onResult: (error: String?) -> Unit,
  ) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.reverseEntry(relationshipId, originalEntry, reason)
      _isBusy.value = false
      res.onSuccess { onResult(null) }
        .onFailure { err ->
          onResult(AppErrorHandler.handle("reverse ledger entry", err, "LedgerViewModel").message)
        }
    }
  }

  fun createCustomCategory(
    scopeType: LedgerScopeType,
    companyId: String?,
    name: String,
    existingCustom: List<LedgerCategory>,
    onResult: (category: LedgerCategory?, error: String?) -> Unit,
  ) {
    viewModelScope.launch {
      val res = repository.createCustomCategory(scopeType, companyId, name, existingCustom)
      res.onSuccess { onResult(it, null) }
        .onFailure { err ->
          onResult(null, AppErrorHandler.handle("create category", err, "LedgerViewModel").message)
        }
    }
  }

  fun deleteEmptyContact(relationship: LedgerRelationship, onResult: (String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.deleteEmptyContact(relationship)
      _isBusy.value = false
      res.onSuccess {
        if (selectedRelId.value == relationship.id) selectedRelId.value = null
        onResult(null)
      }.onFailure { err ->
        onResult(AppErrorHandler.handle("delete ledger contact", err, "LedgerViewModel").message)
      }
    }
  }

  fun createInviteCode(relationship: LedgerRelationship, onResult: (code: String?, error: String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.createInviteCode(relationship)
      _isBusy.value = false
      res.onSuccess { onResult(it, null) }
        .onFailure { err ->
          onResult(null, AppErrorHandler.handle("create invite code", err, "LedgerViewModel").message)
        }
    }
  }

  fun sendEmailInvite(relationship: LedgerRelationship, email: String, onResult: (String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.sendEmailInvite(relationship, email)
      _isBusy.value = false
      res.onSuccess { onResult(null) }
        .onFailure { err ->
          onResult(AppErrorHandler.handle("send email invite", err, "LedgerViewModel").message)
        }
    }
  }

  fun revokeOrCancelShare(relationship: LedgerRelationship, onResult: (String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.revokeOrCancelShare(relationship)
      _isBusy.value = false
      res.onSuccess { onResult(null) }
        .onFailure { err ->
          onResult(AppErrorHandler.handle("update ledger access", err, "LedgerViewModel").message)
        }
    }
  }

  fun lookupInviteCode(rawCode: String) {
    viewModelScope.launch {
      _isBusy.value = true
      _inviteLookupError.value = null
      _inviteLookup.value = null
      val res = repository.lookupInviteCode(rawCode)
      _isBusy.value = false
      res.onSuccess { _inviteLookup.value = it }
        .onFailure { err ->
          _inviteLookupError.value = AppErrorHandler.handle("check invite code", err, "LedgerViewModel").message
        }
    }
  }

  fun acceptInviteCode(invite: LedgerInvite, onResult: (relationshipId: String?, error: String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.acceptInviteCode(invite)
      _isBusy.value = false
      res.onSuccess { relId ->
        _inviteLookup.value = null
        _inviteLookupError.value = null
        selectedRelId.value = relId
        onResult(relId, null)
      }.onFailure { err ->
        onResult(null, AppErrorHandler.handle("accept ledger invite", err, "LedgerViewModel").message)
      }
    }
  }

  fun acceptEmailInvite(relationship: LedgerRelationship, onResult: (String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.acceptEmailInvite(relationship)
      _isBusy.value = false
      res.onSuccess {
        selectedRelId.value = relationship.id
        onResult(null)
      }.onFailure { err ->
        onResult(AppErrorHandler.handle("accept ledger invite", err, "LedgerViewModel").message)
      }
    }
  }

  fun declineEmailInvite(relationship: LedgerRelationship, onResult: (String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.declineEmailInvite(relationship)
      _isBusy.value = false
      res.onSuccess { onResult(null) }
        .onFailure { err ->
          onResult(AppErrorHandler.handle("decline ledger invite", err, "LedgerViewModel").message)
        }
    }
  }

  fun disconnectSharedLedger(relationship: LedgerRelationship, onResult: (String?) -> Unit) {
    viewModelScope.launch {
      _isBusy.value = true
      val res = repository.disconnectSharedLedger(relationship)
      _isBusy.value = false
      res.onSuccess {
        if (selectedRelId.value == relationship.id) selectedRelId.value = null
        onResult(null)
      }.onFailure { err ->
        onResult(AppErrorHandler.handle("disconnect ledger", err, "LedgerViewModel").message)
      }
    }
  }
}
