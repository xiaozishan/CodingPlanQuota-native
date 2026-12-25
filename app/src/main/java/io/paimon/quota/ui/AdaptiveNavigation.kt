package io.paimon.quota.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import kotlin.math.roundToInt

/**
 * 酷安 v16 风格液态玻璃底栏（Coolapk-style Liquid Glass Bottom Bar）
 * 底层使用 io.github.kyant0:backdrop 的 AGSL lens 折射/色散 shader（与酷安 v16 同谱系）。
 * 与官方教学示例的差别：选中水滴透镜泡「常态也带折射」，按酷安配方做薄边缘圈、轻磨砂与高光。
 */

enum class QuotaDestination {
    HOME,
    SETTINGS,
}

@Composable
fun QuotaBottomDock(
    backdrop: Backdrop,
    selected: QuotaDestination,
    onSelect: (QuotaDestination) -> Unit,
    onAdd: () -> Unit,
) {
    val isLight = !isSystemInDarkTheme()
    val primary = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.onSurfaceVariant
    val barShape = RoundedCornerShape(32.dp)
    // 黄金比例小泡：44dp 高 × 71dp 宽（≈ φ 1.618），不拉满槽位，呈圆润长方形
    val bubbleShape = RoundedCornerShape(16.dp)

    // 主胶囊槽位：0=额度（左），1=设置（右）
    val posAnim = remember { Animatable(if (selected == QuotaDestination.SETTINGS) 1f else 0f) }
    LaunchedEffect(selected) {
        val target = if (selected == QuotaDestination.SETTINGS) 1f else 0f
        posAnim.animateTo(
            target,
            animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f, visibilityThreshold = 0.01f),
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, bottom = 14.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 主胶囊：明确 color 内嵌透明度的投影（不再被二次相乘变 1%）+ 细描边
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .height(62.dp)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { barShape },
                    effects = {
                        vibrancy()
                        blur(7f.dp.toPx())
                        lens(
                            refractionHeight = 12f.dp.toPx(),
                            refractionAmount = 22f.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true,
                        )
                    },
                    highlight = { Highlight.Default },
                    shadow = {
                        Shadow(
                            radius = 20.dp,
                            offset = DpOffset(0.dp, 6.dp),
                            color = Color.Black.copy(alpha = if (isLight) 0.22f else 0.42f),
                            alpha = 1f,
                        )
                    },
                    onDrawSurface = {
                        drawRect(
                            if (isLight) Color.White.copy(alpha = 0.46f)
                            else Color(0xFF1C1E26).copy(alpha = 0.46f)
                        )
                    },
                )
                .border(
                    1.dp,
                    if (isLight) Color.Black.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.15f),
                    barShape,
                ),
        ) {
            val density = LocalDensity.current
            val slotWidthPx = constraints.maxWidth / 2f

            // 移动外框负责跨槽位移，内部水滴泡居中固定黄金尺寸
            Box(
                modifier = Modifier
                    .offset { IntOffset((posAnim.value * slotWidthPx).roundToInt(), 0) }
                    .width(with(density) { slotWidthPx.toDp() })
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .width(71.dp)
                        .height(44.dp)
                        .drawBackdrop(
                            backdrop = backdrop,
                            shape = { bubbleShape },
                            effects = {
                                vibrancy()
                                lens(
                                    refractionHeight = 8f.dp.toPx(),
                                    refractionAmount = 16f.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true,
                                )
                            },
                            highlight = { Highlight.Default },
                            shadow = {
                                Shadow(
                                    radius = 12.dp,
                                    offset = DpOffset(0.dp, 3.dp),
                                    color = Color.Black.copy(alpha = if (isLight) 0.20f else 0.36f),
                                    alpha = 1f,
                                )
                            },
                            innerShadow = {
                                InnerShadow(
                                    radius = 5.dp,
                                    offset = DpOffset(0.dp, 2.dp),
                                    color = Color.Black.copy(alpha = 0.14f),
                                    alpha = 1f,
                                )
                            },
                            onDrawSurface = {
                                drawRect(
                                    if (isLight) Color.White.copy(alpha = 0.72f)
                                    else Color.White.copy(alpha = 0.20f)
                                )
                            },
                        )
                        .border(
                            1.dp,
                            if (isLight) Color.Black.copy(alpha = 0.07f) else Color.White.copy(alpha = 0.18f),
                            bubbleShape,
                        ),
                )
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val isHome = selected == QuotaDestination.HOME
                CoolapkTab(
                    icon = Icons.Filled.Home,
                    label = "额度",
                    active = isHome,
                    activeColor = primary,
                    inactiveColor = inactiveColor,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(QuotaDestination.HOME) },
                )
                CoolapkTab(
                    icon = Icons.Filled.Settings,
                    label = "设置",
                    active = !isHome,
                    activeColor = primary,
                    inactiveColor = inactiveColor,
                    modifier = Modifier.weight(1f),
                    onClick = { onSelect(QuotaDestination.SETTINGS) },
                )
            }
        }

        // 右侧独立液态玻璃加号圆钮：同样补齐明显外阴影与细描边
        Box(
            modifier = Modifier
                .size(58.dp)
                .drawBackdrop(
                    backdrop = backdrop,
                    shape = { CircleShape },
                    effects = {
                        vibrancy()
                        blur(7f.dp.toPx())
                        lens(
                            refractionHeight = 10f.dp.toPx(),
                            refractionAmount = 20f.dp.toPx(),
                            depthEffect = true,
                            chromaticAberration = true,
                        )
                    },
                    highlight = { Highlight.Default },
                    shadow = {
                        Shadow(
                            radius = 20.dp,
                            offset = DpOffset(0.dp, 6.dp),
                            color = Color.Black.copy(alpha = if (isLight) 0.22f else 0.42f),
                            alpha = 1f,
                        )
                    },
                    onDrawSurface = {
                        drawRect(
                            if (isLight) Color.White.copy(alpha = 0.50f)
                            else Color(0xFF1C1E26).copy(alpha = 0.48f)
                        )
                    },
                )
                .border(
                    1.dp,
                    if (isLight) Color.Black.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.15f),
                    CircleShape,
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
                    imageVector = Icons.Filled.Add,
                    contentDescription = "添加",
                    tint = primary,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

@Composable
private fun CoolapkTab(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) activeColor else inactiveColor,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            color = if (active) activeColor else inactiveColor,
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
                FilledTonalButton(onClick = onAdd) { Icon(Icons.Filled.Add, "添加") }
                FilledTonalButton(onClick = { onSelect(QuotaDestination.SETTINGS) }) { Text("设置", fontSize = 12.sp) }
            }
        }
    }
}
