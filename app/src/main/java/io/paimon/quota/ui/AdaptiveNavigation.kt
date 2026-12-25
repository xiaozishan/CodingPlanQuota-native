package io.paimon.quota.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import com.kyant.capsule.ContinuousCapsule
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch


enum class QuotaDestination {
    HOME,
    SETTINGS,
}

private val RoundHomeIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "RoundHome",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.1f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(3.6f, 11.0f)
            // smooth curved roof using cubicTo
            curveTo(4.2f, 10.0f, 4.6f, 9.6f, 5.2f, 9.1f)
            lineTo(10.1f, 4.7f)
            curveTo(11.2f, 3.6f, 12.8f, 3.6f, 13.9f, 4.7f)
            lineTo(18.8f, 9.1f)
            curveTo(19.4f, 9.6f, 19.8f, 10.0f, 20.4f, 11.0f)
            // rounded body
            moveTo(6.0f, 9.5f)
            lineTo(6.0f, 17.4f)
            curveTo(6.0f, 18.8f, 6.8f, 19.6f, 8.2f, 19.6f)
            lineTo(15.8f, 19.6f)
            curveTo(17.2f, 19.6f, 18.0f, 18.8f, 18.0f, 17.4f)
            lineTo(18.0f, 9.5f)
            // rounded door arch
            moveTo(10.0f, 19.6f)
            lineTo(10.0f, 15.0f)
            curveTo(10.0f, 14.2f, 10.9f, 13.4f, 12.0f, 13.4f)
            curveTo(13.1f, 13.4f, 14.0f, 14.2f, 14.0f, 15.0f)
            lineTo(14.0f, 19.6f)
        }
    }.build()
}

private val RoundSettingsIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "RoundSettings",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.9f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            val n = 96
            for (i in 0..n) {
                val t = (2.0 * Math.PI * i) / n
                val r = 8.1 + 1.35 * cos(8 * t)
                val x = (12.0 + r * cos(t)).toFloat()
                val y = (12.0 + r * sin(t)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
            val cr = 3.2
            val n2 = 48
            for (i in 0..n2) {
                val t = (2.0 * Math.PI * i) / n2
                val x = (12.0 + cr * cos(t)).toFloat()
                val y = (12.0 + cr * sin(t)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }
    }.build()
}

private val RoundAddIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "RoundAdd",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2.4f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            moveTo(12f, 5.4f)
            lineTo(12f, 18.6f)
            moveTo(5.4f, 12f)
            lineTo(18.6f, 12f)
        }
    }.build()
}

@Composable
fun QuotaBottomDock(
    backdrop: Backdrop,
    selected: QuotaDestination,
    onSelect: (QuotaDestination) -> Unit,
    onAdd: () -> Unit,
    onAddOrigin: (Offset) -> Unit = {},
) {
    val isLight = !isSystemInDarkTheme()
    val primary = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant

    val scope = rememberCoroutineScope()
    val currentSelected by rememberUpdatedState(selected)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val posAnim = remember { Animatable(if (selected == QuotaDestination.SETTINGS) 1f else 0f) }
    val pressAnim = remember { Animatable(0f) }
    var dragging by remember { mutableStateOf(false) }

    LaunchedEffect(selected) {
        if (!dragging) {
            posAnim.animateTo(
                if (selected == QuotaDestination.SETTINGS) 1f else 0f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f, visibilityThreshold = 0.01f),
            )
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 5.dp, top = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        // 图标胶囊：只显示圆润图标不显示文字，采用 G2 连续曲率胶囊形状
        BoxWithConstraints(
            modifier = Modifier
                .width(148.dp)
                .height(62.dp)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { ContinuousCapsule },
                    effects = {
                        vibrancy()
                        blur(16f.dp.toPx())
                        lens(
                            refractionHeight = 10f.dp.toPx(),
                            refractionAmount = 14f.dp.toPx(),
                            depthEffect = false,
                            chromaticAberration = false,
                        )
                    },
                    highlight = null,
                    shadow = {
                        Shadow(
                            radius = 18.dp,
                            offset = DpOffset(0.dp, 5.dp),
                            color = Color.Black.copy(alpha = if (isLight) 0.18f else 0.38f),
                            alpha = 1f,
                        )
                    },
                    onDrawSurface = {
                        drawRect(
                            if (isLight) Color.White.copy(alpha = 0.32f)
                            else Color(0xFF1C1E26).copy(alpha = 0.36f)
                        )
                    },
                ),
        ) {
            val density = LocalDensity.current
            val slotWidthPx = constraints.maxWidth / 2f
            val insetPx = with(density) { 6.dp.toPx() }
            val bubbleWidthPx = slotWidthPx - 2f * insetPx
            val bubbleHeightPx = constraints.maxHeight - 2f * insetPx
            val bubbleW = with(density) { bubbleWidthPx.toDp() }
            val bubbleH = with(density) { bubbleHeightPx.toDp() }
            val press = pressAnim.value.coerceIn(0f, 1f)

            Box(
                modifier = Modifier
                    .offset {
                        val xPx = posAnim.value * slotWidthPx + insetPx
                        IntOffset(xPx.roundToInt(), insetPx.roundToInt())
                    }
                    .graphicsLayer {
                        scaleX = 1f + 0.20f * press
                        scaleY = 1f + 0.14f * press
                    }
                    .width(bubbleW)
                    .height(bubbleH)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { ContinuousCapsule },
                        effects = {
                            vibrancy()
                            blur((4f + 4f * press).dp.toPx())
                            lens(
                                refractionHeight = (6f + 5f * press).dp.toPx(),
                                refractionAmount = (10f + 12f * press).dp.toPx(),
                                depthEffect = true,
                                chromaticAberration = false,
                            )
                        },
                        highlight = null,
                        shadow = {
                            Shadow(
                                radius = (10.dp + (8 * press).dp),
                                offset = DpOffset(0.dp, (3 + 2 * press).dp),
                                color = Color.Black.copy(alpha = if (isLight) 0.18f + 0.06f * press else 0.32f),
                                alpha = 1f,
                            )
                        },
                        onDrawSurface = {
                            drawRect(
                                if (isLight) Color.White.copy(alpha = 0.50f + 0.10f * press)
                                else Color.White.copy(alpha = 0.14f + 0.06f * press)
                            )
                        },
                    ),
            )

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isHome = selected == QuotaDestination.HOME
                RoundTabIcon(
                    icon = RoundHomeIcon,
                    active = isHome,
                    activeColor = primary,
                    inactiveColor = inactiveColor,
                    modifier = Modifier.weight(1f),
                )
                RoundTabIcon(
                    icon = RoundSettingsIcon,
                    active = !isHome,
                    activeColor = primary,
                    inactiveColor = inactiveColor,
                    modifier = Modifier.weight(1f),
                )
            }

            // 手势层：按住放大、跟手拖动滑动药丸、松手弹到最近页签；轻点切页
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(slotWidthPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            dragging = true
                            val baseSlotPos = posAnim.value
                            var latestRaw = baseSlotPos
                            scope.launch {
                                pressAnim.animateTo(1f, spring(dampingRatio = 0.56f, stiffness = 440f, visibilityThreshold = 0.01f))
                            }
                            var totalDx = 0f
                            var moved = false
                            val slop = viewConfiguration.touchSlop
                            var lastX = down.position.x
                            var cancelled = false

                            try {
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: run {
                                        cancelled = true
                                        break
                                    }
                                    if (!ch.pressed) break
                                    val dx = ch.position.x - lastX
                                    lastX = ch.position.x
                                    totalDx += dx
                                    if (!moved && abs(totalDx) > slop) moved = true
                                    if (moved) {
                                        val raw = baseSlotPos + totalDx / slotWidthPx
                                        latestRaw = raw
                                        val target = when {
                                            raw < 0f -> raw * 0.35f
                                            raw > 1f -> 1f + (raw - 1f) * 0.35f
                                            else -> raw
                                        }
                                        scope.launch { posAnim.snapTo(target) }
                                        ch.consume()
                                    }
                                }
                            } catch (ce: kotlinx.coroutines.CancellationException) {
                                throw ce
                            } finally {
                                dragging = false
                            }

                            val destSlot = when {
                                cancelled -> (if (currentSelected == QuotaDestination.SETTINGS) 1 else 0)
                                moved -> if (latestRaw >= 0.5f) 1 else 0
                                else -> if (down.position.x < slotWidthPx) 0 else 1
                            }
                            scope.launch {
                                pressAnim.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 380f, visibilityThreshold = 0.01f))
                            }
                            scope.launch {
                                posAnim.animateTo(
                                    destSlot.toFloat(),
                                    spring(dampingRatio = 0.72f, stiffness = 420f, visibilityThreshold = 0.01f),
                                )
                            }
                            val dest = if (destSlot == 1) QuotaDestination.SETTINGS else QuotaDestination.HOME
                            if (!cancelled && dest != currentSelected) {
                                currentOnSelect(dest)
                            }
                        }
                    },
            )
        }

        // 右下端独立圆润加号圆钮
        Box(
            modifier = Modifier
                .size(58.dp)
                .onGloballyPositioned { coords ->
                    onAddOrigin(coords.boundsInRoot().center)
                }
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(16f.dp.toPx())
                        lens(
                            refractionHeight = 8f.dp.toPx(),
                            refractionAmount = 14f.dp.toPx(),
                            depthEffect = false,
                            chromaticAberration = false,
                        )
                    },
                    highlight = null,
                    shadow = {
                        Shadow(
                            radius = 18.dp,
                            offset = DpOffset(0.dp, 5.dp),
                            color = Color.Black.copy(alpha = if (isLight) 0.18f else 0.38f),
                            alpha = 1f,
                        )
                    },
                    onDrawSurface = {
                        drawRect(
                            if (isLight) Color.White.copy(alpha = 0.34f)
                            else Color(0xFF1C1E26).copy(alpha = 0.36f)
                        )
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        onClick = onAdd,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = RoundAddIcon,
                    contentDescription = "添加",
                    tint = primary,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

@Composable
private fun RoundTabIcon(
    icon: ImageVector,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) activeColor else inactiveColor,
            modifier = Modifier.size(25.dp),
        )
    }
}

@Composable
fun QuotaSideDock(
    backdrop: Backdrop,
    selected: QuotaDestination,
    onSelect: (QuotaDestination) -> Unit,
    onAdd: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(96.dp)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(8.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { RoundedCornerShape(24.dp) },
                    effects = {
                        vibrancy()
                        blur(16f.dp.toPx())
                        lens(10f.dp.toPx(), 20f.dp.toPx(), depthEffect = true, chromaticAberration = false)
                    },
                ),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.2f),
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(
                Modifier.fillMaxSize().padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(onClick = { onSelect(QuotaDestination.HOME) }) { Text("额度", fontSize = 12.sp) }
                FilledTonalButton(onClick = onAdd) { Icon(RoundAddIcon, "添加") }
                FilledTonalButton(onClick = { onSelect(QuotaDestination.SETTINGS) }) { Text("设置", fontSize = 12.sp) }
            }
        }
    }
}
