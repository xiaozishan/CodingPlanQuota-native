@file:OptIn(dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi::class)

package io.paimon.quota.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeChild
import dev.chrisbanes.haze.materials.CupertinoMaterials
import dev.chrisbanes.haze.materials.HazeMaterials

/**
 * 液态玻璃底栏（Liquid Glass Dock）
 * 玻璃材质来自开源库 chrisbanes/haze 的 haze-materials（Apache-2.0），
 * 高光描边与弹性选中胶囊参考开源 Kyant0/AndroidLiquidGlass 的 LiquidBottomTabs（Apache-2.0）造型改造。
 */

enum class QuotaDestination {
    HOME,
    SETTINGS,
}

@Composable
private fun liquidGlassStyle(isDark: Boolean, stronger: Boolean = false) =
    (if (isDark) HazeMaterials.thin() else CupertinoMaterials.thin()).let { base ->
        val baseTint = if (isDark) Color(0xFF16181D).copy(alpha = 0.42f) else Color(0xFFFAFBFF).copy(alpha = 0.38f)
        base.copy(
            backgroundColor = baseTint,
            blurRadius = if (stronger) 36.dp else 28.dp,
            noiseFactor = 0f,
        )
    }

private fun specularBorderBrush(isDark: Boolean): Brush =
    if (isDark) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.42f),
                Color.White.copy(alpha = 0.12f),
                Color.White.copy(alpha = 0.24f),
            )
        )
    } else {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = 0.90f),
                Color.White.copy(alpha = 0.35f),
                Color.White.copy(alpha = 0.70f),
            )
        )
    }

@Composable
fun QuotaBottomDock(
    hazeState: HazeState,
    selected: QuotaDestination,
    onSelect: (QuotaDestination) -> Unit,
    onAdd: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val dockShape = SquircleShape(30.dp)
    val glassStyle = liquidGlassStyle(isDark, stronger = false)

    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .shadow(elevation = 12.dp, shape = dockShape, clip = false)
                .clip(dockShape)
                .hazeChild(state = hazeState, style = glassStyle)
                .border(1.dp, specularBorderBrush(isDark), dockShape),
            shape = dockShape,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 0.dp,
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = if (isDark) 0.12f else 0.42f),
                                0.42f to Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
                                1.0f to Color.White.copy(alpha = if (isDark) 0.08f else 0.28f),
                            )
                        )
                )
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DockTab(
                        selected = selected == QuotaDestination.HOME,
                        onClick = { onSelect(QuotaDestination.HOME) },
                        icon = Icons.Filled.Home,
                        label = "额度",
                        modifier = Modifier.weight(1f),
                    )
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        DockAddButton(onAdd)
                    }
                    DockTab(
                        selected = selected == QuotaDestination.SETTINGS,
                        onClick = { onSelect(QuotaDestination.SETTINGS) },
                        icon = Icons.Filled.Settings,
                        label = "设置",
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
fun QuotaSideDock(
    hazeState: HazeState,
    selected: QuotaDestination,
    onSelect: (QuotaDestination) -> Unit,
    onAdd: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val dockShape = SquircleShape(24.dp)
    val glassStyle = liquidGlassStyle(isDark, stronger = true)

    Box(
        Modifier
            .fillMaxHeight()
            .width(96.dp)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 10.dp, top = 10.dp, end = 6.dp, bottom = 10.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .shadow(elevation = 10.dp, shape = dockShape, clip = false)
                .clip(dockShape)
                .hazeChild(state = hazeState, style = glassStyle)
                .border(1.dp, specularBorderBrush(isDark), dockShape),
            shape = dockShape,
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shadowElevation = 0.dp,
        ) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                DockTab(
                    selected = selected == QuotaDestination.HOME,
                    onClick = { onSelect(QuotaDestination.HOME) },
                    icon = Icons.Filled.Home,
                    label = "额度",
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                DockAddButton(onAdd)
                Spacer(Modifier.height(10.dp))
                DockTab(
                    selected = selected == QuotaDestination.SETTINGS,
                    onClick = { onSelect(QuotaDestination.SETTINGS) },
                    icon = Icons.Filled.Settings,
                    label = "设置",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DockTab(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val selectedColor = MaterialTheme.colorScheme.primary
    val contentColor by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "liquidTabProgress",
    )
    val pillScale by animateFloatAsState(
        targetValue = if (selected) 1f else 0.88f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow),
        label = "liquidPillScale",
    )

    val pillShape = SquircleShape(20.dp)
    val pillBrush = Brush.verticalGradient(
        listOf(
            selectedColor.copy(alpha = (if (isDark) 0.34f else 0.22f) * contentColor),
            selectedColor.copy(alpha = (if (isDark) 0.18f else 0.12f) * contentColor),
        )
    )
    val pillBorderBrush = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = 0.75f * contentColor),
            Color.White.copy(alpha = 0.15f * contentColor),
        )
    )

    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = pillShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 3.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = pillScale
                        scaleY = pillScale
                        alpha = contentColor
                    }
                    .background(pillBrush, pillShape)
                    .border(1.dp, pillBorderBrush, pillShape)
            )
            Column(
                Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    modifier = Modifier.size(22.dp),
                    tint = if (selected) selectedColor else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = label,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) selectedColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun DockAddButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(40.dp),
        shape = SquircleShape(13.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 3.dp,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "添加",
                modifier = Modifier.size(24.dp),
            )
        }
    }
}
