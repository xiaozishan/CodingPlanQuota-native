package io.paimon.quota.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.paimon.quota.data.Provider
import io.paimon.quota.data.QuotaResult
import io.paimon.quota.data.Tier
import java.util.Locale
import kotlin.math.roundToInt

@Composable
private fun LinearBar(
    percent: Double,
    color: Color,
    modifier: Modifier = Modifier,
    heightDp: Int = 9,
) {
    val fraction = (percent.takeIf { it.isFinite() } ?: 0.0).coerceIn(0.0, 100.0) / 100.0
    val animated by animateFloatAsState(targetValue = fraction.toFloat(), animationSpec = tween(240), label = "barFill")
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    Canvas(modifier = modifier.fillMaxWidth().height(heightDp.dp)) {
        val h = size.height
        val w = size.width
        if (w <= 0f || h <= 0f) return@Canvas
        val radius = h / 2f
        drawRoundRect(
            color = trackColor,
            topLeft = Offset.Zero,
            size = Size(w, h),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
            style = Fill,
        )
        val fillW = (w * animated.coerceIn(0f, 1f)).coerceAtLeast(if (animated > 0.005f) h * 0.6f else 0f)
        if (fillW > 0f) {
            drawRoundRect(
                color = color,
                topLeft = Offset.Zero,
                size = Size(fillW, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                style = Fill,
            )
        }
    }
}

@Composable
private fun MiniBarRow(tag: String, valueText: String, percent: Double) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = tag,
            modifier = Modifier.width(34.dp),
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(6.dp))
        LinearBar(
            percent = percent,
            color = gaugeColorAt(GaugeKind.USAGE, percent),
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = valueText,
            modifier = Modifier.width(40.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TierBarItem(tier: Tier, modifier: Modifier = Modifier) {
    val inner = tier.innerUsedPct?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
    val outerPct = tier.usedPct.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0) ?: 0.0
    val cleanLabel = tier.label.replace("窗口", "").trim()

    Column(modifier = modifier.fillMaxWidth()) {
        if (inner != null) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = cleanLabel,
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!tier.resetAt.isNullOrBlank()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "外重置 ${tier.resetAt}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val outerTag = (tier.outerLabel?.takeIf { it.isNotBlank() } ?: "外").let { "外$it" }
            val innerTag = (tier.innerLabel?.takeIf { it.isNotBlank() } ?: "内").let { "内$it" }
            MiniBarRow(tag = outerTag.take(4), valueText = "${outerPct.roundToInt()}%", percent = outerPct)
            Spacer(Modifier.height(6.dp))
            MiniBarRow(tag = innerTag.take(4), valueText = "${inner.roundToInt()}%", percent = inner)
            if (!tier.innerResetAt.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "内重置 ${tier.innerResetAt}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = cleanLabel,
                    modifier = Modifier.weight(1f),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = tier.valueText ?: "${outerPct.roundToInt()}%",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(5.dp))
            LinearBar(percent = outerPct, color = gaugeColorAt(GaugeKind.USAGE, outerPct), modifier = Modifier.fillMaxWidth())
            if (!tier.resetAt.isNullOrBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "重置 ${tier.resetAt}",
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun TierBarGrid(tiers: List<Tier>) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        tiers.forEach { tier -> TierBarItem(tier = tier) }
    }
}

@Composable
fun AccountTierBarGrid(
    accounts: List<Provider>,
    results: Map<String, QuotaResult>,
    onEdit: (Provider) -> Unit,
) {
    val maxTierCount = accounts.maxOfOrNull { results[it.id]?.tiers?.size ?: 0 } ?: 0
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (tierIndex in 0 until maxTierCount) {
            accounts.forEachIndexed { accountIndex, provider ->
                val tier = results[provider.id]?.tiers?.getOrNull(tierIndex)
                if (tier != null) {
                    TierBarItem(
                        tier = tier.copy(label = "${accountLabel(provider, accountIndex)} · ${tier.label}"),
                        modifier = Modifier.clickable { onEdit(provider) },
                    )
                }
            }
        }
    }
}

@Composable
fun BalanceBar(balance: Double, balanceText: String?) {
    val amount = balance.takeIf { it.isFinite() } ?: 0.0
    val percent = (amount / 100.0).coerceIn(0.0, 1.0) * 100.0
    val giftText = balanceText?.substringAfter(" · ", "")?.takeIf { it.isNotBlank() }
    Column(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("账户余额", modifier = Modifier.weight(1f), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "¥${String.format(Locale.US, "%.2f", amount)}",
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(Modifier.height(6.dp))
        LinearBar(percent = percent, color = gaugeColorAt(GaugeKind.BALANCE, percent), modifier = Modifier.fillMaxWidth())
        if (giftText != null) {
            Spacer(Modifier.height(4.dp))
            Text(giftText, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun BalanceBarGroup(
    accounts: List<Provider>,
    results: Map<String, QuotaResult>,
    onEdit: (Provider) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        accounts.forEachIndexed { index, provider ->
            val result = results[provider.id]
            val amount = result?.takeIf { it.ok }?.balanceAmount?.takeIf { it.isFinite() }
            val percent = amount?.let { (it / 100.0).coerceIn(0.0, 1.0) * 100.0 } ?: 0.0
            Column(modifier = Modifier.fillMaxWidth().clickable { onEdit(provider) }) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        accountLabel(provider, index),
                        modifier = Modifier.weight(1f),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        amount?.let { "¥${String.format(Locale.US, "%.2f", it)}" } ?: if (result?.ok == false) "失败" else "--",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Spacer(Modifier.height(5.dp))
                LinearBar(percent = percent, color = gaugeColorAt(GaugeKind.BALANCE, percent), modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
