package io.paimon.quota.data.provider

import io.paimon.quota.data.Http
import io.paimon.quota.data.Provider
import io.paimon.quota.data.QuotaResult
import io.paimon.quota.data.Tier
import io.paimon.quota.data.resetText
import io.paimon.quota.data.toDouble
import org.json.JSONObject
import java.net.URLEncoder

/**
 * 阿里云百炼 **Individual（个人版 Token Plan）** 额度查询。
 *
 * 与 Coding Plan 是两套东西：
 * - Coding Plan：控制台 Cookie → queryCodingPlanInstanceInfoV2
 * - Individual  ：控制台 access_token → zeldaHttp.apikeyMgr./tokenplan/personal/api/v2/usage
 *
 * 请求格式对齐官方百炼 CLI（modelstudio-cli packages/core/src/console/gateway.ts）：
 * POST https://{csGateway}/cli/api.json?action={action}&product=sfm_bailian&api={api}
 * Body: params={Api,V,Data{...,cornerstoneParam}}&region={region}
 * Header: Authorization: Bearer <console access_token>
 */
internal object QwenTokenPlanProvider {

    private const val USAGE_API = "zeldaHttp.apikeyMgr./tokenplan/personal/api/v2/usage"
    private const val PRODUCT = "sfm_bailian"

    /** 控制台 CLI 网关（区域 × 站点）。 */
    internal data class Gateway(
        val host: String,
        val action: String,
        val region: String,
        val site: String,
    )

    internal val DOMESTIC = Gateway(
        host = "bailian-cs.console.aliyun.com",
        action = "BroadScopeAspnGateway",
        region = "cn-beijing",
        site = "domestic",
    )

    internal val INTERNATIONAL = Gateway(
        host = "bailian-singapore-cs.alibabacloud.com",
        action = "IntlBroadScopeAspnGateway",
        region = "ap-southeast-1",
        site = "international",
    )

    /** baseUrl 里带 intl / alibabacloud 就只走国际站，否则国内站优先再试国际站。 */
    internal fun gateways(baseUrl: String): List<Gateway> {
        val hint = baseUrl.lowercase()
        return when {
            hint.contains("intl") || hint.contains("alibabacloud") || hint.contains("ap-southeast") ->
                listOf(INTERNATIONAL, DOMESTIC)
            else -> listOf(DOMESTIC, INTERNATIONAL)
        }
    }

    internal fun endpoint(g: Gateway): String {
        val q = "action=${g.action}&product=$PRODUCT&api=" +
            URLEncoder.encode(USAGE_API, "UTF-8")
        return "https://${g.host}/cli/api.json?$q"
    }

    internal fun body(g: Gateway): String {
        val data = JSONObject()
            .put(
                "cornerstoneParam",
                JSONObject()
                    .put("protocol", "V2")
                    .put("console", "ONE_CONSOLE")
                    .put("productCode", "p_efm")
                    .put("switchUserType", 3)
                    .put("consoleSite", "BAILIAN_ALIYUN"),
            )
        val params = JSONObject()
            .put("Api", USAGE_API)
            .put("V", "1.0")
            .put("Data", data)
        return "params=" + URLEncoder.encode(params.toString(), "UTF-8") +
            "&region=" + URLEncoder.encode(g.region, "UTF-8")
    }

    fun fetch(p: Provider): QuotaResult {
        val token = p.token.trim()
        if (token.isEmpty()) return QuotaResult(false, error = "还没有登录百炼控制台")
        var lastError = "未知错误"
        for (g in gateways(p.baseUrl)) {
            val resp = try {
                Http.post(
                    endpoint(g),
                    body(g),
                    mapOf(
                        "Authorization" to "Bearer $token",
                        "Content-Type" to "application/x-www-form-urlencoded",
                        "Accept" to "*/*",
                    ),
                )
            } catch (e: Exception) {
                lastError = e.message ?: "请求失败"
                continue
            }
            if (!resp.ok) {
                lastError = "HTTP ${resp.code}"
                continue
            }
            val json = resp.json
            if (json == null) {
                lastError = "返回不是 JSON"
                continue
            }
            val errCode = json.optJSONObject("data")?.optString("errorCode").orEmpty()
            if (errCode.contains("NotLogined", true)) {
                // 换另一个站点没意义，直接报登录过期
                return QuotaResult(false, error = "控制台登录已过期，请重新登录")
            }
            val payload = unwrap(json)
            val tiers = parseTiers(payload)
            if (tiers.isEmpty()) {
                lastError = "接口没有返回额度字段"
                continue
            }
            return QuotaResult(ok = true, tiers = tiers, raw = resp.body.take(800))
        }
        return QuotaResult(false, error = lastError)
    }

    /** 与 CLI 的 unwrapResponse 一致：DataV2.data.data → data.data → DataV2 → data → 根。 */
    internal fun unwrap(json: JSONObject): JSONObject {
        val data = json.optJSONObject("data") ?: return json
        val v2 = data.optJSONObject("DataV2")
        if (v2 != null) {
            val inner = v2.optJSONObject("data")
            val innerData = inner?.optJSONObject("data")
            return innerData ?: inner ?: v2
        }
        return data.optJSONObject("data") ?: data
    }

    private val WINDOW = Regex("^per(\\d+)(Hour|Day|Week|Month)(Percentage|ResetTime)$")

    /** 解析 per5HourPercentage / per1MonthPercentage 之类的窗口字段。 */
    internal fun parseTiers(payload: JSONObject): List<Tier> {
        data class Win(var count: Long = 0, var unit: String = "", var pct: Double? = null, var reset: String? = null)

        val wins = LinkedHashMap<String, Win>()
        val it = payload.keys()
        while (it.hasNext()) {
            val key = it.next()
            val m = WINDOW.find(key) ?: continue
            val count = m.groupValues[1].toLongOrNull() ?: continue
            val unit = m.groupValues[2]
            val kind = m.groupValues[3]
            val name = "per$count$unit"
            val w = wins.getOrPut(name) { Win(count = count, unit = unit) }
            val value = toDouble(payload.opt(key))
            if (kind == "Percentage") w.pct = value else w.reset = resetText(payload.opt(key))
        }
        return wins.values
            .filter { it.pct != null }
            .sortedBy { it.count * hours(it.unit) }
            .map { w ->
                val pct = (w.pct ?: 0.0)
                Tier(label = windowLabel(w.count, w.unit), usedPct = pct.coerceIn(0.0, 100.0), resetAt = w.reset)
            }
    }

    private fun hours(unit: String) = when (unit) {
        "Hour" -> 1L
        "Day" -> 24L
        "Week" -> 24L * 7
        else -> 24L * 30
    }

    private fun windowLabel(count: Long, unit: String): String = when (unit) {
        "Hour" -> "每${count}小时"
        "Day" -> "每${count}天"
        "Week" -> "每周"
        else -> "每月"
    }
}
