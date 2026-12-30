package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.example.R
import com.example.data.preferences.AppLanguage
import com.example.support.ContactSupportHelper
import com.example.support.FeatureCustomizationDetails
import com.example.support.SupportCategory
import com.example.ui.components.HairlineDivider
import com.example.ui.components.MinimalSectionHeader
import com.example.ui.theme.Spacing

private data class SupportCategoryMeta(
  val category: SupportCategory,
  val icon: ImageVector,
  val titleRes: Int,
  val descRes: Int,
)

private val SupportCategories = listOf(
  SupportCategoryMeta(
    category = SupportCategory.FEATURE_CUSTOMISATION,
    icon = Icons.Outlined.Tune,
    titleRes = R.string.support_cat_customisation_title,
    descRes = R.string.support_cat_customisation_desc,
  ),
  SupportCategoryMeta(
    category = SupportCategory.NEW_FEATURE_SUGGESTION,
    icon = Icons.Outlined.Lightbulb,
    titleRes = R.string.support_cat_suggestion_title,
    descRes = R.string.support_cat_suggestion_desc,
  ),
  SupportCategoryMeta(
    category = SupportCategory.TECHNICAL_ISSUE,
    icon = Icons.Outlined.BugReport,
    titleRes = R.string.support_cat_technical_title,
    descRes = R.string.support_cat_technical_desc,
  ),
  SupportCategoryMeta(
    category = SupportCategory.GENERAL_QUERY,
    icon = Icons.Outlined.HelpOutline,
    titleRes = R.string.support_cat_general_title,
    descRes = R.string.support_cat_general_desc,
  ),
  SupportCategoryMeta(
    category = SupportCategory.OTHER_ASSISTANCE,
    icon = Icons.Outlined.SupportAgent,
    titleRes = R.string.support_cat_other_title,
    descRes = R.string.support_cat_other_desc,
  ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactSupportSheet(
  selectedLanguage: AppLanguage,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

  var selectedCategoryName by rememberSaveable { mutableStateOf(SupportCategory.FEATURE_CUSTOMISATION.name) }
  val selectedCategory = SupportCategory.entries.firstOrNull { it.name == selectedCategoryName }
    ?: SupportCategory.FEATURE_CUSTOMISATION

  var featureName by rememberSaveable { mutableStateOf("") }
  var currentBehavior by rememberSaveable { mutableStateOf("") }
  var expectedBehavior by rememberSaveable { mutableStateOf("") }
  var reason by rememberSaveable { mutableStateOf("") }
  var additionalNotes by rememberSaveable { mutableStateOf("") }
  var generalMessage by rememberSaveable { mutableStateOf("") }
  var actionError by rememberSaveable { mutableStateOf<String?>(null) }

  val whatsappUnavailableText = stringResource(
    R.string.support_whatsapp_unavailable,
    ContactSupportHelper.WHATSAPP_DISPLAY,
  )
  val emailUnavailableText = stringResource(
    R.string.support_email_unavailable,
    ContactSupportHelper.SUPPORT_EMAIL,
  )
  val callUnavailableText = stringResource(
    R.string.support_call_unavailable,
    ContactSupportHelper.PHONE_DISPLAY,
  )

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surface,
  ) {
    val sheetView = LocalView.current
    val lightBars = MaterialTheme.colorScheme.background.luminance() > 0.5f
    SideEffect {
      val window = generateSequence(sheetView.parent) { it.parent }
        .filterIsInstance<DialogWindowProvider>().firstOrNull()?.window ?: return@SideEffect
      WindowCompat.getInsetsController(window, sheetView).isAppearanceLightStatusBars = lightBars
    }

    val focusManager = LocalFocusManager.current
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .imePadding()
        .navigationBarsPadding()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = Spacing.l, vertical = Spacing.s),
      verticalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.support_title),
            style = MaterialTheme.typography.headlineSmall,
          )
          Text(
            text = stringResource(R.string.support_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        TextButton(
          onClick = onDismiss,
          modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag("close_support_button"),
        ) {
          Text(stringResource(R.string.support_close))
        }
      }

      MinimalSectionHeader(stringResource(R.string.support_category_heading))

      Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        SupportCategories.forEach { meta ->
          val isSelected = selectedCategory == meta.category
          Surface(
            onClick = {
              selectedCategoryName = meta.category.name
              actionError = null
            },
            shape = RoundedCornerShape(14.dp),
            color = if (isSelected) {
              MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
              MaterialTheme.colorScheme.surface
            },
            border = BorderStroke(
              width = if (isSelected) 1.5.dp else 1.dp,
              color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
            ),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("support_category_${meta.category.name.lowercase()}"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.m, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Icon(
                imageVector = meta.icon,
                contentDescription = null,
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(meta.titleRes),
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                )
                Text(
                  text = stringResource(meta.descRes),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              if (isSelected) {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
              }
            }
          }
        }
      }

      AnimatedVisibility(visible = selectedCategory == SupportCategory.FEATURE_CUSTOMISATION) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
          HairlineDivider()
          MinimalSectionHeader(stringResource(R.string.support_custom_heading))
          OutlinedTextField(
            value = featureName,
            onValueChange = { featureName = it },
            label = { Text(stringResource(R.string.support_custom_feature_label)) },
            placeholder = { Text(stringResource(R.string.support_custom_feature_placeholder)) },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            keyboardActions = KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Down) }),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("support_custom_feature_input"),
          )
          OutlinedTextField(
            value = currentBehavior,
            onValueChange = { currentBehavior = it },
            label = { Text(stringResource(R.string.support_custom_current_label)) },
            placeholder = { Text(stringResource(R.string.support_custom_current_placeholder)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().testTag("support_custom_current_input"),
          )
          OutlinedTextField(
            value = expectedBehavior,
            onValueChange = { expectedBehavior = it },
            label = { Text(stringResource(R.string.support_custom_expected_label)) },
            placeholder = { Text(stringResource(R.string.support_custom_expected_placeholder)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().testTag("support_custom_expected_input"),
          )
          OutlinedTextField(
            value = reason,
            onValueChange = { reason = it },
            label = { Text(stringResource(R.string.support_custom_reason_label)) },
            placeholder = { Text(stringResource(R.string.support_custom_reason_placeholder)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().testTag("support_custom_reason_input"),
          )
          OutlinedTextField(
            value = additionalNotes,
            onValueChange = { additionalNotes = it },
            label = { Text(stringResource(R.string.support_custom_notes_label)) },
            placeholder = { Text(stringResource(R.string.support_custom_notes_placeholder)) },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth().testTag("support_custom_notes_input"),
          )
        }
      }

      AnimatedVisibility(visible = selectedCategory != SupportCategory.FEATURE_CUSTOMISATION) {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
          HairlineDivider()
          MinimalSectionHeader(stringResource(R.string.support_message_heading))
          OutlinedTextField(
            value = generalMessage,
            onValueChange = { generalMessage = it },
            placeholder = { Text(stringResource(R.string.support_message_placeholder)) },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("support_message_input"),
          )
        }
      }

      if (actionError != null) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.errorContainer,
          modifier = Modifier.fillMaxWidth().testTag("support_action_error"),
        ) {
          Text(
            text = actionError!!,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(horizontal = Spacing.m, vertical = 10.dp),
          )
        }
      }

      val buildSupportMessage: () -> String = {
        ContactSupportHelper.buildWhatsAppMessage(
          language = selectedLanguage,
          category = selectedCategory,
          userMessage = generalMessage,
          customization = if (selectedCategory == SupportCategory.FEATURE_CUSTOMISATION) {
            FeatureCustomizationDetails(
              featureName = featureName,
              currentBehavior = currentBehavior,
              expectedBehavior = expectedBehavior,
              reason = reason,
              additionalNotes = additionalNotes,
            )
          } else {
            null
          },
        )
      }

      Column(verticalArrangement = Arrangement.spacedBy(Spacing.s)) {
        Button(
          onClick = {
            actionError = null
            val opened = ContactSupportHelper.openWhatsApp(context, buildSupportMessage())
            if (!opened) {
              actionError = whatsappUnavailableText
            }
          },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .testTag("support_whatsapp_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Outlined.Chat,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.support_whatsapp_button, ContactSupportHelper.WHATSAPP_DISPLAY),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        OutlinedButton(
          onClick = {
            actionError = null
            val subject = ContactSupportHelper.buildEmailSubject(selectedLanguage, selectedCategory)
            val opened = ContactSupportHelper.openEmail(context, subject, buildSupportMessage())
            if (!opened) {
              actionError = emailUnavailableText
            }
          },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .testTag("support_email_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Email,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.support_email_button, ContactSupportHelper.SUPPORT_EMAIL),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }

        OutlinedButton(
          onClick = {
            actionError = null
            val opened = ContactSupportHelper.openDialer(context)
            if (!opened) {
              actionError = callUnavailableText
            }
          },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .testTag("support_call_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Call,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(8.dp))
          Text(
            text = stringResource(R.string.support_call_button, ContactSupportHelper.PHONE_DISPLAY),
            maxLines = 1,
          )
        }
      }

      Text(
        text = stringResource(R.string.support_whatsapp_disclaimer),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Spacer(Modifier.height(Spacing.l))
    }
  }
}
