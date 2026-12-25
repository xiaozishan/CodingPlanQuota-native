package io.paimon.quota.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.catalog.components.LiquidBottomTab
import com.kyant.backdrop.catalog.components.LiquidBottomTabs
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy

/**
 * 真·液态玻璃底栏：使用开源库 io.github.kyant0:backdrop 的 AGSL 折射/色散引擎，
 * 组件基于其官方示例 LiquidBottomTabs 改造（额度 | + | 设置）。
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
    val selectedTabIndex = if (selected == QuotaDestination.SETTINGS) 2 else 0
    var currentTab by remember { mutableIntStateOf(selectedTabIndex) }

    LaunchedEffect(selected) {
        currentTab = selectedTabIndex
    }

    LiquidBottomTabs(
        selectedTabIndex = { currentTab },
        onTabSelected = { index ->
            when (index) {
                0 -> onSelect(QuotaDestination.HOME)
                2 -> onSelect(QuotaDestination.SETTINGS)
                else -> onAdd()
            }
        },
        backdrop = backdrop,
        tabsCount = 3,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
        LiquidBottomTab(onClick = { currentTab = 0; onSelect(QuotaDestination.HOME) }) {
            Icon(
                imageVector = Icons.Filled.Home,
                contentDescription = "额度",
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(1.dp))
            Text(text = "额度", fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        LiquidBottomTab(onClick = { onAdd() }) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = "添加",
                modifier = Modifier.size(24.dp),
            )
        }
        LiquidBottomTab(onClick = { currentTab = 2; onSelect(QuotaDestination.SETTINGS) }) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = "设置",
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.height(1.dp))
            Text(text = "设置", fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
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
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(340.dp)
                    .drawBackdrop(
                        backdrop = backdrop,
                        shape = { RoundedCornerShape(24.dp) },
                        effects = {
                            vibrancy()
                            blur(20f.dp.toPx())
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
                    androidx.compose.material3.FilledTonalButton(onClick = { onSelect(QuotaDestination.HOME) }) { Text("额度", fontSize = 12.sp) }
                    androidx.compose.material3.FilledTonalButton(onClick = onAdd) { Icon(Icons.Filled.Add, "添加") }
                    androidx.compose.material3.FilledTonalButton(onClick = { onSelect(QuotaDestination.SETTINGS) }) { Text("设置", fontSize = 12.sp) }
                }
            }
        }
    }
}
