package io.paimon.quota.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.paimon.quota.data.ProviderKind

/**
 * 添加供应商（正常独立整页，不再是底部弹出抽屉）。
 */
@Composable
fun AddProviderPage(
    onDismiss: () -> Unit,
    onSelect: (ProviderKind) -> Unit,
    handleBackInternally: Boolean = true,
) {
    if (handleBackInternally) {
        BackHandler(onBack = onDismiss)
    }
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = scheme.background,
        contentColor = scheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "添加供应商",
                        fontSize = 28.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "选择服务，下一步进入页面填写凭据",
                        modifier = Modifier.padding(top = 4.dp),
                        color = scheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("返回")
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Adaptive(148.dp),
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 100.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ProviderKind.entries, key = { it.name }) { kind ->
                    Surface(
                        onClick = { onSelect(kind) },
                        shape = UiShapes.Panel,
                        color = scheme.surfaceVariant.copy(alpha = if (dark) 0.54f else 0.48f),
                        border = BorderStroke(
                            UiDimens.BorderWidth,
                            Color.White.copy(alpha = if (dark) 0.10f else 0.64f),
                        ),
                    ) {
                        Text(
                            text = kind.label,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 2,
                        )
                    }
                }
            }
        }
    }
}
