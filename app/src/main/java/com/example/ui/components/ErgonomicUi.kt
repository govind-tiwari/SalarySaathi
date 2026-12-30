package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.R
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Reusable ModalBottomSheet container replacing centered AlertDialogs across the app.
 * Provides a swipe-down drag handle, keyboard-safe [imePadding], navigation bar clearance,
 * optional scrollable body, and a pinned bottom action slot.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BottomSheetDialogFrame(
  title: String,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  titleTestTag: String? = null,
  dismissible: Boolean = true,
  scrollable: Boolean = true,
  leadingIcon: @Composable (() -> Unit)? = null,
  headerAction: @Composable (() -> Unit)? = null,
  bottomBar: @Composable (ColumnScope.() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(
    skipPartiallyExpanded = true,
    confirmValueChange = { target -> target != SheetValue.Hidden || dismissible },
  )

  ModalBottomSheet(
    onDismissRequest = { if (dismissible) onDismiss() },
    sheetState = sheetState,
    dragHandle = { BottomSheetDefaults.DragHandle() },
    containerColor = MaterialTheme.colorScheme.surface,
    contentColor = MaterialTheme.colorScheme.onSurface,
    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    modifier = modifier,
  ) {
    val springEntry = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
      springEntry.animateTo(
        targetValue = 1f,
        animationSpec = spring(
          dampingRatio = Spring.DampingRatioLowBouncy,
          stiffness = Spring.StiffnessMediumLow,
        ),
      )
    }
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .graphicsLayer {
          val p = springEntry.value
          alpha = (0.3f + 0.7f * p).coerceIn(0f, 1f)
          translationY = (1f - p) * 28f
        }
        .imePadding()
        .navigationBarsPadding(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 20.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        if (leadingIcon != null) {
          leadingIcon()
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = if (titleTestTag != null) Modifier.testTag(titleTestTag) else Modifier,
          )
          if (!subtitle.isNullOrBlank()) {
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        if (headerAction != null) {
          headerAction()
        }
        IconButton(
          onClick = { if (dismissible) onDismiss() },
          enabled = dismissible,
          modifier = Modifier.size(48.dp),
        ) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = stringResource(R.string.ergonomics_close),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f, fill = false)
          .let { m -> if (scrollable) m.verticalScroll(rememberScrollState()) else m }
          .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
      )

      if (bottomBar != null) {
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
          content = bottomBar,
        )
      } else {
        Spacer(Modifier.height(16.dp))
      }
    }
  }
}

/**
 * Allows navigating back by swiping right anywhere along the left edge (within 32.dp),
 * without interfering with vertical list scrolling or horizontal carousels in the body.
 */
fun Modifier.leftEdgeSwipeBack(
  enabled: Boolean = true,
  onBack: () -> Unit,
): Modifier = composed {
  if (!enabled) return@composed this
  val density = LocalDensity.current
  val edgeWidthPx = with(density) { 32.dp.toPx() }
  val triggerDistancePx = with(density) { 64.dp.toPx() }

  pointerInput(enabled, onBack) {
    var tracking = false
    var totalDx = 0f
    var totalDy = 0f
    var triggered = false
    detectHorizontalDragGestures(
      onDragStart = { offset ->
        tracking = offset.x <= edgeWidthPx
        totalDx = 0f
        totalDy = 0f
        triggered = false
      },
      onDragEnd = {
        if (tracking && !triggered && totalDx >= triggerDistancePx && abs(totalDx) > abs(totalDy) * 1.2f) {
          triggered = true
          onBack()
        }
        tracking = false
      },
      onDragCancel = { tracking = false },
      onHorizontalDrag = { change, dragAmount ->
        if (!tracking || triggered) return@detectHorizontalDragGestures
        totalDx += dragAmount
        totalDy += abs(change.position.y - change.previousPosition.y)
        if (totalDx > 16f && totalDx > totalDy * 1.2f) {
          change.consume()
        }
        if (totalDx >= triggerDistancePx && abs(totalDx) > abs(totalDy) * 1.2f) {
          triggered = true
          onBack()
        }
      },
    )
  }
}

/**
 * Floating back-to-top button that appears once a [LazyListState] has scrolled down.
 */
@Composable
fun BackToTopButton(
  listState: LazyListState,
  modifier: Modifier = Modifier,
  thresholdIndex: Int = 4,
  testTag: String = "back_to_top_button",
) {
  val scope = rememberCoroutineScope()
  val showButton by remember(listState, thresholdIndex) {
    derivedStateOf {
      listState.firstVisibleItemIndex >= thresholdIndex
    }
  }
  val label = stringResource(R.string.ergonomics_back_to_top)

  AnimatedVisibility(
    visible = showButton,
    enter = fadeIn() + slideInVertically { it / 2 },
    exit = fadeOut() + slideOutVertically { it / 2 },
    modifier = modifier,
  ) {
    SmallFloatingActionButton(
      onClick = {
        scope.launch { listState.animateScrollToItem(0) }
      },
      shape = CircleShape,
      containerColor = MaterialTheme.colorScheme.secondaryContainer,
      contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
      modifier = Modifier
        .size(48.dp)
        .pointerPressBounce(0.93f)
        .semantics { contentDescription = label }
        .testTag(testTag),
    ) {
      Icon(
        imageVector = Icons.Outlined.KeyboardArrowUp,
        contentDescription = label,
      )
    }
  }
}

/**
 * Thumb-zone bottom search dock with optional trailing filter button.
 * Rides above the keyboard automatically via [imePadding].
 */
@Composable
fun ThumbSearchDock(
  query: String,
  onQueryChange: (String) -> Unit,
  placeholder: String,
  searchTestTag: String,
  modifier: Modifier = Modifier,
  activeFilterCount: Int = 0,
  onOpenFilters: (() -> Unit)? = null,
  filterTestTag: String = "open_filters_button",
) {
  val focusManager = LocalFocusManager.current
  Surface(
    color = MaterialTheme.colorScheme.surface,
    tonalElevation = 2.dp,
    shadowElevation = 4.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier
      .fillMaxWidth()
      .imePadding(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = {
          Text(
            text = placeholder,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
          )
        },
        leadingIcon = {
          Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        },
        trailingIcon = if (query.isNotEmpty()) {
          {
            IconButton(
              onClick = { onQueryChange("") },
              modifier = Modifier.size(48.dp),
            ) {
              Icon(
                imageVector = Icons.Outlined.Close,
                contentDescription = stringResource(R.string.ergonomics_clear_search),
              )
            }
          }
        } else {
          null
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
          focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
          unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
          focusedBorderColor = MaterialTheme.colorScheme.primary,
          unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        ),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
        modifier = Modifier
          .weight(1f)
          .heightIn(min = 48.dp)
          .testTag(searchTestTag),
      )
      if (onOpenFilters != null) {
        FilterSheetButton(
          activeCount = activeFilterCount,
          onClick = onOpenFilters,
          testTag = filterTestTag,
        )
      }
    }
  }
}

/**
 * Compact, accessible Filter trigger showing an active count badge when filters are applied.
 */
@Composable
fun FilterSheetButton(
  activeCount: Int,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  testTag: String = "open_filters_button",
) {
  val label = if (activeCount > 0) {
    stringResource(R.string.ergonomics_filter_count, activeCount)
  } else {
    stringResource(R.string.ergonomics_filter)
  }
  if (activeCount > 0) {
    FilledTonalButton(
      onClick = onClick,
      shape = RoundedCornerShape(14.dp),
      modifier = modifier
        .heightIn(min = 48.dp)
        .pointerPressBounce(0.96f)
        .testTag(testTag),
    ) {
      Icon(
        imageVector = Icons.Outlined.FilterList,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(label, maxLines = 1)
    }
  } else {
    OutlinedButton(
      onClick = onClick,
      shape = RoundedCornerShape(14.dp),
      modifier = modifier
        .heightIn(min = 48.dp)
        .pointerPressBounce(0.96f)
        .testTag(testTag),
    ) {
      Icon(
        imageVector = Icons.Outlined.FilterList,
        contentDescription = null,
        modifier = Modifier.size(18.dp),
      )
      Spacer(Modifier.width(6.dp))
      Text(label, maxLines = 1)
    }
  }
}

/**
 * Standard Material 3 bottom sheet for filters, keeping filter controls out of crowded headers.
 */
@Composable
fun FilterBottomSheet(
  title: String = stringResource(R.string.ergonomics_filters),
  activeCount: Int = 0,
  onClearAll: (() -> Unit)? = null,
  onDismiss: () -> Unit,
  content: @Composable ColumnScope.() -> Unit,
) {
  BottomSheetDialogFrame(
    title = title,
    onDismiss = onDismiss,
    headerAction = if (onClearAll != null && activeCount > 0) {
      {
        TextButton(
          onClick = onClearAll,
          modifier = Modifier.heightIn(min = 48.dp),
        ) {
          Text(stringResource(R.string.ergonomics_clear_filters))
        }
      }
    } else {
      null
    },
    bottomBar = {
      Button(
        onClick = onDismiss,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
          .fillMaxWidth()
          .heightIn(min = 48.dp)
          .testTag("filter_sheet_done_button"),
      ) {
        Text(stringResource(R.string.ergonomics_apply_filters))
      }
    },
    content = content,
  )
}
