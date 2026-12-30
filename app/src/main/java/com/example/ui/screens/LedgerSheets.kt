package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.components.BottomSheetDialogFrame
import com.example.R
import com.example.data.model.Employee
import com.example.data.model.EmployeeStatus
import com.example.data.model.LedgerCategory
import com.example.data.model.LedgerCategoryOption
import com.example.data.model.LedgerDirection
import com.example.data.model.LedgerEntry
import com.example.data.model.LedgerInvite
import com.example.data.model.LedgerRelationship
import com.example.data.model.LedgerRelationshipLabel
import com.example.data.model.LedgerScopeType
import com.example.data.model.LedgerShareStatus
import com.example.data.model.currentDateIso
import com.example.domain.LedgerCalculator
import com.example.ui.components.CalendarDatePickerField
import com.example.ui.components.HairlineDivider
import com.example.ui.components.MinimalCard
import com.example.ui.components.PillTone
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMono
import com.example.utils.WhatsAppDeliveryHelper

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddLedgerContactSheet(
  scopeType: LedgerScopeType,
  existingInScope: List<LedgerRelationship>,
  companyEmployees: List<Employee>,
  isBusy: Boolean,
  onSave: (
    name: String,
    mobile: String,
    email: String?,
    label: LedgerRelationshipLabel,
    linkedEmployeeId: String?,
    done: (String?) -> Unit,
  ) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var name by remember { mutableStateOf("") }
  var mobile by remember { mutableStateOf("") }
  var email by remember { mutableStateOf("") }
  var selectedLabel by remember {
    mutableStateOf(
      if (scopeType == LedgerScopeType.COMPANY) LedgerRelationshipLabel.CUSTOMER else LedgerRelationshipLabel.PERSONAL,
    )
  }
  var linkedEmployeeId by remember { mutableStateOf<String?>(null) }
  var staffMenuOpen by remember { mutableStateOf(false) }
  var errorText by remember { mutableStateOf<String?>(null) }

  val activeStaff = remember(companyEmployees) {
    companyEmployees.filter { it.status == EmployeeStatus.ACTIVE.name }
  }
  val duplicate = remember(existingInScope, mobile, email) {
    if (LedgerCalculator.normalizeMobile(mobile).length >= 7 || !email.isBlank()) {
      LedgerCalculator.findDuplicateContact(existingInScope, mobile, email)
    } else null
  }

  ModalBottomSheet(
    onDismissRequest = { if (!isBusy) onDismiss() },
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(Icons.Outlined.PersonAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column {
          Text(stringResource(R.string.ledger_add_contact), style = MaterialTheme.typography.titleLarge)
          Text(
            if (scopeType == LedgerScopeType.COMPANY) stringResource(R.string.ledger_scope_company)
            else stringResource(R.string.ledger_scope_personal),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (scopeType == LedgerScopeType.COMPANY && activeStaff.isNotEmpty()) {
        ExposedDropdownMenuBox(
          expanded = staffMenuOpen,
          onExpandedChange = { staffMenuOpen = it },
        ) {
          val selectedName = activeStaff.firstOrNull { it.id == linkedEmployeeId }?.name.orEmpty()
          OutlinedTextField(
            value = selectedName,
            onValueChange = {},
            readOnly = true,
            label = { Text(stringResource(R.string.ledger_pick_staff)) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = staffMenuOpen) },
            modifier = Modifier
              .fillMaxWidth()
              .menuAnchor()
              .testTag("ledger_pick_staff_field"),
          )
          ExposedDropdownMenu(
            expanded = staffMenuOpen,
            onDismissRequest = { staffMenuOpen = false },
          ) {
            activeStaff.forEach { emp ->
              DropdownMenuItem(
                text = { Text("${emp.name} (${emp.mobile})") },
                onClick = {
                  linkedEmployeeId = emp.id
                  name = emp.name
                  mobile = emp.mobile
                  email = ""
                  selectedLabel = LedgerRelationshipLabel.EMPLOYEE
                  staffMenuOpen = false
                },
              )
            }
          }
        }
      }

      OutlinedTextField(
        value = name,
        onValueChange = {
          name = it
          errorText = null
        },
        label = { Text(stringResource(R.string.ledger_contact_name)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_contact_name_input"),
      )

      OutlinedTextField(
        value = mobile,
        onValueChange = {
          mobile = it
          errorText = null
        },
        label = { Text(stringResource(R.string.ledger_contact_mobile)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_contact_mobile_input"),
      )

      OutlinedTextField(
        value = email,
        onValueChange = {
          email = it
          errorText = null
        },
        label = { Text(stringResource(R.string.ledger_contact_email)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_contact_email_input"),
      )

      duplicate?.let { dup ->
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.tertiaryContainer,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = "A contact named ${dup.contactName} already uses this mobile or email in this ledger.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.padding(12.dp),
          )
        }
      }

      Text(
        text = stringResource(R.string.ledger_contact_relation),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        LedgerRelationshipLabel.entries.forEach { relLabel ->
          FilterChip(
            selected = selectedLabel == relLabel,
            onClick = { selectedLabel = relLabel },
            label = { Text(relLabel.label) },
            modifier = Modifier.testTag("ledger_label_${relLabel.name.lowercase()}"),
          )
        }
      }

      if (!errorText.isNullOrBlank()) {
        Text(
          text = errorText!!,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      Spacer(Modifier.height(4.dp))
      Button(
        onClick = {
          val cleanName = name.trim()
          val cleanMobile = mobile.trim()
          val cleanEmail = email.trim().takeIf { it.isNotEmpty() }
          when {
            cleanName.isEmpty() -> errorText = "Enter the person's name."
            LedgerCalculator.normalizeMobile(cleanMobile).length < 5 -> errorText = "Enter a valid mobile number."
            cleanEmail != null && !LedgerCalculator.isValidEmail(cleanEmail) -> errorText = "Enter a valid email address."
            else -> onSave(cleanName, cleanMobile, cleanEmail, selectedLabel, linkedEmployeeId) { err ->
              errorText = err
            }
          }
        },
        enabled = !isBusy,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("ledger_save_contact_button"),
      ) {
        if (isBusy) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary,
          )
          Spacer(Modifier.width(8.dp))
          Text(stringResource(R.string.ledger_saving))
        } else {
          Text(stringResource(R.string.ledger_save_contact))
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun RecordLedgerEntrySheet(
  contactName: String,
  initialDirection: LedgerDirection,
  customCategories: List<LedgerCategory>,
  isBusy: Boolean,
  onCreateCategory: (name: String, done: (LedgerCategory?, String?) -> Unit) -> Unit,
  onSave: (
    direction: LedgerDirection,
    amountPaise: Long,
    categoryId: String,
    categoryName: String,
    date: String,
    note: String?,
    clientRequestId: String,
    done: (String?) -> Unit,
  ) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var direction by remember { mutableStateOf(initialDirection) }
  var amountText by remember { mutableStateOf("") }
  val categories: List<LedgerCategoryOption> = remember(customCategories) {
    LedgerCalculator.mergeCategories(customCategories)
  }
  var selectedCategory by remember(categories) {
    mutableStateOf(categories.firstOrNull { it.id == "other" } ?: categories.first())
  }
  var dateIso by remember { mutableStateOf(currentDateIso()) }
  var note by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }
  var showCustomCatDialog by remember { mutableStateOf(false) }
  // Stable request ID prevents accidental duplicate money records on double-taps or network retries.
  val requestId = remember { LedgerCalculator.generateRequestId() }

  ModalBottomSheet(
    onDismissRequest = { if (!isBusy) onDismiss() },
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Column {
        Text(contactName, style = MaterialTheme.typography.titleLarge)
        Text(
          stringResource(R.string.ledger_subtitle),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
        SegmentedButton(
          selected = direction == LedgerDirection.GIVEN,
          onClick = { direction = LedgerDirection.GIVEN },
          shape = SegmentedButtonDefaults.itemShape(0, 2),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("ledger_dir_given"),
        ) {
          Text(stringResource(R.string.ledger_you_gave))
        }
        SegmentedButton(
          selected = direction == LedgerDirection.RECEIVED,
          onClick = { direction = LedgerDirection.RECEIVED },
          shape = SegmentedButtonDefaults.itemShape(1, 2),
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("ledger_dir_received"),
        ) {
          Text(stringResource(R.string.ledger_you_received))
        }
      }

      OutlinedTextField(
        value = amountText,
        onValueChange = {
          amountText = it
          errorText = null
        },
        label = { Text(stringResource(R.string.ledger_amount_label)) },
        placeholder = { Text("0") },
        singleLine = true,
        textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMono),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_amount_input"),
      )

      Text(
        text = stringResource(R.string.ledger_category_label),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        categories.forEach { cat ->
          FilterChip(
            selected = selectedCategory.id == cat.id,
            onClick = { selectedCategory = cat },
            label = { Text(cat.name) },
            modifier = Modifier.testTag("ledger_cat_${cat.id}"),
          )
        }
        FilterChip(
          selected = false,
          onClick = { showCustomCatDialog = true },
          leadingIcon = {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
          },
          label = { Text(stringResource(R.string.ledger_custom_category).removePrefix("+ ")) },
          modifier = Modifier.testTag("ledger_add_custom_category"),
        )
      }

      CalendarDatePickerField(
        value = dateIso,
        onDateSelected = { dateIso = it },
        label = stringResource(R.string.ledger_date_label),
        modifier = Modifier.fillMaxWidth(),
        testTagName = "ledger_date_field",
      )

      OutlinedTextField(
        value = note,
        onValueChange = { note = it.take(300) },
        label = { Text(stringResource(R.string.ledger_note_label)) },
        maxLines = 3,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_note_input"),
      )

      if (!errorText.isNullOrBlank()) {
        Text(
          text = errorText!!,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }

      Spacer(Modifier.height(4.dp))
      Button(
        onClick = {
          val paise = LedgerCalculator.parseRupeesToPaise(amountText)
          if (paise == null) {
            errorText = "Enter a valid amount greater than ₹0 (up to 2 decimal places)."
          } else {
            onSave(
              direction,
              paise,
              selectedCategory.id,
              selectedCategory.name,
              dateIso,
              note.trim().takeIf { it.isNotEmpty() },
              requestId,
            ) { err -> errorText = err }
          }
        },
        enabled = !isBusy,
        shape = RoundedCornerShape(12.dp),
        colors = ButtonDefaults.buttonColors(
          containerColor = if (direction == LedgerDirection.GIVEN) {
            MaterialTheme.colorScheme.secondary
          } else {
            MaterialTheme.colorScheme.primary
          },
          contentColor = if (direction == LedgerDirection.GIVEN) {
            MaterialTheme.colorScheme.onSecondary
          } else {
            MaterialTheme.colorScheme.onPrimary
          },
        ),
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("ledger_save_entry_button"),
      ) {
        if (isBusy) {
          CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.onPrimary,
          )
          Spacer(Modifier.width(8.dp))
          Text(stringResource(R.string.ledger_saving))
        } else {
          Text(stringResource(R.string.ledger_save_entry))
        }
      }
    }
  }

  if (showCustomCatDialog) {
    var catName by remember { mutableStateOf("") }
    var catErr by remember { mutableStateOf<String?>(null) }
    var savingCat by remember { mutableStateOf(false) }

    val focusManager = LocalFocusManager.current
    BottomSheetDialogFrame(
      title = stringResource(R.string.ledger_custom_category_title),
      dismissible = !savingCat,
      onDismiss = { if (!savingCat) showCustomCatDialog = false },
      bottomBar = {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedButton(
            onClick = { if (!savingCat) showCustomCatDialog = false },
            enabled = !savingCat,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp),
          ) {
            Text(stringResource(R.string.common_cancel))
          }
          Button(
            enabled = !savingCat,
            onClick = {
              val trimmed = catName.trim()
              if (trimmed.isEmpty()) {
                catErr = "Enter a category name."
              } else if (LedgerCalculator.isDuplicateCategory(trimmed, customCategories)) {
                catErr = "\"$trimmed\" already exists."
              } else {
                savingCat = true
                onCreateCategory(trimmed) { created, err ->
                  savingCat = false
                  if (created != null) {
                    selectedCategory = LedgerCategoryOption(id = created.slug, name = created.name, isCustom = true)
                    showCustomCatDialog = false
                  } else {
                    catErr = err
                  }
                }
              }
            },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 48.dp)
              .testTag("ledger_custom_cat_save"),
          ) {
            Text(stringResource(R.string.finance_save))
          }
        }
      },
    ) {
      OutlinedTextField(
        value = catName,
        onValueChange = {
          catName = it.take(40)
          catErr = null
        },
        label = { Text(stringResource(R.string.ledger_custom_category_hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
          capitalization = KeyboardCapitalization.Words,
          imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_custom_cat_input"),
      )
      if (!catErr.isNullOrBlank()) {
        Text(catErr!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareLedgerSheet(
  relationship: LedgerRelationship,
  isBusy: Boolean,
  onCreateInviteCode: (done: (code: String?, err: String?) -> Unit) -> Unit,
  onSendEmailInvite: (email: String, done: (String?) -> Unit) -> Unit,
  onRevokeOrCancel: (done: (String?) -> Unit) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  var emailInput by remember(relationship.id) {
    mutableStateOf(relationship.pendingEmail ?: relationship.contactEmail.orEmpty())
  }
  var latestCode by remember(relationship.id, relationship.activeInviteCode) {
    mutableStateOf(relationship.activeInviteCode)
  }
  var copied by remember { mutableStateOf(false) }
  var statusMsg by remember { mutableStateOf<String?>(null) }
  var errorMsg by remember { mutableStateOf<String?>(null) }

  val status = runCatching { LedgerShareStatus.valueOf(relationship.shareStatus) }
    .getOrDefault(LedgerShareStatus.PRIVATE)

  ModalBottomSheet(
    onDismissRequest = { if (!isBusy) onDismiss() },
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          stringResource(R.string.ledger_share_title, relationship.contactName),
          style = MaterialTheme.typography.titleLarge,
          modifier = Modifier.weight(1f),
        )
        StatusPill(
          text = when (status) {
            LedgerShareStatus.CONNECTED -> stringResource(R.string.ledger_status_connected)
            LedgerShareStatus.INVITED -> stringResource(R.string.ledger_status_invited)
            LedgerShareStatus.REVOKED -> stringResource(R.string.ledger_status_revoked)
            LedgerShareStatus.PRIVATE -> stringResource(R.string.ledger_status_private)
          },
          tone = when (status) {
            LedgerShareStatus.CONNECTED -> PillTone.SUCCESS
            LedgerShareStatus.INVITED -> PillTone.WARNING
            LedgerShareStatus.REVOKED -> PillTone.DANGER
            LedgerShareStatus.PRIVATE -> PillTone.NEUTRAL
          },
        )
      }

      Text(
        stringResource(R.string.ledger_share_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (status == LedgerShareStatus.CONNECTED) {
        MinimalCard(contentPadding = 14.dp) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Column {
              Text(stringResource(R.string.ledger_status_connected), style = MaterialTheme.typography.titleSmall)
              if (!relationship.linkedEmail.isNullOrBlank()) {
                Text(
                  relationship.linkedEmail,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
          OutlinedButton(
            onClick = {
              errorMsg = null
              onRevokeOrCancel { err ->
                if (err != null) errorMsg = err else statusMsg = "Access removed."
              }
            },
            enabled = !isBusy,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("ledger_revoke_access_button"),
          ) {
            Icon(Icons.Outlined.Block, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.ledger_revoke_access))
          }
        }
      } else {
        if (!latestCode.isNullOrBlank()) {
          MinimalCard(contentPadding = 14.dp) {
            Text(
              stringResource(R.string.ledger_invite_code_label),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = latestCode!!,
              style = MaterialTheme.typography.headlineSmall.copy(fontFamily = JetBrainsMono),
              fontWeight = FontWeight.Bold,
              modifier = Modifier.testTag("ledger_active_invite_code"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = {
                  clipboard.setText(AnnotatedString(latestCode!!))
                  copied = true
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("ledger_copy_code_button"),
              ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (copied) stringResource(R.string.shell_settings_copied) else stringResource(R.string.ledger_copy_code))
              }
              Button(
                onClick = {
                  val msg = "${relationship.ownerDisplayName} shared a ledger with you in SalarySaathi. " +
                    "Open the app, go to Ledger -> Enter invite code, and enter: ${latestCode!!}"
                  WhatsAppDeliveryHelper.shareText(context, relationship.contactMobile, msg)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                  .weight(1f)
                  .heightIn(min = 48.dp)
                  .testTag("ledger_whatsapp_share_button"),
              ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.shell_settings_share))
              }
            }
          }
        }

        Button(
          onClick = {
            errorMsg = null
            statusMsg = null
            copied = false
            onCreateInviteCode { code, err ->
              if (err != null) errorMsg = err else {
                latestCode = code
                statusMsg = "Single-use invite code ready."
              }
            }
          },
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("ledger_create_invite_button"),
        ) {
          Icon(Icons.Outlined.Key, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(stringResource(R.string.ledger_create_invite))
        }

        HairlineDivider()

        OutlinedTextField(
          value = emailInput,
          onValueChange = {
            emailInput = it
            errorMsg = null
          },
          label = { Text(stringResource(R.string.ledger_send_email_invite)) },
          placeholder = { Text("person@example.com") },
          singleLine = true,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
          leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("ledger_email_invite_input"),
        )
        OutlinedButton(
          onClick = {
            val clean = emailInput.trim()
            if (!LedgerCalculator.isValidEmail(clean)) {
              errorMsg = "Enter a valid email address."
            } else {
              errorMsg = null
              statusMsg = null
              onSendEmailInvite(clean) { err ->
                if (err != null) errorMsg = err else statusMsg = "Invitation sent to $clean."
              }
            }
          },
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("ledger_send_email_invite_button"),
        ) {
          Text(stringResource(R.string.ledger_send_email_invite))
        }

        if (status == LedgerShareStatus.INVITED) {
          TextButton(
            onClick = {
              errorMsg = null
              onRevokeOrCancel { err ->
                if (err != null) errorMsg = err else {
                  latestCode = null
                  statusMsg = "Pending invitation cancelled."
                }
              }
            },
            enabled = !isBusy,
            modifier = Modifier
              .fillMaxWidth()
              .heightIn(min = 48.dp)
              .testTag("ledger_cancel_invite_button"),
          ) {
            Text(stringResource(R.string.ledger_cancel_invite), color = MaterialTheme.colorScheme.error)
          }
        }
      }

      if (!statusMsg.isNullOrBlank()) {
        Text(statusMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
      }
      if (!errorMsg.isNullOrBlank()) {
        Text(errorMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JoinLedgerByCodeSheet(
  lookupResult: LedgerInvite?,
  lookupError: String?,
  isBusy: Boolean,
  onLookup: (String) -> Unit,
  onClearLookup: () -> Unit,
  onAccept: (LedgerInvite, done: (String?) -> Unit) -> Unit,
  onDismiss: () -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var codeText by remember { mutableStateOf("") }
  var acceptError by remember { mutableStateOf<String?>(null) }

  ModalBottomSheet(
    onDismissRequest = {
      if (!isBusy) {
        onClearLookup()
        onDismiss()
      }
    },
    sheetState = sheetState,
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp)
        .padding(bottom = 28.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(stringResource(R.string.ledger_join_sheet_title), style = MaterialTheme.typography.titleLarge)
      Text(
        stringResource(R.string.ledger_join_sheet_body),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedTextField(
        value = codeText,
        onValueChange = {
          codeText = it.uppercase().take(24)
          acceptError = null
          if (lookupResult != null) onClearLookup()
        },
        label = { Text(stringResource(R.string.ledger_invite_code_label)) },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMono),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("ledger_join_code_input"),
      )

      if (lookupResult == null) {
        Button(
          onClick = { onLookup(codeText) },
          enabled = !isBusy && codeText.trim().length >= 6,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag("ledger_lookup_code_button"),
        ) {
          Text(stringResource(R.string.ledger_lookup_code))
        }
      } else {
        MinimalCard(contentPadding = 14.dp) {
          Text(
            text = stringResource(R.string.ledger_invite_card_title, lookupResult.ownerDisplayName),
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = stringResource(R.string.ledger_invite_card_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = {
                onClearLookup()
                onDismiss()
              },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("ledger_join_decline_button"),
            ) {
              Text(stringResource(R.string.ledger_decline))
            }
            Button(
              onClick = {
                acceptError = null
                onAccept(lookupResult) { err -> acceptError = err }
              },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("ledger_join_accept_button"),
            ) {
              Text(stringResource(R.string.ledger_accept))
            }
          }
        }
      }

      val err = acceptError ?: lookupError
      if (!err.isNullOrBlank()) {
        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
      }
    }
  }
}

@Composable
fun ReverseEntryDialog(
  entry: LedgerEntry,
  isBusy: Boolean,
  onConfirm: (reason: String, done: (String?) -> Unit) -> Unit,
  onDismiss: () -> Unit,
) {
  var reason by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }

  val focusManager = LocalFocusManager.current
  BottomSheetDialogFrame(
    title = stringResource(R.string.ledger_reverse_title),
    dismissible = !isBusy,
    onDismiss = { if (!isBusy) onDismiss() },
    leadingIcon = { Icon(Icons.Outlined.Undo, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
    bottomBar = {
      // Keep destructive Reverse separated above the safe Cancel button.
      Button(
        enabled = !isBusy,
        colors = ButtonDefaults.buttonColors(
          containerColor = MaterialTheme.colorScheme.error,
          contentColor = MaterialTheme.colorScheme.onError,
        ),
        shape = RoundedCornerShape(12.dp),
        onClick = {
          if (reason.trim().length < 3) {
            errorText = "Enter a short reason (at least 3 characters)."
          } else {
            onConfirm(reason.trim()) { err -> errorText = err }
          }
        },
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("ledger_reverse_confirm_button"),
      ) {
        Text(stringResource(R.string.ledger_reverse_action))
      }
      Spacer(Modifier.height(6.dp))
      HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
      Spacer(Modifier.height(2.dp))
      OutlinedButton(
        onClick = { if (!isBusy) onDismiss() },
        enabled = !isBusy,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp),
      ) {
        Text(stringResource(R.string.common_cancel))
      }
    },
  ) {
    Text(
      stringResource(R.string.ledger_reverse_message, LedgerCalculator.formatPaise(entry.amountPaise)),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    OutlinedTextField(
      value = reason,
      onValueChange = {
        reason = it.take(300)
        errorText = null
      },
      label = { Text(stringResource(R.string.ledger_reverse_reason_label)) },
      placeholder = { Text("Entered wrong amount") },
      maxLines = 3,
      keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
      keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
      modifier = Modifier
        .fillMaxWidth()
        .testTag("ledger_reverse_reason_input"),
    )
    if (!errorText.isNullOrBlank()) {
      Text(errorText!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
  }
}
