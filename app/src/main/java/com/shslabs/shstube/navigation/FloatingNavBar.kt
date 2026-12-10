package com.shslabs.shstube.navigation

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextOverflow
import com.shslabs.shstube.core.designsystem.MotionTokens
import com.shslabs.shstube.core.designsystem.QtDepth
import com.shslabs.shstube.core.designsystem.spacing
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class NavTab(val route: Any, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)

/** How much wider the selected slot is than the others (1 + this, in slot weights). */
private const val Grow = 1.7f

/** Floating tab dock with token-based state motion and an outlined, theme-aware surface. */
@Composable
fun FloatingNavBar(
    tabs: List<NavTab>,
    selected: Int,
    onSelect: (Int) -> Unit,
    badges: Map<Int, Int> = emptyMap(),
) {
    val colors = MaterialTheme.colorScheme
    val space = MaterialTheme.spacing
    val haptic = LocalHapticFeedback.current
    // Local selection so the pill moves on tap, before navigation finishes.
    var current by remember { mutableIntStateOf(selected.coerceAtLeast(0)) }
    LaunchedEffect(selected) { if (selected >= 0) current = selected }
    val expand = remember(tabs.size) { List(tabs.size) { i -> Animatable(if (i == current) 1f else 0f) } }
    LaunchedEffect(current) {
        val spec = tween<Float>(MotionTokens.Short4, easing = MotionTokens.Easing)
        expand.forEachIndexed { i, a -> launch { a.animateTo(if (i == current) 1f else 0f, spec) } }
    }

    val shape = MaterialTheme.shapes.large
    val indicatorRadius = MaterialTheme.shapes.medium
    val edges = remember(tabs.size) { FloatArray(tabs.size + 1) }

    Box(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = space.lg, vertical = space.sm),
        contentAlignment = Alignment.Center,
    ) {
        Layout(
            content = {
                tabs.forEachIndexed { i, tab ->
                    Slot(
                        tab, badges[i] ?: 0, progress = { expand[i].value },
                        selected = i == current,
                        onClick = {
                            if (current != i) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            current = i
                            onSelect(i)
                        },
                    )
                }
            },
            modifier = Modifier
                .fillMaxWidth().selectableGroup()
                .height(space.xxxxxl + space.lg)
                .clip(shape)
                .background(colors.surfaceContainerLow)
                .border(QtDepth.Border, colors.outline, shape)
                .padding(space.sm)
                .drawBehind {
                    slotEdges(size.width, expand, edges, space.xxxxxl.toPx())
                    var sum = 0f; var l = 0f; var r = 0f
                    expand.forEachIndexed { i, a ->
                        val e = a.value.coerceAtLeast(0f)
                        sum += e; l += e * edges[i]; r += e * edges[i + 1]
                    }
                    if (sum < 0.001f) return@drawBehind
                    l /= sum; r /= sum
                    val radius = indicatorRadius.topStart.toPx(size, this)
                    drawRoundRect(
                        colors.primary,
                        topLeft = Offset(l, 0f), size = Size(r - l, size.height), cornerRadius = CornerRadius(radius),
                    )
                },
        ) { measurables, c ->
            slotEdges(c.maxWidth.toFloat(), expand, edges, space.xxxxxl.toPx())
            val placeables = measurables.mapIndexed { i, m ->
                val x0 = edges[i].roundToInt()
                m.measure(Constraints.fixed(edges[i + 1].roundToInt() - x0, c.maxHeight))
            }
            layout(c.maxWidth, c.maxHeight) { placeables.forEachIndexed { i, p -> p.place(edges[i].roundToInt(), 0) } }
        }
    }
}

/** Fills [out] with the slots' x edges for [width]: each slot weighs 1, plus [Grow] times its expansion. */
private fun slotEdges(width: Float, expand: List<Animatable<Float, *>>, out: FloatArray, minSlot: Float) {
    // Reduce expansion on small windows so unselected tabs retain their minimum touch width.
    val growth = (width / minSlot - expand.size).coerceIn(0f, Grow)
    var total = 0f
    expand.forEach { total += 1f + growth * it.value }
    out[0] = 0f
    expand.forEachIndexed { i, a -> out[i + 1] = out[i] + width * (1f + growth * a.value) / total }
}

@Composable
private fun Slot(
    tab: NavTab,
    badge: Int,
    progress: () -> Float,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val space = MaterialTheme.spacing
    Layout(
        content = {
            BadgedBox(badge = {
                if (badge > 0) Badge(containerColor = colors.error, contentColor = colors.onError) {
                    Text(if (badge > 9) "9+" else "$badge", style = MaterialTheme.typography.labelSmall)
                }
            }) {
                Box(Modifier.size(space.xxl), contentAlignment = Alignment.Center) {
                    Icon(tab.icon, null, tint = colors.onSurfaceVariant, modifier = Modifier.size(space.xxl).graphicsLayer { alpha = 1f - progress().coerceIn(0f, 1f) })
                    Icon(tab.selectedIcon, null, tint = colors.onPrimary, modifier = Modifier.size(space.xxl).graphicsLayer { alpha = progress().coerceIn(0f, 1f) })
                }
            }
            Text(
                tab.label, color = colors.onPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelLarge,
            )
        },
        modifier = Modifier
            .fillMaxHeight()
            .clip(MaterialTheme.shapes.medium)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = if (badge > 0) "${tab.label}, $badge unfinished downloads" else tab.label
                role = Role.Tab
                this.selected = selected
            },
    ) { (iconM, labelM), c ->
        val icon = iconM.measure(Constraints())
        val gap = space.sm.roundToPx()
        val label = labelM.measure(Constraints(maxWidth = (c.maxWidth - icon.width - gap).coerceAtLeast(0)))
        val e = progress().coerceIn(0f, 1f)
        // The icon+label group stays centred while the label slides in beside the icon.
        val groupW = icon.width + e * (gap + label.width)
        val x = ((c.maxWidth - groupW) / 2f).roundToInt()
        layout(c.maxWidth, c.maxHeight) {
            icon.place(x, (c.maxHeight - icon.height) / 2)
            label.placeWithLayer(x + icon.width + gap, (c.maxHeight - label.height) / 2) {
                alpha = e * e
                translationX = (1f - e) * -space.sm.toPx()
            }
        }
    }
}
