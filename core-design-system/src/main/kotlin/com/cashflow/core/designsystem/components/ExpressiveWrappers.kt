package com.cashflow.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cashflow.core.designsystem.theme.CashFlowMotion
import com.cashflow.core.designsystem.theme.CashFlowTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Branded CashFlow segmented ring emblem matching the launcher icon, with an optional
 * orbital shimmer sweep for full-screen loading states.
 */
@Composable
fun CashFlowBrandLogo(
    modifier: Modifier = Modifier,
    size: Dp = 84.dp,
    animated: Boolean = false,
) {
    val orbitAngle = if (animated) {
        val transition = rememberInfiniteTransition(label = "cashflow_logo_orbit")
        val angle by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "orbit_angle",
        )
        angle
    } else {
        -90f
    }

    val pulseAlpha = if (animated) {
        val transition = rememberInfiniteTransition(label = "cashflow_logo_pulse")
        val alpha by transition.animateFloat(
            initialValue = 0.16f,
            targetValue = 0.36f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1200, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "pulse_alpha",
        )
        alpha
    } else {
        0f
    }

    val haloColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = modifier.size(size + 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (animated) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val haloStroke = 3.dp.toPx()
                val haloInset = haloStroke / 2f
                val arcSize = Size(
                    width = this.size.width - haloInset * 2f,
                    height = this.size.height - haloInset * 2f,
                )
                drawCircle(
                    color = haloColor.copy(alpha = pulseAlpha * 0.45f),
                    radius = (arcSize.minDimension / 2f),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            haloColor.copy(alpha = 0.85f),
                            Color(0xFFF59E0B),
                            Color.Transparent,
                        ),
                    ),
                    startAngle = orbitAngle,
                    sweepAngle = 110f,
                    useCenter = false,
                    topLeft = Offset(haloInset, haloInset),
                    size = arcSize,
                    style = Stroke(width = haloStroke, cap = StrokeCap.Round),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFFD8FCEB), Color(0xFF93F2CB)),
                    ),
                )
                .border(
                    width = 1.5.dp,
                    color = Color(0xFF10B981).copy(alpha = 0.30f),
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize(0.86f)) {
                val strokeWidth = this.size.minDimension * 0.24f
                val inset = strokeWidth / 2f
                val arcSize = Size(
                    width = this.size.width - strokeWidth,
                    height = this.size.height - strokeWidth,
                )
                val arcTopLeft = Offset(inset, inset)

                // Segmented CashFlow ring matching ic_launcher geometry
                drawArc(
                    color = Color(0xFF009B6B),
                    startAngle = 132f,
                    sweepAngle = 134f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                )
                drawArc(
                    color = Color(0xFFFFC107),
                    startAngle = 272f,
                    sweepAngle = 84f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                )
                drawArc(
                    color = Color(0xFF0A4B40),
                    startAngle = 2f,
                    sweepAngle = 62f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                )
                drawArc(
                    color = Color(0xFF00A878),
                    startAngle = 70f,
                    sweepAngle = 56f,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
                )
                drawCircle(
                    color = Color.White,
                    radius = (this.size.minDimension - strokeWidth * 2f) * 0.52f,
                )
            }
            Text(
                text = "₹",
                color = Color(0xFF064E3B),
                fontSize = (size.value * 0.36f).sp,
                fontWeight = FontWeight.ExtraBold,
            )
        }
    }
}

private data class PressScaleState(
    val interactionSource: MutableInteractionSource,
    val scale: State<Float>,
)

/**
 * Subtle press scale driven by [MaterialTheme.motionScheme] (via [CashFlowMotion.themeFastSpatialSpec]).
 * Keeps financial UI calm — no aggressive corner morph.
 */
@Composable
private fun rememberPressScaleState(
    pressedScale: Float = 0.985f,
): PressScaleState {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = CashFlowMotion.themeFastSpatialSpec(),
        label = "cashflow_press_scale",
    )
    return PressScaleState(
        interactionSource = interactionSource,
        scale = scale,
    )
}

/**
 * CashFlow loading indicator backed by Material 3 Expressive
 * [ContainedLoadingIndicator] (still `@OptIn(ExperimentalMaterial3ExpressiveApi)` in 1.5.0).
 * Tinted with brand primary / primaryContainer.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CashFlowLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
) {
    Box(
        modifier = modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        ContainedLoadingIndicator(
            modifier = Modifier.size(40.dp),
            containerColor = containerColor,
            indicatorColor = color,
        )
    }
}

/**
 * Visual density for [CashFlowCard] / [CashFlowListSurface].
 * Prefer [Dense] or [Borderless] for stacked ledger and settings rows.
 */
enum class CashFlowSurfaceVariant {
    /** Outlined card with standard padding — section containers. */
    Standard,
    /** Outlined card with tighter padding — compact grouped content. */
    Dense,
    /** Tonal surface, no border — stacked list / settings rows. */
    Borderless,
    /** Quieter nested block inside another surface. */
    Nested,
}

private data class CashFlowSurfaceSpec(
    val containerColor: Color,
    val border: BorderStroke?,
    val contentPadding: PaddingValues,
    val shape: androidx.compose.ui.graphics.Shape,
)

@Composable
private fun rememberCashFlowSurfaceSpec(
    variant: CashFlowSurfaceVariant,
    containerColor: Color?,
    contentPadding: PaddingValues?,
): CashFlowSurfaceSpec {
    val spacing = CashFlowTheme.spacing
    val scheme = MaterialTheme.colorScheme
    return when (variant) {
        CashFlowSurfaceVariant.Standard -> CashFlowSurfaceSpec(
            containerColor = containerColor ?: scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
            contentPadding = contentPadding
                ?: PaddingValues(horizontal = spacing.lg, vertical = 14.dp),
            shape = MaterialTheme.shapes.large,
        )
        CashFlowSurfaceVariant.Dense -> CashFlowSurfaceSpec(
            containerColor = containerColor ?: scheme.surfaceContainerLow,
            border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.45f)),
            contentPadding = contentPadding
                ?: PaddingValues(
                    horizontal = spacing.cardDenseHorizontal,
                    vertical = spacing.cardDenseVertical,
                ),
            shape = MaterialTheme.shapes.medium,
        )
        CashFlowSurfaceVariant.Borderless -> CashFlowSurfaceSpec(
            containerColor = containerColor ?: scheme.surfaceContainerLow,
            border = null,
            contentPadding = contentPadding
                ?: PaddingValues(
                    horizontal = spacing.cardDenseHorizontal,
                    vertical = spacing.listRowVertical,
                ),
            shape = MaterialTheme.shapes.medium,
        )
        CashFlowSurfaceVariant.Nested -> CashFlowSurfaceSpec(
            containerColor = containerColor ?: scheme.surfaceContainerHighest.copy(alpha = 0.55f),
            border = null,
            contentPadding = contentPadding
                ?: PaddingValues(horizontal = spacing.md, vertical = spacing.sm),
            shape = MaterialTheme.shapes.small,
        )
    }
}

/**
 * Branded financial card: M3 [Card] with optional outline + tonal fill.
 * Clickable cards get a calm theme-motion press scale.
 */
@Composable
fun CashFlowCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    variant: CashFlowSurfaceVariant = CashFlowSurfaceVariant.Standard,
    containerColor: Color? = null,
    contentPadding: PaddingValues? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val spec = rememberCashFlowSurfaceSpec(variant, containerColor, contentPadding)
    val colors = CardDefaults.cardColors(containerColor = spec.containerColor)

    if (onClick != null) {
        val pressState = rememberPressScaleState(pressedScale = 0.985f)
        Card(
            onClick = onClick,
            interactionSource = pressState.interactionSource,
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pressState.scale.value
                    scaleY = pressState.scale.value
                },
            shape = spec.shape,
            colors = colors,
            border = spec.border,
            elevation = CardDefaults.cardElevation(defaultElevation = CashFlowTheme.elevation.none),
        ) {
            Column(modifier = Modifier.padding(spec.contentPadding), content = content)
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = spec.shape,
            colors = colors,
            border = spec.border,
            elevation = CardDefaults.cardElevation(defaultElevation = CashFlowTheme.elevation.none),
        ) {
            Column(modifier = Modifier.padding(spec.contentPadding), content = content)
        }
    }
}

/**
 * Flat list / settings row surface without forcing a full bordered card stack.
 * Use for transaction, subscription, account, and settings navigation rows.
 */
@Composable
fun CashFlowListSurface(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    variant: CashFlowSurfaceVariant = CashFlowSurfaceVariant.Borderless,
    containerColor: Color? = null,
    contentPadding: PaddingValues? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    CashFlowCard(
        modifier = modifier,
        onClick = onClick,
        variant = variant,
        containerColor = containerColor,
        contentPadding = contentPadding,
        content = content,
    )
}

/**
 * Branded tinted icon container using a soft squircle shape for feature cards and list rows.
 * Product-specific chrome — not a Material 3 Expressive library component.
 */
@Composable
fun CashFlowExpressiveIconBadge(
    icon: ImageVector,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) {
    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        contentColor = contentColor,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
fun CashFlowHeroCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val semantics = CashFlowTheme.semanticColors
    val shape = MaterialTheme.shapes.extraLarge
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(semantics.heroGradientStart, semantics.heroGradientEnd),
                ),
            )
            .border(
                width = 1.dp,
                color = semantics.heroContent.copy(alpha = 0.10f),
                shape = shape,
            )
            .padding(CashFlowTheme.spacing.lg),
    ) {
        Column(content = content)
    }
}

@Composable
fun CashFlowStatusBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    compact: Boolean = false,
    maxWidth: Dp? = if (compact) 140.dp else null,
) {
    val shape = if (compact) MaterialTheme.shapes.extraSmall else CircleShape
    val horizontalPad = if (compact) 8.dp else 10.dp
    val verticalPad = if (compact) 2.dp else 4.dp
    Surface(
        modifier = if (maxWidth != null) modifier.widthIn(max = maxWidth) else modifier,
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = horizontalPad, vertical = verticalPad),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(if (compact) 12.dp else 14.dp),
                )
            }
            CashFlowSingleLineText(
                text = label,
                style = if (compact) {
                    MaterialTheme.typography.labelSmall
                } else {
                    MaterialTheme.typography.labelMedium
                },
                allowEllipsis = true,
            )
        }
    }
}

enum class CashFlowSectionActionStyle { Tonal, Text }

@Composable
fun CashFlowSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    actionStyle: CashFlowSectionActionStyle = CashFlowSectionActionStyle.Tonal,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CashFlowSingleLineText(
            text = title,
            modifier = Modifier.weight(1f, fill = false),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
            allowEllipsis = true,
        )
        if (actionLabel != null && onActionClick != null) {
            when (actionStyle) {
                CashFlowSectionActionStyle.Tonal -> {
                    FilledTonalButton(
                        onClick = onActionClick,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        CashFlowSingleLineText(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelMedium,
                            allowEllipsis = true,
                        )
                    }
                }
                CashFlowSectionActionStyle.Text -> {
                    TextButton(
                        onClick = onActionClick,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier.heightIn(min = 40.dp),
                    ) {
                        CashFlowSingleLineText(
                            text = actionLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            allowEllipsis = true,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Primary CTA: M3 [Button] with brand colors, min height for touch targets,
 * and calm theme-motion press scale. Shape uses [MaterialTheme.shapes.extraLarge].
 */
@Composable
fun CashFlowPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    minHeight: Dp = 52.dp,
) {
    val pressState = rememberPressScaleState(pressedScale = 0.98f)
    Button(
        onClick = onClick,
        interactionSource = pressState.interactionSource,
        modifier = modifier
            .heightIn(min = minHeight)
            .graphicsLayer {
                scaleX = pressState.scale.value
                scaleY = pressState.scale.value
            },
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        CashFlowSingleLineText(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            allowEllipsis = true,
        )
    }
}

/**
 * Tonal secondary action: M3 [FilledTonalButton] with the same calm press treatment.
 */
@Composable
fun CashFlowTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    minHeight: Dp = 48.dp,
) {
    val pressState = rememberPressScaleState(pressedScale = 0.98f)
    FilledTonalButton(
        onClick = onClick,
        interactionSource = pressState.interactionSource,
        modifier = modifier
            .heightIn(min = minHeight)
            .graphicsLayer {
                scaleX = pressState.scale.value
                scaleY = pressState.scale.value
            },
        enabled = enabled,
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        CashFlowSingleLineText(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            allowEllipsis = true,
        )
    }
}

/**
 * 6-box OTP-style mPIN entry field supporting tap-to-focus, paste, backspace,
 * masked dots with optional visibility toggle, and error highlighting.
 */
@Composable
fun CashFlowOtpPinField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    length: Int = 6,
    label: String? = null,
    helperText: String? = null,
    errorMessage: String? = null,
    enabled: Boolean = true,
    onDone: (() -> Unit)? = null,
) {
    var revealDigits by remember { mutableStateOf(false) }
    var isFocused by remember { mutableStateOf(false) }
    val hasError = !errorMessage.isNullOrBlank()

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!label.isNullOrBlank()) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }
            IconButton(
                onClick = { revealDigits = !revealDigits },
                enabled = enabled,
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    imageVector = if (revealDigits) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                    contentDescription = if (revealDigits) "Hide mPIN" else "Show mPIN",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        BasicTextField(
            value = value,
            onValueChange = { raw ->
                onValueChange(raw.filter(Char::isDigit).take(length))
            },
            enabled = enabled,
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.NumberPassword,
                imeAction = ImeAction.Done,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(
                onDone = { onDone?.invoke() },
            ),
            cursorBrush = SolidColor(Color.Transparent),
            textStyle = TextStyle(color = Color.Transparent),
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { isFocused = it.isFocused },
            decorationBox = {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    repeat(length) { idx ->
                        val isFilled = idx < value.length
                        val isCurrent = isFocused && idx == value.length.coerceAtMost(length - 1)
                        val targetBorderColor = when {
                            hasError -> MaterialTheme.colorScheme.error
                            isCurrent -> MaterialTheme.colorScheme.primary
                            isFilled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                        val targetBoxColor = if (enabled) {
                            if (isCurrent) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                        }
                        val borderColor by animateColorAsState(
                            targetValue = targetBorderColor,
                            animationSpec = CashFlowMotion.fastEffectsSpec(),
                            label = "otp_border_color",
                        )
                        val boxColor by animateColorAsState(
                            targetValue = targetBoxColor,
                            animationSpec = CashFlowMotion.fastEffectsSpec(),
                            label = "otp_box_color",
                        )
                        val boxScale by animateFloatAsState(
                            targetValue = if (isCurrent) 1.04f else 1f,
                            animationSpec = CashFlowMotion.fastSpatialSpec(),
                            label = "otp_box_scale",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .graphicsLayer {
                                    scaleX = boxScale
                                    scaleY = boxScale
                                }
                                .clip(RoundedCornerShape(14.dp))
                                .background(boxColor)
                                .border(
                                    width = if (isCurrent || hasError) 2.dp else 1.dp,
                                    color = borderColor,
                                    shape = RoundedCornerShape(14.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isFilled -> Text(
                                    text = if (revealDigits) value[idx].toString() else "●",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                isCurrent -> Box(
                                    modifier = Modifier
                                        .size(width = 2.dp, height = 20.dp)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                }
            },
        )
        val caption = errorMessage ?: helperText
        if (!caption.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = if (hasError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
