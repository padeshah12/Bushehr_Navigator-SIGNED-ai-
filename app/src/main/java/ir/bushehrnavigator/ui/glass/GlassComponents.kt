package ir.bushehrnavigator.ui.glass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

/** A glass card. Content animates its size with the shared panel spring. */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    style: GlassStyle = GlassStyle.Regular,
    content: @Composable ColumnScope.() -> Unit
) {
    val quality = LocalGlassQuality.current
    GlassSurface(modifier, RoundedCornerShape(LiquidGlassTokens.cardRadius), style) {
        Column(
            Modifier
                .animateContentSize(
                    animationSpec = if (quality.reduceMotion) {
                        LiquidGlassMotion.panelResizeReduced
                    } else {
                        LiquidGlassMotion.panelResize
                    }
                )
                .padding(16.dp),
            content = content
        )
    }
}

/** Round floating control that sits on the map. Clear material by default. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: GlassStyle = GlassStyle.Clear,
    tint: Color? = null
) {
    GlassSurface(modifier.size(48.dp), CircleShape, style, onClick = onClick, onClickLabel = label) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(21.dp), tint = tint ?: LocalContentColor.current)
        }
    }
}

/** Pill-shaped filter or category chip. */
@Composable
fun GlassChip(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false
) {
    GlassSurface(
        modifier.semantics { this.selected = selected },
        CircleShape,
        if (selected) GlassStyle.Prominent else GlassStyle.Regular,
        onClick = onClick
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 15.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

/** Floating search bar for the map. It opens the Search tab rather than taking input itself. */
@Composable
fun GlassSearchBar(
    placeholder: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filtersLabel: String = "فیلترها"
) {
    GlassSurface(
        modifier,
        RoundedCornerShape(LiquidGlassTokens.controlRadius + 2.dp),
        GlassStyle.Regular,
        onClick = onClick,
        onClickLabel = placeholder
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Text(
                placeholder,
                Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(Icons.Default.Tune, filtersLabel, Modifier.size(19.dp))
        }
    }
}

/** Editable glass search field used on the Search screen. */
@Composable
fun GlassSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    clearLabel: String = "پاک کردن"
) {
    val colors = MaterialTheme.colorScheme
    GlassSurface(modifier, RoundedCornerShape(LiquidGlassTokens.controlRadius + 2.dp), GlassStyle.Prominent) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Search, null, Modifier.size(21.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(placeholder, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search)
                )
            }
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValueChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = clearLabel, modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

/**
 * Flat, shadowless well used for rows inside a [GlassPanel]. Nesting full glass surfaces would
 * add a layer and shadow per row, so inner rows use a tonal inset instead.
 */
@Composable
fun GlassInset(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(17.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val quality = LocalGlassQuality.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val press = animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (quality.reduceMotion) LiquidGlassMotion.pressReduced else LiquidGlassMotion.press,
        label = "inset-press"
    )
    val accent = colors.primary
    Box(
        modifier
            .clip(shape)
            .drawBehind {
                drawRect(accent.copy(alpha = 0.06f + 0.08f * press.value.coerceIn(0f, 1f)))
            }
            .border(LiquidGlassTokens.edgeWidth, colors.outline.copy(alpha = 0.16f), shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = interactionSource,
                        indication = null,
                        role = Role.Button,
                        onClick = onClick
                    )
                } else {
                    Modifier
                }
            ),
        content = content
    )
}

@Composable
fun GlassDivider(modifier: Modifier = Modifier) {
    Spacer(
        modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
    )
}

/** Floating tab bar. Holds [GlassDockItem]s. */
@Composable
fun GlassDock(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit
) {
    GlassSurface(modifier, RoundedCornerShape(LiquidGlassTokens.dockRadius), GlassStyle.Prominent) {
        Row(
            Modifier.padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = content
        )
    }
}

/**
 * One tab of the [GlassDock]. Deliberately light: it draws a selection pill and scales on
 * touch but owns no layer or shadow of its own.
 */
@Composable
fun RowScope.GlassDockItem(
    selected: Boolean,
    label: String,
    icon: ImageVector,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val quality = LocalGlassQuality.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val selection = animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = LiquidGlassMotion.selection,
        label = "dock-selection"
    )
    val press = animateFloatAsState(
        targetValue = if (pressed && !quality.reduceMotion) 1f else 0f,
        animationSpec = LiquidGlassMotion.press,
        label = "dock-press"
    )
    val pillColor = colors.primary
    val tint = lerpColor(colors.onSurfaceVariant, colors.primary, selection.value.coerceIn(0f, 1f))

    Column(
        Modifier
            .weight(1f)
            .graphicsLayer {
                val scale = lerp(1f, 0.94f, press.value)
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                val amount = selection.value.coerceIn(0f, 1f)
                if (amount > 0f) {
                    drawRoundRect(
                        color = pillColor.copy(alpha = 0.14f * amount),
                        cornerRadius = CornerRadius(23.dp.toPx())
                    )
                }
            }
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            icon,
            contentDescription = null,
            modifier = Modifier
                .graphicsLayer {
                    val scale = lerp(1f, 1.12f, selection.value.coerceIn(0f, 1f))
                    scaleX = scale
                    scaleY = scale
                }
                .size(21.dp),
            tint = tint
        )
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = tint,
            maxLines = 1
        )
    }
}

/**
 * Bottom sheet in Prominent glass. A [peek] area is always visible; [detail] expands below it.
 * The handle toggles on tap and responds to an upward or downward drag.
 */
@Composable
fun GlassSheet(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    peek: @Composable ColumnScope.() -> Unit,
    detail: @Composable ColumnScope.() -> Unit
) {
    val quality = LocalGlassQuality.current
    val dragTotal = remember { floatArrayOf(0f) }
    val dragState = rememberDraggableState { delta -> dragTotal[0] += delta }
    val handleColor = MaterialTheme.colorScheme.onSurfaceVariant

    GlassSurface(modifier, RoundedCornerShape(LiquidGlassTokens.cardRadius), GlassStyle.Prominent) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .draggable(
                        state = dragState,
                        orientation = Orientation.Vertical,
                        onDragStarted = { dragTotal[0] = 0f },
                        onDragStopped = { velocity ->
                            val total = dragTotal[0]
                            if (velocity < -SHEET_FLING_VELOCITY || total < -SHEET_DRAG_DISTANCE) {
                                onExpandedChange(true)
                            } else if (velocity > SHEET_FLING_VELOCITY || total > SHEET_DRAG_DISTANCE) {
                                onExpandedChange(false)
                            }
                        }
                    )
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) "بستن پنل" else "باز کردن پنل",
                        onClick = { onExpandedChange(!expanded) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .width(38.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(handleColor.copy(alpha = 0.38f))
                )
            }
            peek()
            AnimatedVisibility(
                visible = expanded,
                enter = if (quality.reduceMotion) {
                    EnterTransition.None
                } else {
                    expandVertically(LiquidGlassMotion.panelResize) + fadeIn(tween(160))
                },
                exit = if (quality.reduceMotion) {
                    ExitTransition.None
                } else {
                    shrinkVertically(LiquidGlassMotion.panelResize) + fadeOut(tween(120))
                }
            ) {
                Column { detail() }
            }
        }
    }
}

private const val SHEET_FLING_VELOCITY = 400f
private const val SHEET_DRAG_DISTANCE = 80f

/**
 * Turn-by-turn banner shown at the top of the map. Prominent glass keeps the maneuver and
 * street name legible on any imagery. It is a UI preview until a routing engine exists.
 */
@Composable
fun GlassGuidanceBanner(
    caption: String,
    instruction: String,
    detail: String,
    distanceLabel: String,
    distanceValue: String,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    GlassSurface(modifier, RoundedCornerShape(LiquidGlassTokens.cardRadius), GlassStyle.Prominent) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    // Rotating the arrow keeps "turn right" correct in right-to-left layouts,
                    // which an auto-mirrored icon would flip.
                    Icon(
                        Icons.Default.ArrowUpward,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp).rotate(90f),
                        tint = colors.primary
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        caption,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(instruction, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(distanceLabel, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                Text(distanceValue, fontWeight = FontWeight.Bold)
            }
        }
    }
}
