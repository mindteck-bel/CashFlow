package com.cashflow.core.designsystem.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cashflow.core.designsystem.theme.CashFlowMotion
import com.cashflow.core.designsystem.theme.CashFlowTheme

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

private data class ExpressivePressState(
    val interactionSource: MutableInteractionSource,
    val scale: State<Float>,
    val cornerRadius: State<Dp>,
)

@Composable
private fun rememberExpressivePressState(
    restingRadius: Dp,
    pressedRadius: Dp,
    pressedScale: Float,
): ExpressivePressState {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (isPressed) pressedScale else 1f,
        animationSpec = CashFlowMotion.fastSpatialSpec(),
        label = "expressive_press_scale",
    )
    val cornerRadius = animateDpAsState(
        targetValue = if (isPressed) pressedRadius else restingRadius,
        animationSpec = CashFlowMotion.fastSpatialSpec(),
        label = "expressive_press_radius",
    )
    return ExpressivePressState(
        interactionSource = interactionSource,
        scale = scale,
        cornerRadius = cornerRadius,
    )
}

/**
 * Custom Canvas morphing scalloped-polygon loading indicator (CashFlow lookalike).
 * Prefer androidx.compose.material3.LoadingIndicator when that library API is adopted.
 */
@Composable
fun CashFlowLoadingIndicator(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    containerColor: Color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
) {
    val transition = rememberInfiniteTransition(label = "cashflow_expressive_loader")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "loader_rotation",
    )
    val morph by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "loader_morph",
    )

    Box(
        modifier = modifier.size(48.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.38f
            val lobeAmplitude = size.minDimension * 0.08f * morph
            val lobes = 8
            val steps = 96
            val path = Path()

            for (i in 0..steps) {
                val theta = (i.toFloat() / steps) * (2f * PI.toFloat())
                val r = baseRadius + lobeAmplitude * cos(lobes * theta)
                val x = center.x + r * cos(theta)
                val y = center.y + r * sin(theta)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()

            drawCircle(
                color = containerColor,
                radius = size.minDimension * 0.48f,
                center = center,
            )
            rotate(degrees = rotation, pivot = center) {
                drawPath(path = path, color = color)
            }
        }
    }
}

@Composable
fun CashFlowCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: PaddingValues = PaddingValues(horizontal = CashFlowTheme.spacing.lg, vertical = 14.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val border = BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
    val colors = CardDefaults.cardColors(containerColor = containerColor)

    if (onClick != null) {
        val pressState = rememberExpressivePressState(
            restingRadius = 20.dp,
            pressedRadius = 12.dp,
            pressedScale = 0.985f,
        )
        Card(
            onClick = onClick,
            interactionSource = pressState.interactionSource,
            modifier = modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pressState.scale.value
                    scaleY = pressState.scale.value
                },
            shape = RoundedCornerShape(pressState.cornerRadius.value),
            colors = colors,
            border = border,
            elevation = CardDefaults.cardElevation(defaultElevation = CashFlowTheme.elevation.none),
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    } else {
        Card(
            modifier = modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            colors = colors,
            border = border,
            elevation = CardDefaults.cardElevation(defaultElevation = CashFlowTheme.elevation.none),
        ) {
            Column(modifier = Modifier.padding(contentPadding), content = content)
        }
    }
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
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
            )
        }
    }
}

@Composable
fun CashFlowSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        if (actionLabel != null && onActionClick != null) {
            FilledTonalButton(
                onClick = onActionClick,
                shape = CircleShape,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun CashFlowPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    minHeight: Dp = 52.dp,
) {
    val pressState = rememberExpressivePressState(
        restingRadius = 28.dp,
        pressedRadius = 12.dp,
        pressedScale = 0.97f,
    )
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
        shape = RoundedCornerShape(pressState.cornerRadius.value),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary,
        ),
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun CashFlowTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    minHeight: Dp = 48.dp,
) {
    val pressState = rememberExpressivePressState(
        restingRadius = 28.dp,
        pressedRadius = 12.dp,
        pressedScale = 0.97f,
    )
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
        shape = RoundedCornerShape(pressState.cornerRadius.value),
    ) {
        if (icon != null) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
