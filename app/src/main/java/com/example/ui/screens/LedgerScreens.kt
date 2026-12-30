package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.Employee
import com.example.data.model.LedgerAuditEvent
import com.example.data.model.LedgerDirection
import com.example.data.model.LedgerEntry
import com.example.data.model.LedgerRelationship
import com.example.data.model.LedgerScopeType
import com.example.data.model.LedgerShareStatus
import com.example.domain.LedgerCalculator
import com.example.ui.components.BackToTopButton
import com.example.ui.components.ThumbSearchDock
import com.example.ui.components.leftEdgeSwipeBack
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.HairlineDivider
import com.example.ui.components.InitialsAvatar
import com.example.ui.components.ListSkeletonLoader
import com.example.ui.components.MinimalCard
import com.example.ui.components.MinimalEmptyState
import com.example.ui.components.MinimalSectionHeader
import com.example.ui.components.PillTone
import com.example.ui.components.SlidingSegmentedTabs
import com.example.ui.components.SlidingTabItem
import com.example.ui.components.StatusPill
import com.example.ui.components.formatIsoDateForDisplay
import com.example.ui.theme.JetBrainsMono
import com.example.ui.viewmodel.LedgerUiState
import com.example.ui.viewmodel.LedgerViewModel
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.delay

private enum class LedgerTabFilter {
  COMPANY,
  PERSONAL,
  SHARED,
}

private fun LedgerRelationship.isAllowedForViewer(
  currentUserId: String,
  companyId: String?,
  sharedLedgerEnabled: Boolean,
): Boolean =
  sharedLedgerEnabled ||
    ownerUid == currentUserId ||
    (scopeType == LedgerScopeType.COMPANY.name &&
      !companyId.isNullOrBlank() &&
      this.companyId == companyId &&
      linkedUid == currentUserId &&
      shareStatus == LedgerShareStatus.CONNECTED.name)

/**
 * Shared Personal & Business Ledger hub.
 * Embeddable inside the Owner's Finance tab (embedded = true) or opened full-screen for
 * Managers, Staff, Owners (via Settings), and users without a company (onBack != null).
 */
@Composable
fun SharedLedgerHub(
  ledgerViewModel: LedgerViewModel,
  currentUserId: String,
  ownerDisplayName: String,
  isCompanyOwner: Boolean,
  companyId: String?,
  companyName: String?,
  companyEmployees: List<Employee>,
  defaultToPersonal: Boolean = false,
  sharedLedgerEnabled: Boolean = false,
  onBack: (() -> Unit)? = null,
  onMessage: (String) -> Unit = {},
  modifier: Modifier = Modifier,
) {
  val uiState by ledgerViewModel.uiState.collectAsStateWithLifecycle()
  val isBusy by ledgerViewModel.isBusy.collectAsStateWithLifecycle()
  val inviteLookup by ledgerViewModel.inviteLookup.collectAsStateWithLifecycle()
  val inviteLookupError by ledgerViewModel.inviteLookupError.collectAsStateWithLifecycle()

  val availableTabs = remember(companyId, sharedLedgerEnabled) {
    buildList {
      if (!companyId.isNullOrBlank()) add(LedgerTabFilter.COMPANY)
      add(LedgerTabFilter.PERSONAL)
      if (sharedLedgerEnabled) add(LedgerTabFilter.SHARED)
    }
  }
  var tabIndex by rememberSaveable(isCompanyOwner, companyId, defaultToPersonal, sharedLedgerEnabled) {
    mutableIntStateOf(
      if (defaultToPersonal) {
        availableTabs.indexOf(LedgerTabFilter.PERSONAL).coerceAtLeast(0)
      } else {
        0
      },
    )
  }
  val safeTabIndex = tabIndex.coerceIn(0, availableTabs.lastIndex)
  val activeTab = availableTabs[safeTabIndex]

  LaunchedEffect(companyId) {
    ledgerViewModel.setCompanyContext(companyId)
  }
  LaunchedEffect(sharedLedgerEnabled, companyId, uiState.selectedRelationship?.id) {
    val current = uiState.selectedRelationship
    if (current != null && !current.isAllowedForViewer(currentUserId, companyId, sharedLedgerEnabled)) {
      ledgerViewModel.selectRelationship(null)
    }
  }

  var searchQuery by rememberSaveable { mutableStateOf("") }
  var showAddContact by remember { mutableStateOf(false) }
  var showJoinByCode by remember { mutableStateOf(false) }
  var entryDirection by remember { mutableStateOf<LedgerDirection?>(null) }
  var showShareSheet by remember { mutableStateOf(false) }
  var reverseTarget by remember { mutableStateOf<LedgerEntry?>(null) }
  var deleteContactTarget by remember { mutableStateOf<LedgerRelationship?>(null) }
  var disconnectTarget by remember { mutableStateOf<LedgerRelationship?>(null) }

  val selectedRel = uiState.selectedRelationship?.takeIf {
    it.isAllowedForViewer(currentUserId, companyId, sharedLedgerEnabled)
  }

  // Intercept hardware Back cleanly: close open contact detail first, then full-screen hub.
  BackHandler(enabled = selectedRel != null || onBack != null) {
    if (selectedRel != null) {
      ledgerViewModel.selectRelationship(null)
    } else {
      onBack?.invoke()
    }
  }

  val contactSavedMsg = stringResource(R.string.ledger_contact_saved)
  val entrySavedMsg = stringResource(R.string.ledger_entry_saved)
  val entryReversedMsg = stringResource(R.string.ledger_entry_reversed)
  val connectedMsg = stringResource(R.string.ledger_connected_msg)
  val disconnectedMsg = stringResource(R.string.ledger_disconnected_msg)

  val relationshipsForTab = remember(uiState, activeTab, companyId, isCompanyOwner) {
    when (activeTab) {
      LedgerTabFilter.COMPANY -> {
        if (isCompanyOwner) uiState.companyRelationships(companyId)
        else uiState.sharedCompanyRelationships(companyId)
      }
      LedgerTabFilter.PERSONAL -> uiState.personalRelationships
      LedgerTabFilter.SHARED -> uiState.sharedPersonalRelationships(companyId)
    }
  }
  val filteredList = remember(relationshipsForTab, searchQuery, activeTab, isCompanyOwner) {
    val q = searchQuery.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) relationshipsForTab
    else relationshipsForTab.filter { rel ->
      val isViewingOther = activeTab == LedgerTabFilter.SHARED || (activeTab == LedgerTabFilter.COMPANY && !isCompanyOwner)
      val title = if (isViewingOther) rel.ownerDisplayName else rel.contactName
      title.lowercase(Locale.ROOT).contains(q) ||
        rel.contactMobile.lowercase(Locale.ROOT).contains(q) ||
        rel.contactEmail.orEmpty().lowercase(Locale.ROOT).contains(q)
    }
  }

  val activeSummary = remember(relationshipsForTab, activeTab, currentUserId) {
    LedgerCalculator.aggregateBalances(
      relationshipsForTab.map { rel -> rel to (rel.ownerUid == currentUserId) },
    )
  }

  val isStandalone = onBack != null

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val isWide = maxWidth >= 680.dp

    if (isWide) {
      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = if (isStandalone) 16.dp else 0.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        Column(modifier = Modifier.weight(0.45f).fillMaxHeight()) {
          LedgerHubListPane(
            isStandalone = isStandalone,
            onBack = onBack,
            availableTabs = availableTabs,
            safeTabIndex = safeTabIndex,
            onSelectTab = { tabIndex = it },
            uiState = uiState,
            activeTab = activeTab,
            filteredList = filteredList,
            activeSummary = activeSummary,
            currentUserId = currentUserId,
            isCompanyOwner = isCompanyOwner,
            sharedLedgerEnabled = sharedLedgerEnabled,
            searchQuery = searchQuery,
            onSearchChange = { searchQuery = it },
            selectedRelationshipId = selectedRel?.id,
            onSelectRelationship = { ledgerViewModel.selectRelationship(it.id) },
            onAddContact = { showAddContact = true },
            onJoinByCode = { showJoinByCode = true },
            onRetry = ledgerViewModel::retrySync,
            onDismissError = ledgerViewModel::clearError,
            onAcceptEmailInvite = { inv ->
              ledgerViewModel.acceptEmailInvite(inv) { err ->
                onMessage(err ?: connectedMsg)
                if (err == null) {
                  val sharedIdx = availableTabs.indexOf(LedgerTabFilter.SHARED)
                  if (sharedIdx >= 0) tabIndex = sharedIdx
                }
              }
            },
            onDeclineEmailInvite = { inv ->
              ledgerViewModel.declineEmailInvite(inv) { err ->
                if (err != null) onMessage(err)
              }
            },
          )
        }
        Box(modifier = Modifier.weight(0.55f).fillMaxHeight()) {
          if (selectedRel != null) {
            LedgerDetailView(
              relationship = selectedRel,
              entries = uiState.entries,
              auditEvents = uiState.auditEvents,
              isViewerCreator = selectedRel.ownerUid == currentUserId,
              sharedLedgerEnabled = sharedLedgerEnabled,
              errorMessage = uiState.errorMessage,
              showBackButton = false,
              onBack = { ledgerViewModel.selectRelationship(null) },
              onRecordEntry = { dir -> entryDirection = dir },
              onShare = { showShareSheet = true },
              onReverseEntry = { reverseTarget = it },
              onDeleteEmptyContact = { deleteContactTarget = selectedRel },
              onDisconnect = { disconnectTarget = selectedRel },
              onRetry = ledgerViewModel::retrySync,
              onDismissError = ledgerViewModel::clearError,
            )
          } else {
            Box(
              modifier = Modifier.fillMaxSize().padding(24.dp),
              contentAlignment = Alignment.Center,
            ) {
              MinimalEmptyState(
                icon = Icons.Outlined.AccountBalanceWallet,
                title = stringResource(R.string.ledger_title),
                subtitle = stringResource(R.string.ledger_subtitle),
              )
            }
          }
        }
      }
    } else if (selectedRel != null) {
      LedgerDetailView(
        relationship = selectedRel,
        entries = uiState.entries,
        auditEvents = uiState.auditEvents,
        isViewerCreator = selectedRel.ownerUid == currentUserId,
        sharedLedgerEnabled = sharedLedgerEnabled,
        errorMessage = uiState.errorMessage,
        showBackButton = true,
        onBack = { ledgerViewModel.selectRelationship(null) },
        onRecordEntry = { dir -> entryDirection = dir },
        onShare = { showShareSheet = true },
        onReverseEntry = { reverseTarget = it },
        onDeleteEmptyContact = { deleteContactTarget = selectedRel },
        onDisconnect = { disconnectTarget = selectedRel },
        onRetry = ledgerViewModel::retrySync,
        onDismissError = ledgerViewModel::clearError,
        modifier = Modifier.padding(horizontal = if (isStandalone) 16.dp else 0.dp),
      )
    } else {
      LedgerHubListPane(
        isStandalone = isStandalone,
        onBack = onBack,
        availableTabs = availableTabs,
        safeTabIndex = safeTabIndex,
        onSelectTab = { tabIndex = it },
        uiState = uiState,
        activeTab = activeTab,
        filteredList = filteredList,
        activeSummary = activeSummary,
        currentUserId = currentUserId,
        isCompanyOwner = isCompanyOwner,
        sharedLedgerEnabled = sharedLedgerEnabled,
        searchQuery = searchQuery,
        onSearchChange = { searchQuery = it },
        selectedRelationshipId = null,
        onSelectRelationship = { ledgerViewModel.selectRelationship(it.id) },
        onAddContact = { showAddContact = true },
        onJoinByCode = { showJoinByCode = true },
        onRetry = ledgerViewModel::retrySync,
        onDismissError = ledgerViewModel::clearError,
        onAcceptEmailInvite = { inv ->
          ledgerViewModel.acceptEmailInvite(inv) { err ->
            onMessage(err ?: connectedMsg)
            if (err == null) {
              val sharedIdx = availableTabs.indexOf(LedgerTabFilter.SHARED)
              if (sharedIdx >= 0) tabIndex = sharedIdx
            }
          }
        },
        onDeclineEmailInvite = { inv ->
          ledgerViewModel.declineEmailInvite(inv) { err ->
            if (err != null) onMessage(err)
          }
        },
        modifier = Modifier.padding(horizontal = if (isStandalone) 16.dp else 0.dp),
      )
    }
  }

  if (showAddContact && activeTab != LedgerTabFilter.SHARED) {
    val scope = if (activeTab == LedgerTabFilter.COMPANY && isCompanyOwner && !companyId.isNullOrBlank()) {
      LedgerScopeType.COMPANY
    } else {
      LedgerScopeType.PERSONAL
    }
    AddLedgerContactSheet(
      scopeType = scope,
      existingInScope = if (scope == LedgerScopeType.COMPANY) uiState.companyRelationships(companyId) else uiState.personalRelationships,
      companyEmployees = if (scope == LedgerScopeType.COMPANY) companyEmployees else emptyList(),
      isBusy = isBusy,
      onSave = { name, mobile, email, label, empId, done ->
        val matchedEmp = if (scope == LedgerScopeType.COMPANY && !empId.isNullOrBlank()) {
          companyEmployees.firstOrNull { it.id == empId }
        } else null
        ledgerViewModel.createContact(
          scopeType = scope,
          companyId = if (scope == LedgerScopeType.COMPANY) companyId else null,
          ownerDisplayName = if (scope == LedgerScopeType.COMPANY) companyName.orEmpty().ifBlank { ownerDisplayName } else ownerDisplayName,
          contactName = name,
          contactMobile = mobile,
          contactEmail = email,
          relationshipLabel = label,
          linkedEmployeeId = empId,
          linkedStaffUid = matchedEmp?.staffUid,
        ) { newId, err ->
          if (err != null) {
            done(err)
          } else {
            showAddContact = false
            onMessage(contactSavedMsg)
            if (newId != null) ledgerViewModel.selectRelationship(newId)
          }
        }
      },
      onDismiss = { showAddContact = false },
    )
  }

  if (showJoinByCode && sharedLedgerEnabled) {
    JoinLedgerByCodeSheet(
      lookupResult = inviteLookup,
      lookupError = inviteLookupError,
      isBusy = isBusy,
      onLookup = ledgerViewModel::lookupInviteCode,
      onClearLookup = ledgerViewModel::clearInviteLookup,
      onAccept = { invite, done ->
        ledgerViewModel.acceptInviteCode(invite) { _, err ->
          if (err != null) {
            done(err)
          } else {
            showJoinByCode = false
            onMessage(connectedMsg)
            val sharedIdx = availableTabs.indexOf(LedgerTabFilter.SHARED)
            if (sharedIdx >= 0) tabIndex = sharedIdx
          }
        }
      },
      onDismiss = { showJoinByCode = false },
    )
  }

  if (selectedRel != null && entryDirection != null && selectedRel.ownerUid == currentUserId) {
    val relScope = if (selectedRel.scopeType == LedgerScopeType.COMPANY.name) {
      LedgerScopeType.COMPANY
    } else {
      LedgerScopeType.PERSONAL
    }
    val customCats = if (relScope == LedgerScopeType.COMPANY) uiState.companyCategories else uiState.personalCategories

    RecordLedgerEntrySheet(
      contactName = selectedRel.contactName,
      initialDirection = entryDirection!!,
      customCategories = customCats,
      isBusy = isBusy,
      onCreateCategory = { catName, done ->
        ledgerViewModel.createCustomCategory(
          scopeType = relScope,
          companyId = selectedRel.companyId,
          name = catName,
          existingCustom = customCats,
          onResult = done,
        )
      },
      onSave = { dir, amountPaise, catId, catName, date, note, reqId, done ->
        ledgerViewModel.addEntry(
          relationshipId = selectedRel.id,
          direction = dir,
          amountPaise = amountPaise,
          categoryId = catId,
          categoryName = catName,
          date = date,
          note = note,
          clientRequestId = reqId,
        ) { err ->
          if (err != null) {
            done(err)
          } else {
            entryDirection = null
            onMessage(entrySavedMsg)
          }
        }
      },
      onDismiss = { entryDirection = null },
    )
  }

  if (showShareSheet && selectedRel != null && selectedRel.ownerUid == currentUserId) {
    ShareLedgerSheet(
      relationship = selectedRel,
      isBusy = isBusy,
      onCreateInviteCode = { done -> ledgerViewModel.createInviteCode(selectedRel, done) },
      onSendEmailInvite = { email, done -> ledgerViewModel.sendEmailInvite(selectedRel, email, done) },
      onRevokeOrCancel = { done -> ledgerViewModel.revokeOrCancelShare(selectedRel, done) },
      onDismiss = { showShareSheet = false },
    )
  }

  reverseTarget?.let { entry ->
    if (selectedRel != null) {
      ReverseEntryDialog(
        entry = entry,
        isBusy = isBusy,
        onConfirm = { reason, done ->
          ledgerViewModel.reverseEntry(selectedRel.id, entry, reason) { err ->
            if (err != null) done(err) else {
              reverseTarget = null
              onMessage(entryReversedMsg)
            }
          }
        },
        onDismiss = { reverseTarget = null },
      )
    }
  }

  deleteContactTarget?.let { target ->
    ConfirmActionDialog(
      title = stringResource(R.string.ledger_delete_empty_title),
      message = stringResource(R.string.ledger_delete_empty_message, target.contactName),
      confirmLabel = stringResource(R.string.ledger_delete_empty_contact),
      isDestructive = true,
      isProcessing = isBusy,
      confirmTestTag = "ledger_confirm_delete_contact",
      onConfirm = {
        ledgerViewModel.deleteEmptyContact(target) { err ->
          deleteContactTarget = null
          if (err != null) onMessage(err)
        }
      },
      onDismiss = { deleteContactTarget = null },
    )
  }

  disconnectTarget?.let { target ->
    ConfirmActionDialog(
      title = stringResource(R.string.ledger_disconnect),
      message = "You will stop seeing entries from ${target.ownerDisplayName}'s ledger.",
      confirmLabel = stringResource(R.string.ledger_disconnect),
      isDestructive = true,
      isProcessing = isBusy,
      confirmTestTag = "ledger_confirm_disconnect",
      onConfirm = {
        ledgerViewModel.disconnectSharedLedger(target) { err ->
          disconnectTarget = null
          onMessage(err ?: disconnectedMsg)
        }
      },
      onDismiss = { disconnectTarget = null },
    )
  }
}

@Composable
private fun LedgerHubListPane(
  isStandalone: Boolean,
  onBack: (() -> Unit)?,
  availableTabs: List<LedgerTabFilter>,
  safeTabIndex: Int,
  onSelectTab: (Int) -> Unit,
  uiState: LedgerUiState,
  activeTab: LedgerTabFilter,
  filteredList: List<LedgerRelationship>,
  activeSummary: LedgerCalculator.BalanceSummary,
  currentUserId: String,
  isCompanyOwner: Boolean,
  sharedLedgerEnabled: Boolean,
  searchQuery: String,
  onSearchChange: (String) -> Unit,
  selectedRelationshipId: String?,
  onSelectRelationship: (LedgerRelationship) -> Unit,
  onAddContact: () -> Unit,
  onJoinByCode: () -> Unit,
  onRetry: () -> Unit,
  onDismissError: () -> Unit,
  onAcceptEmailInvite: (LedgerRelationship) -> Unit,
  onDeclineEmailInvite: (LedgerRelationship) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(modifier = modifier.fillMaxSize()) {
    if (isStandalone) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
          .fillMaxWidth()
          .padding(top = 6.dp, bottom = 6.dp),
      ) {
        if (onBack != null) {
          IconButton(onClick = onBack, modifier = Modifier.testTag("ledger_back_button")) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ledger_back))
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            stringResource(R.string.ledger_title),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() },
          )
          Text(
            stringResource(R.string.ledger_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    if (availableTabs.size > 1) {
      val scopeTabs = availableTabs.map { tab ->
        val label = when (tab) {
          LedgerTabFilter.COMPANY -> stringResource(R.string.ledger_scope_company)
          LedgerTabFilter.PERSONAL -> stringResource(R.string.ledger_scope_personal)
          LedgerTabFilter.SHARED -> stringResource(R.string.ledger_scope_shared_short)
        }
        SlidingTabItem(
          label = label,
          testTag = "ledger_scope_${tab.name.lowercase()}",
        )
      }
      SlidingSegmentedTabs(
        items = scopeTabs,
        selectedIndex = safeTabIndex,
        onSelect = onSelectTab,
      )
      Spacer(Modifier.height(10.dp))
    }

    val listState = rememberLazyListState()
    Box(modifier = Modifier.weight(1f)) {
    LazyColumn(
      state = listState,
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(bottom = 72.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (!uiState.errorMessage.isNullOrBlank()) {
        item(key = "ledger_error_banner") {
          LedgerErrorBanner(
            message = uiState.errorMessage,
            onRetry = onRetry,
            onDismiss = onDismissError,
          )
        }
      }

      if (sharedLedgerEnabled && uiState.pendingEmailInvites.isNotEmpty()) {
        item(key = "pending_invites_hdr") {
          MinimalSectionHeader(
            stringResource(R.string.ledger_pending_invites_header, uiState.pendingEmailInvites.size),
          )
        }
        items(uiState.pendingEmailInvites, key = { "inv_${it.id}" }) { inv ->
          MinimalCard(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
            contentPadding = 14.dp,
            modifier = Modifier.testTag("ledger_pending_invite_card_${inv.id}"),
          ) {
            Text(
              stringResource(R.string.ledger_invite_card_title, inv.ownerDisplayName),
              style = MaterialTheme.typography.titleSmall,
            )
            Text(
              stringResource(R.string.ledger_invite_card_body),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = { onDeclineEmailInvite(inv) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("ledger_decline_email_invite"),
              ) {
                Text(stringResource(R.string.ledger_decline))
              }
              Button(
                onClick = { onAcceptEmailInvite(inv) },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("ledger_accept_email_invite"),
              ) {
                Text(stringResource(R.string.ledger_accept))
              }
            }
          }
        }
      }

      item(key = "summary_card") {
        LedgerThreeMetricCard(
          summary = activeSummary,
          headlineOverride = activeSummary.netHeadline,
        )
      }

      val canAddInActiveTab = activeTab == LedgerTabFilter.PERSONAL || (activeTab == LedgerTabFilter.COMPANY && isCompanyOwner)
      if (activeTab == LedgerTabFilter.COMPANY) {
        item(key = "company_payroll_note") {
          Text(
            text = stringResource(
              if (isCompanyOwner) R.string.ledger_company_payroll_note else R.string.ledger_company_staff_note,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
          )
        }
      }

      if (canAddInActiveTab || sharedLedgerEnabled) {
        item(key = "actions_row") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            if (canAddInActiveTab) {
              Button(
                onClick = onAddContact,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("ledger_add_contact_button"),
              ) {
                Icon(Icons.Outlined.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.ledger_add_contact), maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
            if (sharedLedgerEnabled) {
              OutlinedButton(
                onClick = onJoinByCode,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("ledger_join_code_button"),
              ) {
                Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.ledger_join_code), maxLines = 1, overflow = TextOverflow.Ellipsis)
              }
            }
          }
        }
      }



      if (uiState.isLoading) {
        item(key = "loading") {
          ListSkeletonLoader(
            itemCount = 4,
            modifier = Modifier.padding(vertical = 8.dp),
          )
        }
      } else if (filteredList.isEmpty()) {
        item(key = "empty_state") {
          val isStaffCompanyEmpty = activeTab == LedgerTabFilter.COMPANY && !isCompanyOwner
          MinimalEmptyState(
            icon = Icons.Outlined.AccountBalanceWallet,
            title = when {
              isStaffCompanyEmpty -> stringResource(R.string.ledger_company_staff_empty_title)
              activeTab == LedgerTabFilter.SHARED -> stringResource(R.string.ledger_shared_empty_title)
              else -> stringResource(R.string.ledger_empty_title)
            },
            subtitle = when {
              isStaffCompanyEmpty -> stringResource(R.string.ledger_company_staff_empty_body)
              activeTab == LedgerTabFilter.SHARED -> stringResource(R.string.ledger_shared_empty_body)
              else -> stringResource(R.string.ledger_empty_body)
            },
            actionLabel = when {
              isStaffCompanyEmpty -> null
              activeTab == LedgerTabFilter.SHARED -> stringResource(R.string.ledger_join_code)
              else -> stringResource(R.string.ledger_add_contact)
            },
            onAction = when {
              isStaffCompanyEmpty -> null
              activeTab == LedgerTabFilter.SHARED -> onJoinByCode
              else -> onAddContact
            },
          )
        }
      } else {
        items(filteredList, key = { it.id }) { rel ->
          val isCreator = rel.ownerUid == currentUserId
          val summary = LedgerCalculator.balanceSummary(rel, isCreator)
          val isSelected = selectedRelationshipId == rel.id
          LedgerContactRow(
            relationship = rel,
            summary = summary,
            isCreator = isCreator,
            isSelected = isSelected,
            onClick = { onSelectRelationship(rel) },
          )
        }
      }
    }
    BackToTopButton(
      listState = listState,
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(bottom = 12.dp),
    )
    }

    if (filteredList.isNotEmpty() || searchQuery.isNotBlank() || !uiState.isLoading) {
      ThumbSearchDock(
        query = searchQuery,
        onQueryChange = onSearchChange,
        placeholder = stringResource(R.string.ledger_search_hint),
        searchTestTag = "ledger_search_input",
      )
    }
  }
}

@Composable
private fun LedgerThreeMetricCard(
  summary: LedgerCalculator.BalanceSummary,
  headlineOverride: String? = null,
) {
  val headline = headlineOverride ?: summary.netHeadline
  val netColor = when (summary.direction) {
    LedgerCalculator.BalanceDirection.RECEIVABLE -> MaterialTheme.colorScheme.secondary
    LedgerCalculator.BalanceDirection.PAYABLE -> MaterialTheme.colorScheme.error
    LedgerCalculator.BalanceDirection.SETTLED -> MaterialTheme.colorScheme.onSurface
  }
  MinimalCard(contentPadding = 16.dp) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text(
          stringResource(R.string.ledger_receive_label),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          LedgerCalculator.formatPaise(summary.receivablePaise),
          style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono),
          color = MaterialTheme.colorScheme.secondary,
          fontWeight = FontWeight.Bold,
        )
      }
      Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
          stringResource(R.string.ledger_pay_label),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          LedgerCalculator.formatPaise(summary.payablePaise),
          style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono),
          color = MaterialTheme.colorScheme.error,
          fontWeight = FontWeight.Bold,
        )
      }
      Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
        Text(
          stringResource(R.string.ledger_net_label),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          LedgerCalculator.formatPaise(summary.netPaise, includeSign = true),
          style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono),
          color = netColor,
          fontWeight = FontWeight.Bold,
        )
      }
    }
    HairlineDivider()
    Text(
      text = headline,
      style = MaterialTheme.typography.bodyMedium,
      fontWeight = FontWeight.SemiBold,
      color = netColor,
      modifier = Modifier.testTag("ledger_balance_headline"),
    )
  }
}

@Composable
private fun LedgerContactRow(
  relationship: LedgerRelationship,
  summary: LedgerCalculator.BalanceSummary,
  isCreator: Boolean,
  isSelected: Boolean,
  onClick: () -> Unit,
) {
  val title = if (isCreator) relationship.contactName else relationship.ownerDisplayName
  val subtitle = if (isCreator) {
    listOfNotNull(
      relationship.relationshipLabel.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() },
      relationship.contactMobile.takeIf { it.isNotBlank() },
    ).joinToString(" • ")
  } else {
    stringResource(
      if (relationship.scopeType == LedgerScopeType.COMPANY.name) R.string.ledger_scope_company
      else R.string.ledger_scope_shared,
    )
  }
  val pillTone = when (summary.direction) {
    LedgerCalculator.BalanceDirection.RECEIVABLE -> PillTone.SUCCESS
    LedgerCalculator.BalanceDirection.PAYABLE -> PillTone.DANGER
    LedgerCalculator.BalanceDirection.SETTLED -> PillTone.NEUTRAL
  }

  MinimalCard(
    onClick = onClick,
    containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    else MaterialTheme.colorScheme.surface,
    contentPadding = 14.dp,
    modifier = Modifier.testTag("ledger_contact_row_${relationship.id}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      InitialsAvatar(name = title)
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          title,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          summary.netHeadline,
          style = MaterialTheme.typography.labelMedium,
          color = when (summary.direction) {
            LedgerCalculator.BalanceDirection.RECEIVABLE -> MaterialTheme.colorScheme.secondary
            LedgerCalculator.BalanceDirection.PAYABLE -> MaterialTheme.colorScheme.error
            LedgerCalculator.BalanceDirection.SETTLED -> MaterialTheme.colorScheme.onSurfaceVariant
          },
          fontWeight = FontWeight.SemiBold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          LedgerCalculator.formatPaise(summary.netPaise, includeSign = true),
          style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMono),
          fontWeight = FontWeight.Bold,
        )
        if (isCreator && relationship.shareStatus == LedgerShareStatus.CONNECTED.name) {
          StatusPill(stringResource(R.string.ledger_status_connected), tone = PillTone.SUCCESS)
        } else if (isCreator && relationship.shareStatus == LedgerShareStatus.INVITED.name) {
          StatusPill(stringResource(R.string.ledger_status_invited), tone = PillTone.WARNING)
        } else if (summary.direction == LedgerCalculator.BalanceDirection.SETTLED) {
          StatusPill("Settled", tone = pillTone)
        }
      }
      Icon(
        Icons.Default.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(18.dp),
      )
    }
  }
}

@Composable
private fun LedgerErrorBanner(
  message: String,
  onRetry: () -> Unit,
  onDismiss: () -> Unit,
) {
  MinimalCard(
    containerColor = MaterialTheme.colorScheme.errorContainer,
    contentPadding = 14.dp,
    modifier = Modifier.testTag("ledger_error_banner"),
  ) {
    Text(
      text = stringResource(R.string.ledger_error_title),
      style = MaterialTheme.typography.titleSmall,
      color = MaterialTheme.colorScheme.onErrorContainer,
    )
    Text(
      text = message,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onErrorContainer,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(
        onClick = onRetry,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag("ledger_error_retry_button"),
      ) {
        Text(stringResource(R.string.ledger_retry))
      }
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.heightIn(min = 48.dp).testTag("ledger_error_dismiss_button"),
      ) {
        Text(
          stringResource(R.string.ledger_dismiss),
          color = MaterialTheme.colorScheme.onErrorContainer,
        )
      }
    }
  }
}

@Composable
private fun LedgerDetailView(
  relationship: LedgerRelationship,
  entries: List<LedgerEntry>,
  auditEvents: List<LedgerAuditEvent>,
  isViewerCreator: Boolean,
  sharedLedgerEnabled: Boolean,
  errorMessage: String?,
  showBackButton: Boolean,
  onBack: () -> Unit,
  onRecordEntry: (LedgerDirection) -> Unit,
  onShare: () -> Unit,
  onReverseEntry: (LedgerEntry) -> Unit,
  onDeleteEmptyContact: () -> Unit,
  onDisconnect: () -> Unit,
  onRetry: () -> Unit,
  onDismissError: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val summary = remember(relationship, isViewerCreator) {
    LedgerCalculator.balanceSummary(relationship, isViewerCreator)
  }
  val title = summary.counterpartyName
  var auditExpanded by remember { mutableStateOf(false) }
  var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
  LaunchedEffect(entries, nowMs) {
    val nextExpiry = LedgerCalculator.nextReversedExpiryMs(entries, nowMs) ?: return@LaunchedEffect
    val waitMs = (nextExpiry - nowMs).coerceAtLeast(1L)
    delay(waitMs)
    nowMs = System.currentTimeMillis()
  }
  val visibleEntries = remember(entries, nowMs) {
    LedgerCalculator.visibleEntries(entries, nowMs)
  }
  val hiddenReversedCount = entries.size - visibleEntries.size

  val detailListState = rememberLazyListState()
  Column(
    modifier = modifier
      .fillMaxSize()
      .leftEdgeSwipeBack(enabled = showBackButton, onBack = onBack),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(top = 6.dp, bottom = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (showBackButton) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("ledger_detail_back_button")) {
          Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.ledger_back))
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          title,
          style = MaterialTheme.typography.titleLarge,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.semantics { heading() },
        )
        if (isViewerCreator) {
          Text(
            listOfNotNull(
              relationship.contactMobile.takeIf { it.isNotBlank() },
              relationship.contactEmail?.takeIf { it.isNotBlank() },
            ).joinToString(" • "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        } else {
          Text(
            stringResource(
              if (relationship.scopeType == LedgerScopeType.COMPANY.name) R.string.ledger_company_staff_readonly_note
              else R.string.ledger_readonly_note,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
          )
        }
      }
      if (isViewerCreator) {
        if (sharedLedgerEnabled) {
          IconButton(onClick = onShare, modifier = Modifier.testTag("ledger_share_button")) {
            Icon(Icons.Outlined.Share, contentDescription = stringResource(R.string.ledger_share))
          }
        }
      } else if (relationship.scopeType != LedgerScopeType.COMPANY.name) {
        IconButton(onClick = onDisconnect, modifier = Modifier.testTag("ledger_disconnect_button")) {
          Icon(
            Icons.Outlined.LinkOff,
            contentDescription = stringResource(R.string.ledger_disconnect),
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }

    Box(modifier = Modifier.weight(1f)) {
    LazyColumn(
      state = detailListState,
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(bottom = 72.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      if (!errorMessage.isNullOrBlank()) {
        item(key = "detail_error_banner") {
          LedgerErrorBanner(
            message = errorMessage,
            onRetry = onRetry,
            onDismiss = onDismissError,
          )
        }
      }

      item(key = "detail_summary") {
        LedgerThreeMetricCard(summary = summary)
      }

      if (isViewerCreator) {
        item(key = "action_buttons") {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = { onRecordEntry(LedgerDirection.GIVEN) },
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .testTag("ledger_record_given_button"),
            ) {
              Icon(Icons.Default.ArrowUpward, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(stringResource(R.string.ledger_given))
            }
            OutlinedButton(
              onClick = { onRecordEntry(LedgerDirection.RECEIVED) },
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 50.dp)
                .testTag("ledger_record_received_button"),
            ) {
              Icon(Icons.Default.ArrowDownward, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(Modifier.width(6.dp))
              Text(stringResource(R.string.ledger_received))
            }
          }
        }
      }

      item(key = "history_hdr") {
        MinimalSectionHeader(stringResource(R.string.ledger_history_header))
      }

      if (visibleEntries.isEmpty()) {
        item(key = "empty_history") {
          if (hiddenReversedCount > 0) {
            MinimalEmptyState(
              icon = Icons.Outlined.AccountBalanceWallet,
              title = stringResource(R.string.ledger_no_visible_entries_title),
              subtitle = stringResource(R.string.ledger_no_visible_entries_body),
            )
          } else {
            MinimalEmptyState(
              icon = Icons.Outlined.AccountBalanceWallet,
              title = "No entries yet",
              subtitle = if (isViewerCreator) {
                stringResource(R.string.ledger_history_empty)
              } else {
                "No transactions have been recorded in this shared ledger yet."
              },
            )
          }
        }
      } else {
        items(visibleEntries, key = { it.id }) { entry ->
          val display = LedgerCalculator.formatEntryForViewer(entry, title, isViewerCreator)
          LedgerEntryCard(
            display = display,
            canReverse = isViewerCreator && !entry.isReversal && !entry.isReversed,
            onReverse = { onReverseEntry(entry) },
          )
        }
        if (hiddenReversedCount > 0) {
          item(key = "reversed_hidden_note") {
            Text(
              text = stringResource(R.string.ledger_reversed_hidden_note),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier
                .padding(horizontal = 4.dp, vertical = 2.dp)
                .testTag("ledger_reversed_hidden_note"),
            )
          }
        }
      }

      if (auditEvents.isNotEmpty()) {
        item(key = "audit_toggle") {
          Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .clip(RoundedCornerShape(12.dp))
              .clickable(role = Role.Button) { auditExpanded = !auditExpanded }
              .testTag("ledger_audit_toggle"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(Icons.Outlined.History, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(
                  stringResource(R.string.ledger_audit_header) + " (${auditEvents.size})",
                  style = MaterialTheme.typography.labelLarge,
                )
              }
              Icon(
                if (auditExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = null,
              )
            }
          }
          androidx.compose.animation.AnimatedVisibility(visible = auditExpanded) {
            MinimalCard(
              contentPadding = 12.dp,
              modifier = Modifier.padding(top = 8.dp),
            ) {
              auditEvents.forEachIndexed { idx, ev ->
                if (idx > 0) HairlineDivider()
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                  Text(ev.summary, style = MaterialTheme.typography.bodySmall)
                  val timeText = ev.createdAt?.toDate()?.let {
                    SimpleDateFormat("d MMM yyyy, hh:mm a", Locale.ENGLISH).format(it)
                  }.orEmpty()
                  Text(
                    listOfNotNull(ev.actorName.takeIf { it.isNotBlank() }, timeText.takeIf { it.isNotBlank() })
                      .joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }

      if (isViewerCreator && relationship.entryCount == 0L && relationship.shareStatus == LedgerShareStatus.PRIVATE.name) {
        item(key = "delete_empty") {
          TextButton(
            onClick = onDeleteEmptyContact,
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("ledger_delete_empty_contact_button"),
          ) {
            Icon(
              Icons.Outlined.DeleteOutline,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.error,
              modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
              stringResource(R.string.ledger_delete_empty_contact),
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      }
    }
    BackToTopButton(
      listState = detailListState,
      modifier = Modifier
        .align(Alignment.BottomEnd)
        .padding(bottom = 12.dp),
    )
    }
  }
}

@Composable
private fun LedgerEntryCard(
  display: LedgerCalculator.EntryDisplay,
  canReverse: Boolean,
  onReverse: () -> Unit,
) {
  val entry = display.entry
  val isGiven = display.viewerDirection == LedgerDirection.GIVEN
  val amountColor = when {
    display.isReversed || display.isReversal -> MaterialTheme.colorScheme.onSurfaceVariant
    isGiven -> MaterialTheme.colorScheme.secondary
    else -> MaterialTheme.colorScheme.primary
  }
  val iconBg = when {
    display.isReversed || display.isReversal -> MaterialTheme.colorScheme.surfaceVariant
    isGiven -> MaterialTheme.colorScheme.secondaryContainer
    else -> MaterialTheme.colorScheme.primaryContainer
  }

  MinimalCard(contentPadding = 14.dp, modifier = Modifier.testTag("ledger_entry_${entry.id}")) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Box(
        modifier = Modifier
          .size(38.dp)
          .clip(RoundedCornerShape(10.dp))
          .background(iconBg),
        contentAlignment = Alignment.Center,
      ) {
        Icon(
          imageVector = when {
            display.isReversal -> Icons.Outlined.Undo
            isGiven -> Icons.Default.ArrowUpward
            else -> Icons.Default.ArrowDownward
          },
          contentDescription = null,
          tint = amountColor,
          modifier = Modifier.size(18.dp),
        )
      }
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
          text = display.headline,
          style = MaterialTheme.typography.titleSmall.copy(
            textDecoration = if (display.isReversed) TextDecoration.LineThrough else TextDecoration.None,
          ),
          color = if (display.isReversed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "${formatIsoDateForDisplay(entry.date)} • ${entry.categoryName}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!entry.note.isNullOrBlank()) {
          Text(
            text = entry.note,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
          )
        }
        if (display.isReversed) {
          StatusPill(stringResource(R.string.ledger_reversed_badge), tone = PillTone.NEUTRAL)
        } else if (display.isReversal) {
          StatusPill(stringResource(R.string.ledger_reversal_badge), tone = PillTone.WARNING)
        }
        if (!entry.reversalReason.isNullOrBlank()) {
          Text(
            text = "Reason: ${entry.reversalReason}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
      if (canReverse) {
        IconButton(
          onClick = onReverse,
          modifier = Modifier.testTag("ledger_reverse_entry_${entry.id}"),
        ) {
          Icon(
            Icons.Outlined.Undo,
            contentDescription = stringResource(R.string.ledger_reverse_action),
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}
