package com.music.laya.ios

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.music.laya.data.settings.AppSettings
import com.music.laya.ui.components.HeldItem
import com.music.laya.ui.components.LocalAppBackdrop
import com.music.laya.ui.components.backdrop.drawBackdrop
import com.music.laya.ui.components.backdrop.effects.blur
import kotlin.math.roundToInt

/**
 * Android's HeldContextMenu: the held card pops out of its list on a frosted plate, the page behind blurs, and the
 * actions hang off it on the same plate. Same layout, motion and frost; the blur samples the app's glass backdrop
 * rather than haze, so this is drawn outside the backdrop layer, as the other iOS overlays are.
 */
@Composable
internal fun <T : Any> IosHeldContextMenu(
    item: T?,
    held: HeldItem?,
    onDismiss: () -> Unit,
    /** Tapping the lifted item — open what it stands for. Null leaves it inert. */
    onPreviewClick: ((T) -> Unit)?,
    actions: @Composable (T) -> Unit,
) {
    val requested = if (item != null && held != null) item to held else null
    var last by remember { mutableStateOf<Pair<T, HeldItem>?>(null) }
    if (requested != null && requested != last) SideEffect { last = requested }
    val shown = requested ?: last ?: return
    val (menuItem, heldItem) = shown
    val open = requested != null

    val appReduceMotion by AppSettings.reduceAnimation.collectAsState()
    // Android also honours the system's animator scale at zero; iOS's own switch for that is Reduce Motion.
    val reduceMotion = appReduceMotion || remember { platform.UIKit.UIAccessibilityIsReduceMotionEnabled() }
    val reduceDynamicBlur by AppSettings.reduceDynamicBlur.collectAsState()

    val progress = remember { Animatable(0f) }
    LaunchedEffect(open) {
        if (open) {
            progress.animateTo(
                1f,
                if (reduceMotion) tween(140, easing = LinearEasing) else spring(dampingRatio = 0.72f, stiffness = 420f),
            )
        } else {
            progress.animateTo(0f, tween(if (reduceMotion) 110 else 230, easing = FastOutSlowInEasing))
            last = null
        }
    }

    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val plate = (if (dark) Color.Black else Color.White).copy(alpha = if (reduceDynamicBlur) 0.85f else 0.5f)
    val hairline = if (dark) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
    val scrimColor = when {
        reduceDynamicBlur && dark -> Color.Black.copy(alpha = 0.62f)
        reduceDynamicBlur -> Color.Black.copy(alpha = 0.36f)
        dark -> Color.Black.copy(alpha = 0.30f)
        else -> Color.Black.copy(alpha = 0.10f)
    }
    val cardShape = RoundedCornerShape(20.dp)
    val menuShape = RoundedCornerShape(16.dp)
    val platePadding = 8.dp
    // HazeMaterials.ultraThin, as Android's: a 20dp blur under the background colour at 35% (light) / 55% (dark).
    val blurPx = with(LocalDensity.current) { 20.dp.toPx() }
    val frost = MaterialTheme.colorScheme.background.let { it.copy(alpha = if (it.luminance() >= 0.5f) 0.35f else 0.55f) }
    val edgePx = with(LocalDensity.current) { 24.dp.toPx() }
    val swipePx = with(LocalDensity.current) { 64.dp.toPx() }
    val backdrop = LocalAppBackdrop.current

    val insets = WindowInsets.safeDrawing
    var overlayOffset by remember { mutableStateOf(Offset.Zero) }

    Layout(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOffset = it.positionInWindow() }
            // On its way out nothing on it answers: a second tap mid-exit would run an action twice.
            .then(if (open) Modifier else Modifier.pointerInput(Unit) { swallowAll() })
            // iOS has no back button: a swipe in from the left edge closes it, where Android's back does.
            .then(if (!open) Modifier else Modifier.pointerInput(Unit) {
                var fromEdge = false
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { fromEdge = it.x <= edgePx; dragged = 0f },
                    onHorizontalDrag = { _, dx -> if (fromEdge) dragged += dx },
                    onDragEnd = { if (fromEdge && dragged >= swipePx) onDismiss() },
                )
            }),
        content = {
            val backdropAlpha = { progress.value.coerceIn(0f, 1f) }
            Spacer(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = backdropAlpha() }
                    .then(
                        if (reduceDynamicBlur) Modifier
                        else Modifier.drawBackdrop(
                            backdrop = backdrop,
                            shape = { RoundedCornerShape(0.dp) },
                            effects = { blur(blurPx) },
                            highlight = null,
                            shadow = null,
                        ).background(frost),
                    )
                    .background(scrimColor)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = open,
                        onClick = onDismiss,
                    ),
            )
            Box(
                Modifier
                    .then(if (reduceMotion) Modifier else Modifier.shadow(20.dp, cardShape, clip = false))
                    .pointerInput(Unit) {}
                    .clip(cardShape)
                    .background(plate)
                    .border(0.5.dp, hairline, cardShape)
                    .then(if (onPreviewClick != null) Modifier.clickable(enabled = open) { onPreviewClick(menuItem) } else Modifier)
                    .padding(platePadding),
            ) {
                heldItem.image?.let { image ->
                    Image(image, contentDescription = null, contentScale = ContentScale.FillBounds, modifier = Modifier.fillMaxSize())
                }
            }
            Column(
                Modifier
                    .pointerInput(Unit) {}
                    .clip(menuShape)
                    .background(plate)
                    .border(0.5.dp, hairline, menuShape),
            ) {
                actions(menuItem)
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val margin = 12.dp.roundToPx()
        val gap = 10.dp.roundToPx()
        val pad = platePadding.roundToPx()
        val top = insets.getTop(this) + 8.dp.roundToPx()
        val bottom = height - insets.getBottom(this) - 8.dp.roundToPx()

        val scrim = measurables[0].measure(Constraints.fixed(width, height))
        val itemBounds = heldItem.bounds.translate(-overlayOffset)
        val plateW = (itemBounds.width.roundToInt() + pad * 2).coerceAtLeast(1)
        val plateH = (itemBounds.height.roundToInt() + pad * 2).coerceAtLeast(1)
        val card = measurables[1].measure(Constraints.fixed(plateW, plateH))
        val liftScale = ((width - margin * 2f) / plateW).coerceAtMost(1f)
        val visualW = plateW * liftScale
        val visualH = plateH * liftScale

        val menuWidth = (width - margin * 2).coerceAtMost(280.dp.roundToPx()).coerceAtLeast(0)
        val menuMaxHeight = (bottom - top - visualH.roundToInt() - gap).coerceAtLeast(0)
        val menu = measurables[2].measure(Constraints(minWidth = menuWidth, maxWidth = menuWidth, maxHeight = menuMaxHeight))

        // The item stays where it was held when the menu fits below (preferred) or above; else it climbs.
        val visualLeft = (itemBounds.center.x - visualW / 2f)
            .coerceIn(margin.toFloat(), (width - margin - visualW).coerceAtLeast(margin.toFloat()))
        var visualTop = (itemBounds.center.y - visualH / 2f)
            .coerceIn(top.toFloat(), (bottom - visualH).coerceAtLeast(top.toFloat()))
        val menuBelow: Boolean
        when {
            visualTop + visualH + gap + menu.height <= bottom -> menuBelow = true
            visualTop - gap - menu.height >= top -> menuBelow = false
            else -> {
                menuBelow = true
                visualTop = (bottom - menu.height - gap - visualH).coerceAtLeast(top.toFloat())
            }
        }
        val visualCenterX = visualLeft + visualW / 2f
        val visualCenterY = visualTop + visualH / 2f
        val alignEnd = visualCenterX > width / 2f
        val menuX = (if (alignEnd) visualLeft + visualW - menuWidth else visualLeft).roundToInt()
            .coerceIn(margin, (width - margin - menuWidth).coerceAtLeast(margin))
        val menuY = if (menuBelow) (visualTop + visualH + gap).roundToInt() else (visualTop - gap - menu.height).roundToInt()
        val cardX = (visualCenterX - plateW / 2f).roundToInt()
        val cardY = (visualCenterY - plateH / 2f).roundToInt()
        val fromDx = itemBounds.center.x - visualCenterX
        val fromDy = itemBounds.center.y - visualCenterY

        layout(width, height) {
            scrim.place(0, 0)
            card.placeWithLayer(cardX, cardY) {
                val p = progress.value
                if (reduceMotion) {
                    scaleX = liftScale; scaleY = liftScale
                    alpha = p.coerceIn(0f, 1f)
                } else {
                    val scale = lerp(1f, liftScale, p)
                    scaleX = scale; scaleY = scale
                    translationX = lerp(fromDx, 0f, p)
                    translationY = lerp(fromDy, 0f, p)
                    alpha = (p * 3f).coerceIn(0f, 1f)
                }
            }
            menu.placeWithLayer(menuX, menuY) {
                val p = progress.value
                alpha = ((p - 0.1f) / 0.9f).coerceIn(0f, 1f)
                if (!reduceMotion) {
                    transformOrigin = TransformOrigin(if (alignEnd) 1f else 0f, if (menuBelow) 0f else 1f)
                    val scale = lerp(0.55f, 1f, p)
                    scaleX = scale; scaleY = scale
                    translationX = lerp(fromDx, 0f, p)
                    translationY = lerp(fromDy, 0f, p)
                }
            }
        }
    }
}

/** Android's LocalActionRowStyle: true inside a held popup, where rows are compact and carry no header. */
internal val LocalCompactMenu = staticCompositionLocalOf { false }

/**
 * The colours the rows take from the surface they're on: a song sheet's artwork palette, as Android's TintedSheet
 * passes; null (a popup, any other sheet) is Android's neutralMenuPalette, the theme's own.
 */
internal val LocalMenuPalette = staticCompositionLocalOf<com.music.laya.ui.theme.ArtworkPalette?> { null }

/**
 * One menu row, Android's ActionRow: on a sheet the glyph leads; in a held popup the label leads and the glyph sits at
 * the far edge, as a context menu reads. [tint] marks state (a filled heart); [accent] colours the trailing [value].
 */
@Composable
internal fun IosMenuRow(
    icon: ImageVector,
    label: String,
    value: String? = null,
    tint: Color? = null,
    accent: Color = LocalMenuPalette.current?.accent ?: MaterialTheme.colorScheme.primary,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val menu = LocalCompactMenu.current
    // As Android's ActionRow: the popup's surface colour, the page's on a sheet.
    val foreground = if (menu) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onBackground
    val alpha = if (enabled) 1f else 0.4f
    val glyph: @Composable () -> Unit = {
        Icon(icon, null, tint = (tint ?: foreground).copy(alpha = alpha), modifier = Modifier.size(if (menu) 20.dp else 22.dp))
    }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick)
            .then(if (menu) Modifier.heightIn(min = 46.dp).padding(horizontal = 18.dp, vertical = 11.dp)
            else Modifier.padding(horizontal = 22.dp, vertical = 15.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!menu) {
            glyph()
            Spacer(Modifier.width(18.dp))
        }
        Text(
            label,
            color = foreground.copy(alpha = alpha),
            style = MaterialTheme.typography.bodyLarge,
            maxLines = if (menu) 2 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        value?.let {
            Spacer(Modifier.width(12.dp))
            Text(it, color = accent.copy(alpha = alpha), style = MaterialTheme.typography.bodyLarge, maxLines = 1)
        }
        if (menu) {
            Spacer(Modifier.width(14.dp))
            glyph()
        }
    }
}

/** Android's GroupSeparator: a hairline on a sheet, the thicker band iOS-style context menus use in a popup. */
@Composable
internal fun IosMenuSeparator() {
    val divider = LocalMenuPalette.current?.divider ?: MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    if (LocalCompactMenu.current) Box(Modifier.fillMaxWidth().height(6.dp).background(divider))
    else HorizontalDivider(Modifier.padding(vertical = 6.dp), thickness = 0.5.dp, color = divider)
}

/** A held popup's rows: compact, scrolling when the list outgrows the space. */
@Composable
internal fun IosHeldMenuColumn(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalCompactMenu provides true) {
        Column(Modifier.verticalScroll(rememberScrollState())) { content() }
    }
}

@Composable
internal fun IosHeldMenuRows(actions: List<IosBrowseAction>) = IosHeldMenuColumn {
    actions.forEach { a -> IosMenuRow(a.icon, a.label, a.value, a.tint, onClick = a.onClick) }
}

private suspend fun PointerInputScope.swallowAll() {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}
