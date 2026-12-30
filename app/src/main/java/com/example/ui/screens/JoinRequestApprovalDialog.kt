package com.example.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.Company
import com.example.data.model.Employee
import com.example.data.model.EmploymentType
import com.example.data.model.JoinRequest
import com.example.data.model.WorkspaceRole
import com.example.ui.components.BottomSheetDialogFrame
import com.example.ui.components.ConfirmActionDialog
import com.example.ui.components.FieldValidationText
import com.example.ui.components.MinimalCard

@Composable
fun JoinRequestApprovalDialog(
  company: Company,
  request: JoinRequest,
  unlinkedEmployees: List<Employee>,
  onApprove: (WorkspaceRole, String, Double, Employee?, (String?) -> Unit) -> Unit,
  onReject: ((String?) -> Unit) -> Unit,
  onReviewLater: () -> Unit,
) {
  val focusManager = LocalFocusManager.current
  var assignedRoleName by rememberSaveable(request.id) { mutableStateOf(WorkspaceRole.STAFF.name) }
  val assignedRole = WorkspaceRole.valueOf(assignedRoleName)
  var selectedEmployeeId by rememberSaveable(request.id) { mutableStateOf<String?>(null) }
  val selectedEmployee = unlinkedEmployees.firstOrNull { it.id == selectedEmployeeId }
  var employmentType by rememberSaveable(request.id) { mutableStateOf(EmploymentType.DAILY.name) }
  var rateText by rememberSaveable(request.id) { mutableStateOf("") }
  var busy by remember(request.id) { mutableStateOf(false) }
  var error by remember(request.id) { mutableStateOf<String?>(null) }
  var showDeclineConfirm by remember(request.id) { mutableStateOf(false) }

  if (showDeclineConfirm) {
    ConfirmActionDialog(
      title = stringResource(R.string.home_decline_title),
      message = stringResource(R.string.home_decline_message, request.requesterName, company.name),
      confirmLabel = stringResource(R.string.home_decline),
      isDestructive = true,
      isProcessing = busy,
      errorMessage = error,
      onConfirm = {
        busy = true
        error = null
        onReject { err ->
          busy = false
          if (err == null) {
            showDeclineConfirm = false
          } else {
            error = err
          }
        }
      },
      onDismiss = {
        showDeclineConfirm = false
        error = null
      },
    )
  }

  val canApprove = !busy && (selectedEmployee != null || (rateText.toDoubleOrNull() ?: 0.0) > 0.0)

  BottomSheetDialogFrame(
    title = stringResource(R.string.home_join_request),
    dismissible = !busy,
    onDismiss = { if (!busy) onReviewLater() },
    bottomBar = {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedButton(
          onClick = onReviewLater,
          enabled = !busy,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp),
        ) {
          Text(stringResource(R.string.home_later))
        }
        Button(
          onClick = {
            val rate = rateText.toDoubleOrNull() ?: 0.0
            busy = true
            error = null
            onApprove(assignedRole, employmentType, rate, selectedEmployee) { err ->
              busy = false
              error = err
            }
          },
          enabled = canApprove,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .weight(1.3f)
            .heightIn(min = 48.dp)
            .testTag("approve_join_button"),
        ) {
          Text(stringResource(R.string.home_approve))
        }
      }
    },
  ) {
    MinimalCard(contentPadding = 12.dp) {
      Text(request.requesterName, style = MaterialTheme.typography.titleSmall)
      Text(
        stringResource(R.string.home_dot_pair, request.requesterEmail, request.requesterPhone),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      if (!request.note.isNullOrBlank()) {
        Text(stringResource(R.string.home_note, request.note.orEmpty()), style = MaterialTheme.typography.bodySmall)
      }
      Text(
        stringResource(R.string.home_wants_to_join, company.name),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Text(stringResource(R.string.home_give_role), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FilterChip(
        selected = assignedRole == WorkspaceRole.STAFF,
        onClick = { assignedRoleName = WorkspaceRole.STAFF.name },
        label = { Text(stringResource(R.string.home_role_staff)) },
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag("assign_role_staff"),
      )
      FilterChip(
        selected = assignedRole == WorkspaceRole.MANAGER,
        onClick = { assignedRoleName = WorkspaceRole.MANAGER.name },
        label = { Text(stringResource(R.string.home_role_manager)) },
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag("assign_role_manager"),
      )
    }
    Text(
      stringResource(
        if (assignedRole == WorkspaceRole.MANAGER) R.string.home_manager_hint else R.string.home_staff_hint,
      ),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    if (unlinkedEmployees.isNotEmpty()) {
      Text(stringResource(R.string.home_link_existing), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        FilterChip(
          selected = selectedEmployee == null,
          onClick = { selectedEmployeeId = null },
          label = { Text(stringResource(R.string.home_add_as_new), maxLines = 1) },
          modifier = Modifier.heightIn(min = 48.dp),
        )
        unlinkedEmployees.forEach { emp ->
          FilterChip(
            selected = selectedEmployee?.id == emp.id,
            onClick = { selectedEmployeeId = emp.id },
            label = { Text(stringResource(R.string.home_name_with_detail, emp.name, emp.employeeCode), maxLines = 1) },
            modifier = Modifier.heightIn(min = 48.dp),
          )
        }
      }
    }

    if (selectedEmployee == null) {
      Text(stringResource(R.string.home_pay_type), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        FilterChip(
          selected = employmentType == EmploymentType.DAILY.name,
          onClick = { employmentType = EmploymentType.DAILY.name },
          label = { Text(stringResource(R.string.home_daily_wage)) },
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp),
        )
        FilterChip(
          selected = employmentType == EmploymentType.MONTHLY.name,
          onClick = { employmentType = EmploymentType.MONTHLY.name },
          label = { Text(stringResource(R.string.home_monthly)) },
          modifier = Modifier
            .weight(1f)
            .heightIn(min = 48.dp),
        )
      }

      OutlinedTextField(
        value = rateText,
        onValueChange = { rateText = it.filter { c -> c.isDigit() || c == '.' } },
        label = {
          Text(stringResource(if (employmentType == EmploymentType.DAILY.name) R.string.home_daily_wage_label else R.string.home_monthly_salary_label))
        },
        keyboardOptions = KeyboardOptions(
          keyboardType = KeyboardType.Decimal,
          imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        singleLine = true,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
      )
    }

    FieldValidationText(errorMessage = if (showDeclineConfirm) null else error)

    // Keep Decline separated from Approve and out of the bottom thumb bar.
    Spacer(Modifier.height(6.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    OutlinedButton(
      onClick = {
        error = null
        showDeclineConfirm = true
      },
      enabled = !busy,
      colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
      shape = RoundedCornerShape(12.dp),
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .testTag("decline_join_button"),
    ) {
      Text(stringResource(R.string.home_decline))
    }
  }
}
