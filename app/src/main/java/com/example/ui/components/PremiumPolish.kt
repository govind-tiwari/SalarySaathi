package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.Spacing
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Adds a subtle tactile spring scale-down when pressed so interactive elements react instantly.
 */
fun Modifier.pressBounce(
  interactionSource: MutableInteractionSource,
  pressedScale: Float = 0.965f,
): Modifier = composed {
  val isPressed by interactionSource.collectIsPressedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isPressed) pressedScale else 1f,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessHigh,
    ),
    label = "press_bounce_scale",
  )
  graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}

/**
 * Lightweight press-scale feedback for surfaces that handle their own touch/click gestures.
 */
fun Modifier.pointerPressBounce(pressedScale: Float = 0.975f): Modifier = composed {
  var pressed by remember { mutableStateOf(false) }
  val scale by animateFloatAsState(
    targetValue = if (pressed) pressedScale else 1f,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessHigh,
    ),
    label = "pointer_press_bounce",
  )
  pointerInput(Unit) {
    awaitPointerEventScope {
      while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        pressed = event.changes.any { it.pressed }
      }
    }
  }.graphicsLayer {
    scaleX = scale
    scaleY = scale
  }
}

/**
 * Renders a soft radial highlight that tracks the user's finger without intercepting clicks or scrolls.
 */
fun Modifier.touchGlow(
  glowColor: Color? = null,
  radiusPx: Float = 360f,
): Modifier = composed {
  val resolvedColor = glowColor ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.11f)
  var touchOffset by remember { mutableStateOf<Offset?>(null) }
  val glowAlpha by animateFloatAsState(
    targetValue = if (touchOffset != null) 1f else 0f,
    animationSpec = tween(durationMillis = if (touchOffset != null) 120 else 280),
    label = "touch_glow_alpha",
  )
  var lastOffset by remember { mutableStateOf(Offset.Zero) }

  pointerInput(Unit) {
    awaitPointerEventScope {
      while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val active = event.changes.firstOrNull { it.pressed }
        if (active != null) {
          touchOffset = active.position
          lastOffset = active.position
        } else {
          touchOffset = null
        }
      }
    }
  }.drawWithContent {
    drawContent()
    if (glowAlpha > 0.01f) {
      drawRect(
        brush = Brush.radialGradient(
          colors = listOf(resolvedColor.copy(alpha = resolvedColor.alpha * glowAlpha), Color.Transparent),
          center = lastOffset,
          radius = radiusPx,
        ),
      )
    }
  }
}

/**
 * Subtle 3D tilt response as a finger presses or slides across a hero card, springing smoothly back to flat.
 */
fun Modifier.subtleTilt(maxDegrees: Float = 3.2f): Modifier = composed {
  var targetRotX by remember { mutableFloatStateOf(0f) }
  var targetRotY by remember { mutableFloatStateOf(0f) }

  val rotX by animateFloatAsState(
    targetValue = targetRotX,
    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
    label = "card_tilt_x",
  )
  val rotY by animateFloatAsState(
    targetValue = targetRotY,
    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
    label = "card_tilt_y",
  )

  pointerInput(maxDegrees) {
    awaitPointerEventScope {
      while (true) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        val active = event.changes.firstOrNull { it.pressed }
        if (active != null && size.width > 0 && size.height > 0) {
          val nx = ((active.position.x / size.width) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
          val ny = ((active.position.y / size.height) - 0.5f).coerceIn(-0.5f, 0.5f) * 2f
          targetRotY = nx * maxDegrees
          targetRotX = -ny * maxDegrees
        } else {
          targetRotX = 0f
          targetRotY = 0f
        }
      }
    }
  }.graphicsLayer {
    rotationX = rotX
    rotationY = rotY
    cameraDistance = 14f * density
  }
}

/**
 * Returns a callback triggering a subtle, pleasant confirmation haptic tick when an action succeeds.
 */
@Composable
fun rememberSuccessHaptic(): () -> Unit {
  val haptics = LocalHapticFeedback.current
  return remember(haptics) {
    {
      haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }
  }
}

/**
 * Ensures numbers use fixed-width tabular glyphs so digits never jitter while animating or updating.
 */
fun TextStyle.withTabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Tab bar with a gliding spring-animated highlight pill.
 */
data class SlidingTabItem(
  val label: String,
  val testTag: String,
  val icon: (@Composable () -> Unit)? = null,
)

@Composable
fun SlidingSegmentedTabs(
  items: List<SlidingTabItem>,
  selectedIndex: Int,
  onSelect: (Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  if (items.isEmpty()) return
  val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)
  val haptic = rememberSuccessHaptic()

  Surface(
    shape = RoundedCornerShape(14.dp),
    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    modifier = modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp),
  ) {
    BoxWithConstraints(
      modifier = Modifier
        .fillMaxWidth()
        .padding(Spacing.xs),
    ) {
      val segmentWidth = maxWidth / items.size
      val indicatorOffset by animateDpAsState(
        targetValue = segmentWidth * safeIndex,
        animationSpec = spring(
          dampingRatio = Spring.DampingRatioNoBouncy,
          stiffness = Spring.StiffnessMediumLow,
        ),
        label = "sliding_tab_offset",
      )

      // Gliding pill highlight
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        modifier = Modifier
          .offset(x = indicatorOffset)
          .width(segmentWidth)
          .height(40.dp),
      ) {}

      Row(modifier = Modifier.fillMaxWidth()) {
        items.forEachIndexed { index, item ->
          val isSelected = index == safeIndex
          val interaction = remember { MutableInteractionSource() }
          Row(
            modifier = Modifier
              .weight(1f)
              .heightIn(min = 40.dp)
              .clip(RoundedCornerShape(10.dp))
              .pressBounce(interaction, pressedScale = 0.95f)
              .semantics { selected = isSelected }
              .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = {
                  if (!isSelected) {
                    haptic()
                    onSelect(index)
                  }
                },
              )
              .padding(horizontal = Spacing.s)
              .testTag(item.testTag),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (item.icon != null) {
              Box(modifier = Modifier.padding(end = 5.dp)) {
                item.icon.invoke()
              }
            }
            Text(
              text = item.label,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
              color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

/**
 * Animates numeric values smoothly with a spring roll-up effect and tabular numerals so digits never jump.
 */
@Composable
fun AnimatedRollNumber(
  targetValue: Double,
  formatter: (Double) -> String,
  style: TextStyle,
  color: Color = MaterialTheme.colorScheme.onSurface,
  fontWeight: FontWeight? = null,
  modifier: Modifier = Modifier,
) {
  val animated = remember { Animatable(0f) }
  LaunchedEffect(targetValue) {
    animated.animateTo(
      targetValue = targetValue.toFloat(),
      animationSpec = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessLow,
      ),
    )
  }
  Text(
    text = formatter(animated.value.toDouble()),
    style = style.withTabularNums(),
    color = color,
    fontWeight = fontWeight,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier,
  )
}

/**
 * Smoothly reveals short headline or status copy word by word with a gentle fade and micro-rise.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WordByWordRevealText(
  text: String,
  style: TextStyle,
  color: Color = MaterialTheme.colorScheme.onSurface,
  modifier: Modifier = Modifier,
  staggerMs: Long = 42L,
) {
  val words = remember(text) { text.split(Regex("\\s+")).filter { it.isNotBlank() } }
  FlowRow(
    modifier = modifier,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
    verticalArrangement = Arrangement.spacedBy(0.dp),
  ) {
    words.forEachIndexed { idx, word ->
      var visible by remember(text, idx) { mutableStateOf(false) }
      LaunchedEffect(text, idx) {
        delay(idx * staggerMs)
        visible = true
      }
      val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "word_alpha_$idx",
      )
      val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 6f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "word_y_$idx",
      )
      Text(
        text = word,
        style = style,
        color = color,
        modifier = Modifier.graphicsLayer {
          this.alpha = alpha
          translationY = offsetY
        },
      )
    }
  }
}

/**
 * Confirmation / payment button state that morphs cleanly from idle label -> spinner -> checkmark tick.
 */
enum class MorphButtonState { IDLE, LOADING, SUCCESS }

@Composable
fun MorphingConfirmButton(
  state: MorphButtonState,
  idleText: String,
  loadingText: String,
  successText: String,
  onClick: () -> Unit,
  enabled: Boolean = true,
  modifier: Modifier = Modifier,
  colors: ButtonColors = ButtonDefaults.buttonColors(),
) {
  val interaction = remember { MutableInteractionSource() }
  val successHaptic = rememberSuccessHaptic()
  LaunchedEffect(state) {
    if (state == MorphButtonState.SUCCESS) successHaptic()
  }
  val resolvedColors = if (state == MorphButtonState.SUCCESS) {
    ButtonDefaults.buttonColors(
      containerColor = MaterialTheme.colorScheme.secondary,
      contentColor = MaterialTheme.colorScheme.onSecondary,
      disabledContainerColor = MaterialTheme.colorScheme.secondary,
      disabledContentColor = MaterialTheme.colorScheme.onSecondary,
    )
  } else {
    colors
  }

  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    Button(
      onClick = { if (state == MorphButtonState.IDLE) onClick() },
      enabled = enabled && state != MorphButtonState.LOADING,
      interactionSource = interaction,
      colors = resolvedColors,
      shape = RoundedCornerShape(12.dp),
      modifier = Modifier
        .fillMaxWidth()
        .heightIn(min = 48.dp)
        .pressBounce(interaction),
    ) {
      AnimatedContent(
        targetState = state,
        transitionSpec = {
          (fadeIn(tween(180)) + scaleIn(spring(dampingRatio = Spring.DampingRatioMediumBouncy), initialScale = 0.8f)) togetherWith
            (fadeOut(tween(120)) + scaleOut(targetScale = 0.85f))
        },
        label = "morph_confirm_content",
      ) { current ->
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          when (current) {
            MorphButtonState.IDLE -> Text(idleText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            MorphButtonState.LOADING -> {
              CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.onPrimary,
              )
              Text(loadingText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MorphButtonState.SUCCESS -> {
              Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Text(successText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
          }
        }
      }
    }
    ActionPopBurst(trigger = state == MorphButtonState.SUCCESS)
  }
}

/**
 * Crisp celebratory particle pop burst (used on confirmed payments and saved completions).
 */
@Composable
fun ActionPopBurst(
  trigger: Boolean,
  modifier: Modifier = Modifier,
  color: Color = MaterialTheme.colorScheme.secondary,
) {
  val progress = remember { Animatable(0f) }
  LaunchedEffect(trigger) {
    if (trigger) {
      progress.snapTo(0f)
      progress.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing))
    }
  }
  if (progress.value > 0f && progress.value < 1f) {
    Canvas(modifier = modifier.size(72.dp)) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val count = 8
      val maxRadius = size.minDimension * 0.48f
      val alpha = (1f - progress.value).coerceIn(0f, 1f)
      for (i in 0 until count) {
        val angle = (i * 2.0 * PI / count).toFloat()
        val dist = maxRadius * progress.value
        val dotCenter = Offset(
          x = center.x + cos(angle) * dist,
          y = center.y + sin(angle) * dist,
        )
        drawCircle(
          color = color.copy(alpha = alpha),
          radius = (4.5f - 2.5f * progress.value).dp.toPx(),
          center = dotCenter,
        )
      }
    }
  }
}

/**
 * Animated pill-to-banner alert wrapper so errors and status notices expand cleanly from a compact pill.
 */
@Composable
fun ExpandingPillAlert(
  visible: Boolean = true,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  AnimatedVisibility(
    visible = visible,
    enter = fadeIn(tween(180)) +
      scaleIn(
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        initialScale = 0.72f,
        transformOrigin = TransformOrigin(0.5f, 0.2f),
      ) +
      expandVertically(
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        expandFrom = Alignment.Top,
      ) +
      expandHorizontally(
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        expandFrom = Alignment.CenterHorizontally,
      ),
    exit = fadeOut(tween(140)),
    modifier = modifier,
  ) {
    content()
  }
}

/**
 * Theme-aware shimmering skeleton block used in place of jarring loading spinners.
 */
@Composable
fun ShimmerSkeletonBox(
  modifier: Modifier = Modifier,
  cornerRadius: Dp = 10.dp,
) {
  val transition = rememberInfiniteTransition(label = "skeleton_shimmer")
  val shift by transition.animateFloat(
    initialValue = -0.5f,
    targetValue = 1.5f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1250, easing = LinearEasing),
      repeatMode = RepeatMode.Restart,
    ),
    label = "skeleton_shift",
  )
  val base = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
  val highlight = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
  val brush = Brush.linearGradient(
    colors = listOf(base, highlight, base),
    start = Offset(shift * 420f, 0f),
    end = Offset((shift + 0.65f) * 420f, 120f),
  )
  Box(
    modifier = modifier
      .clip(RoundedCornerShape(cornerRadius))
      .background(brush),
  )
}

/**
 * Skeleton placeholder matching typical staff, ledger, or notification cards.
 */
@Composable
fun ListSkeletonLoader(
  itemCount: Int = 4,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(Spacing.m),
  ) {
    repeat(itemCount) {
      Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .padding(Spacing.l),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(Spacing.m),
        ) {
          ShimmerSkeletonBox(modifier = Modifier.size(42.dp), cornerRadius = 21.dp)
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
          ) {
            ShimmerSkeletonBox(modifier = Modifier.fillMaxWidth(0.58f).height(14.dp), cornerRadius = 6.dp)
            ShimmerSkeletonBox(modifier = Modifier.fillMaxWidth(0.84f).height(11.dp), cornerRadius = 6.dp)
          }
          ShimmerSkeletonBox(modifier = Modifier.width(56.dp).height(18.dp), cornerRadius = 9.dp)
        }
      }
    }
  }
}

/**
 * Full-screen calm skeleton layout shown while initial workspace data is loading.
 */
@Composable
fun WorkspaceSkeletonLoader(
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(Spacing.l),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
      ) {
        ShimmerSkeletonBox(modifier = Modifier.size(40.dp), cornerRadius = 10.dp)
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
          ShimmerSkeletonBox(modifier = Modifier.width(136.dp).height(16.dp), cornerRadius = 6.dp)
          ShimmerSkeletonBox(modifier = Modifier.width(88.dp).height(11.dp), cornerRadius = 6.dp)
        }
      }
      ShimmerSkeletonBox(modifier = Modifier.size(36.dp), cornerRadius = 18.dp)
    }

    // Hero card skeleton
    Surface(
      shape = RoundedCornerShape(20.dp),
      color = MaterialTheme.colorScheme.surface,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(Spacing.m),
      ) {
        ShimmerSkeletonBox(modifier = Modifier.width(120.dp).height(14.dp), cornerRadius = 6.dp)
        ShimmerSkeletonBox(modifier = Modifier.width(180.dp).height(34.dp), cornerRadius = 8.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.l)) {
          ShimmerSkeletonBox(modifier = Modifier.width(56.dp).height(24.dp), cornerRadius = 6.dp)
          ShimmerSkeletonBox(modifier = Modifier.width(56.dp).height(24.dp), cornerRadius = 6.dp)
          ShimmerSkeletonBox(modifier = Modifier.width(56.dp).height(24.dp), cornerRadius = 6.dp)
        }
        ShimmerSkeletonBox(modifier = Modifier.fillMaxWidth().height(48.dp), cornerRadius = 12.dp)
      }
    }

    ListSkeletonLoader(itemCount = 3)
  }
}
