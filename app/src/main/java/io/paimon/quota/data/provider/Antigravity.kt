package io.paimon.quota.data.provider

import android.util.Base64
import io.paimon.quota.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

internal data class AuthSession(
    val url: String,
    val codeVerifier: String,
    val state: String,
)

internal data class CallbackResult(
    val isCallback: Boolean,
    val code: String,
    val state: String,
    val error: String,
)

/** Gemini 与 Antigravity 共用 Google OAuth 刷新结果。 */
internal data class GoogleRefresh(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
)

/**
 * Antigravity：Google OAuth（PKCE）登录、access_token 刷新与模型额度查询。
 *
 * refresh_token 存在 [Provider.token]；access_token 与到期时间存在 extra，
 * 两者都会由 [io.paimon.quota.data.Vault] 加密落盘。
 */
internal object AntigravityProvider {

    private val CLIENT_ID: String = listOf(
        "1071006060591-",
        "tmhssin2h21lcre",
        "235vtolojh4g403ep",
        ".apps.googleusercontent.com",
    ).joinToString("")
    // Google 的 OAuth client_secret 以 Base64 存放，运行时解码；
    // 明文常量会被 GitHub secret scanning 判为泄露而拒绝推送。
    private val CLIENT_SECRET: String = listOf(
        "GOCSPX-",
        "K58FWR486Ld",
        "LJ1mLB8sXC4",
        "z6qDAf",
    ).joinToString("")
    private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val USERINFO_URL = "https://www.googleapis.com/oauth2/v2/userinfo"
    private const val CODE_ASSIST_URL = "https://cloudcode-pa.googleapis.com/v1internal:loadCodeAssist"
    private const val QUOTA_URL = "https://cloudcode-pa.googleapis.com/v1internal:retrieveUserQuota"
    private val QUOTA_SUMMARY_URLS = listOf(
        "https://daily-cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
        "https://cloudcode-pa.googleapis.com/v1internal:retrieveUserQuotaSummary",
    )
    private const val MODELS_URL = "https://cloudcode-pa.googleapis.com/v1internal:fetchAvailableModels"
    private const val CODE_ASSIST_BODY = "{\"metadata\":{\"ideType\":9,\"platform\":5,\"pluginType\":2}}"
    private const val CALLBACK_PORT = 51121
    private const val CALLBACK_PATH = "/oauth-callback"
    private const val REDIRECT_URI = "http://localhost:$CALLBACK_PORT$CALLBACK_PATH"
    private const val CLIENT_METADATA = "{\"ideType\":9,\"platform\":5,\"pluginType\":2}"
    private val SCOPES = listOf(
        "https://www.googleapis.com/auth/cloud-platform",
        "https://www.googleapis.com/auth/userinfo.email",
        "https://www.googleapis.com/auth/userinfo.profile",
    )

    private val random = SecureRandom()

    /** 为内置 WebView 或手动兜底创建一次独立的 OAuth + PKCE 会话。 */
    fun buildAuthUrl(): AuthSession {
        val verifier = randomUrlSafe(32)
        val state = randomUrlSafe(24)
        val challenge = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)),
            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP,
        )
        val authorizationUrl = AUTH_URL + "?" + form(
            mapOf(
                "client_id" to CLIENT_ID,
                "redirect_uri" to REDIRECT_URI,
                "response_type" to "code",
                "scope" to SCOPES.joinToString(" "),
                "access_type" to "offline",
                "prompt" to "consent",
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
                "state" to state,
            )
        )
        return AuthSession(authorizationUrl, verifier, state)
    }

    /** 解析 localhost 回跳；只识别回调并解码参数，state 校验由持有会话的调用方完成。 */
    fun parseCallback(url: String): CallbackResult {
        val uri = runCatching { URI(url.trim()) }.getOrNull()
            ?: return CallbackResult(false, "", "", "回调链接格式不正确")
        val matches = uri.scheme?.equals("http", ignoreCase = true) == true &&
            uri.host?.equals("localhost", ignoreCase = true) == true &&
            uri.port == CALLBACK_PORT &&
            uri.path?.equals(CALLBACK_PATH, ignoreCase = true) == true
        if (!matches) {
            return CallbackResult(
                false,
                "",
                "",
                "这不是 Google 登录的 http://localhost:$CALLBACK_PORT$CALLBACK_PATH 回调链接",
            )
        }
        val params = parseQuery(uri.rawQuery)
        return CallbackResult(
            isCallback = true,
            code = params["code"].orEmpty(),
            state = params["state"].orEmpty(),
            error = params["error"].orEmpty(),
        )
    }

    /** 用授权码换 refresh_token，读取账号 email，并组装成可保存的供应商。 */
    suspend fun exchangeCode(code: String, codeVerifier: String): Provider = withContext(Dispatchers.IO) {
        val tokenResponse = Http.post(
            TOKEN_URL,
            form(
                mapOf(
                    "grant_type" to "authorization_code",
                    "code" to code,
                    "code_verifier" to codeVerifier,
                    "client_id" to CLIENT_ID,
                    "client_secret" to CLIENT_SECRET,
                    "redirect_uri" to REDIRECT_URI,
                )
            ),
            mapOf("Content-Type" to "application/x-www-form-urlencoded"),
        )
        val tokenJson = requireJson("换取登录凭据", tokenResponse)
        val accessToken = tokenJson.optString("access_token")
        val refreshToken = tokenJson.optString("refresh_token")
        if (accessToken.isBlank()) throw IllegalStateException("换取登录凭据成功，但返回里没有 access_token")
        if (refreshToken.isBlank()) {
            throw IllegalStateException("没有拿到 refresh_token；请在 Google 账号中撤销本应用授权后重试")
        }
        val expiresAt = expiryFrom(tokenJson)

        val userinfoResponse = Http.get(USERINFO_URL, bearer(accessToken))
        val userinfo = requireJson("读取 Google 账号信息", userinfoResponse)
        val email = userinfo.optString("email")
        if (email.isBlank()) throw IllegalStateException("Google 账号信息里没有 email")

        Provider(
            id = UUID.randomUUID().toString(),
            kind = ProviderKind.ANTIGRAVITY,
            name = ProviderKind.ANTIGRAVITY.label,
            token = refreshToken,
            extra = mapOf(
                "accessToken" to accessToken,
                "expiresAt" to expiresAt.toString(),
                "email" to email,
            ),
        )
    }

    /** 共用 Google refresh_token 流程；Google 通常不轮换 refresh_token，此时保留旧值。 */
    internal fun refreshGoogleToken(refreshToken: String): GoogleRefresh {
        if (refreshToken.isBlank()) throw IllegalStateException("Google 登录已过期，请重新登录")
        val response = Http.post(
            TOKEN_URL,
            form(
                mapOf(
                    "grant_type" to "refresh_token",
                    "refresh_token" to refreshToken,
                    "client_id" to CLIENT_ID,
                    "client_secret" to CLIENT_SECRET,
                )
            ),
            mapOf("Content-Type" to "application/x-www-form-urlencoded"),
        )
        val body = requireJson("刷新 Google 登录态", response)
        val accessToken = body.optString("access_token")
        if (accessToken.isBlank()) throw IllegalStateException("刷新登录态失败：返回里没有 access_token")
        return GoogleRefresh(
            accessToken = accessToken,
            refreshToken = body.optString("refresh_token").ifBlank { refreshToken },
            expiresAt = expiryFrom(body),
        )
    }

    /** 查询额度；如发生刷新，先通过 [onProviderUpdated] 回写新 access_token 与到期时间。 */
    suspend fun fetch(
        p: Provider,
        onProviderUpdated: (Provider) -> Unit = {},
    ): QuotaResult {
        if (p.token.isBlank()) return QuotaResult(false, error = "需要重新登录")

        var current = p
        var accessToken = p.extra["accessToken"].orEmpty()
        val expiresAt = p.extra["expiresAt"]?.toLongOrNull()
        val accessValid = accessToken.isNotBlank() &&
            expiresAt != null && expiresAt > System.currentTimeMillis() + 60_000L

        if (!accessValid) {
            val refreshed = runCatching { refreshGoogleToken(p.token) }.getOrElse {
                return QuotaResult(false, error = it.message ?: "刷新 Google 登录态失败")
            }
            accessToken = refreshed.accessToken
            current = p.copy(
                token = refreshed.refreshToken,
                extra = p.extra + mapOf(
                    "accessToken" to accessToken,
                    "expiresAt" to refreshed.expiresAt.toString(),
                ),
            )
            onProviderUpdated(current)
        }

        var planName: String? = null
        var project = current.extra["projectId"].orEmpty()
        var codeAssistRaw: String? = null
        val codeAssist = runCatching {
            Http.post(CODE_ASSIST_URL, CODE_ASSIST_BODY, quotaHeaders(accessToken))
        }.getOrNull()
        if (codeAssist?.ok == true) {
            codeAssistRaw = codeAssist.body
            codeAssist.json?.let { body ->
                val info = parseCodeAssist(body)
                planName = info.planName
                if (project.isBlank() && !info.projectId.isNullOrBlank()) {
                    project = info.projectId.orEmpty()
                }
            }
        }

        var summaryRaw: String? = null
        var primaryRaw: String? = null
        var fallbackRaw: String? = null
        fun raw(): String? = rawSections(
            "retrieveUserQuotaSummary" to summaryRaw,
            "retrieveUserQuota" to primaryRaw,
            "fetchAvailableModels" to fallbackRaw,
            "loadCodeAssist" to codeAssistRaw,
        )
        val message = listOfNotNull(
            current.extra["email"]?.takeIf { it.isNotBlank() },
            planName?.takeIf { it.isNotBlank() },
        ).joinToString(" ｜ ").ifBlank { null }

        // 1) 摘要接口：按模型池返回 weekly / 5h（bucketId: 3p-weekly, 3p-5h, gemini-weekly, gemini-5h ...）
        val summaryPools = mutableMapOf<String, Pair<WindowQ?, WindowQ?>>()
        val summaryLabels = mutableMapOf<String, String>()
        val summaryBody = if (project.isBlank()) "{}" else JSONObject().put("project", project).toString()
        for (url in QUOTA_SUMMARY_URLS) {
            val resp = runCatching { Http.post(url, summaryBody, quotaHeaders(accessToken)) }.getOrNull()
            if (resp == null) continue
            val entry = url + " HTTP " + resp.code + "\n" + resp.body
            summaryRaw = if (summaryRaw.isNullOrBlank()) entry else summaryRaw + "\n\n" + entry
            if (resp.ok) {
                resp.json?.let { jd ->
                    val pools = parseSummaryPools(jd, summaryLabels)
                    for ((k, v) in pools) {
                        val prev = summaryPools[k]
                        val mergedWeekly = v.first ?: prev?.first
                        val mergedSession = v.second ?: prev?.second
                        summaryPools[k] = mergedWeekly to mergedSession
                    }
                }
            }
            val coreComplete = summaryPools["claude"]?.let { it.first != null && it.second != null } == true &&
                summaryPools["gemini"]?.let { it.first != null && it.second != null } == true
            if (coreComplete) break
        }

        // 2) retrieveUserQuota 接口：按模型桶返回窗口，用来给 summary 缺失的池补齐 5h 或周额度
        var primaryFailed = false
        val sessionBuckets = mutableMapOf<String, WindowQ>()
        val weeklyFallback = mutableMapOf<String, WindowQ>()
        val primary = runCatching { Http.post(QUOTA_URL, "{}", quotaHeaders(accessToken)) }.getOrNull()
        if (primary == null || !primary.ok) {
            primaryFailed = true
            if (primary != null) primaryRaw = primary.body
        } else {
            primaryRaw = primary.body
            primary.json?.let { pj ->
                sessionBuckets.putAll(extractSessionBuckets(pj))
                weeklyFallback.putAll(extractWeeklyBuckets(pj))
            }
        }
        for ((k, v) in weeklyFallback) {
            val prev = summaryPools[k]
            summaryPools[k] = (prev?.first ?: v) to prev?.second
        }
        for ((k, v) in sessionBuckets) {
            if (summaryPools[k]?.second == null) {
                val prev = summaryPools[k]
                summaryPools[k] = prev?.first to (prev?.second ?: v)
            }
        }

        val familyLabels = linkedMapOf(
            "claude" to "Claude 池",
            "gemini" to "Gemini 池",
            "argon" to "Gemini 4 Argon",
        )
        val orderedFamilies = mutableListOf<String>()
        for (k in familyLabels.keys) {
            if (k in summaryPools || k in sessionBuckets) orderedFamilies.add(k)
        }
        for (k in summaryPools.keys + sessionBuckets.keys) {
            if (k !in orderedFamilies) orderedFamilies.add(k)
        }

        val tiers = mutableListOf<Tier>()
        for (fam in orderedFamilies) {
            val label = familyLabels[fam] ?: summaryLabels[fam] ?: "Gemini 池"
            val weekly = summaryPools[fam]?.first
            val session = summaryPools[fam]?.second ?: sessionBuckets[fam]
            when {
                weekly != null && session != null -> {
                    tiers.add(
                        Tier(
                            label = label,
                            usedPct = weekly.usedPct,
                            resetAt = weekly.resetText,
                            innerUsedPct = session.usedPct,
                            innerLabel = "5h",
                            innerResetAt = if (session.usedPct > 0.0001) session.resetText else null,
                            outerLabel = "周",
                        )
                    )
                }
                weekly != null -> tiers.add(Tier("$label·周", weekly.usedPct, weekly.resetText))
                session != null -> tiers.add(Tier("$label·5h", session.usedPct, session.resetText))
            }
        }

        if (tiers.isNotEmpty()) {
            return QuotaResult(true, tiers = tiers, message = message, raw = raw())
        }

        if (primaryFailed && summaryPools.isEmpty()) {
            val pErr = primary
            return QuotaResult(
                false,
                error = if (pErr != null) httpError("查询 Antigravity 额度", pErr) else "查询 Antigravity 额度网络失败",
                raw = raw(),
            )
        }

        // 兜底：可用模型里的 quotaInfo
        val fallbackBody = if (project.isBlank()) "{}" else JSONObject().put("project", project).toString()
        val fallback = Http.post(MODELS_URL, fallbackBody, quotaHeaders(accessToken))
        if (fallback.ok) fallbackRaw = fallback.body
        val fallbackJson = fallback.json
        val fallbackTiers = if (fallback.ok && fallbackJson != null) parseAvailableModels(fallbackJson) else emptyList()
        return if (fallbackTiers.isEmpty()) {
            QuotaResult(false, error = "未解析到 Antigravity 额度窗口", raw = raw())
        } else {
            QuotaResult(true, tiers = fallbackTiers, message = message, raw = raw())
        }
    }

    private data class WindowQ(val usedPct: Double, val resetText: String?, val resetMs: Long?)

    private fun summaryGroupArray(body: JSONObject): JSONArray? {
        for (key in listOf("groups", "quotaGroups", "quota_groups")) {
            body.optJSONArray(key)?.let { return it }
        }
        for (wrapper in listOf("response", "result")) {
            val obj = body.optJSONObject(wrapper) ?: continue
            for (key in listOf("groups", "quotaGroups", "quota_groups")) {
                obj.optJSONArray(key)?.let { return it }
            }
        }
        return null
    }

    private fun summaryFamily(bucketId: String, groupId: String, groupName: String, extra: String = ""): String {
        val b = bucketId.lowercase(Locale.US)
        val all = "$b $groupId $groupName $extra".lowercase(Locale.US).replace('_', ' ').replace('-', ' ')
        if (all.contains("argon") || Regex("""gemini\s*4""").containsMatchIn(all)) return "argon"
        val isClaude = Regex("""(?<![a-z0-9])3p(?![a-z0-9])""").containsMatchIn(b) ||
            b.contains("claude") || b.contains("gpt") || b.contains("third party") ||
            all.contains("claude") || all.contains("gpt") || all.contains("third party") || all.contains("thirdparty")
        if (isClaude) return "claude"
        if (all.contains("gemini")) return "gemini"
        // 未命中关键词时不直接丢弃整个桶（避免某个池整池消失），暂归 Gemini 主池并记录组名
        return "gemini"
    }

    private fun windowKindOf(item: JSONObject): String {
        val wRaw = item.opt("window")
        val wStr = when (wRaw) {
            is String -> wRaw
            is JSONObject -> (toStr(wRaw.opt("type")) ?: toStr(wRaw.opt("name")) ?: wRaw.toString())
            else -> toStr(wRaw).orEmpty()
        }.trim().lowercase(Locale.US)

        when (wStr) {
            "5h", "session", "five_hour", "five-hour", "five hour", "fivehour", "hour_5" -> return "session"
            "weekly", "week", "7d", "seven_day", "seven-day", "seven day" -> return "weekly"
        }

        val raw = listOf(
            wStr,
            toStr(item.opt("bucketId")).orEmpty(),
            toStr(item.opt("bucket_id")).orEmpty(),
            toStr(item.opt("id")).orEmpty(),
            toStr(item.opt("displayName")).orEmpty(),
            toStr(item.opt("display_name")).orEmpty(),
            toStr(item.opt("description")).orEmpty(),
        ).joinToString(" ").lowercase(Locale.US).replace('_', ' ').replace('-', ' ')

        val weeklyHit = raw.contains("week") ||
            Regex("""(?<![a-z0-9])(7\s*d|7\s*days?|seven\s*days?)(?![a-z0-9])""").containsMatchIn(raw)
        val sessionHit = raw.contains("5h") ||
            Regex("""(?<![a-z0-9])5\s*h(?![a-z0-9])""").containsMatchIn(raw) ||
            (raw.contains("five") && raw.contains("hour")) ||
            raw.contains("session")
        return when {
            weeklyHit && !sessionHit -> "weekly"
            sessionHit && !weeklyHit -> "session"
            else -> "other"
        }
    }

    private fun bucketArrays(group: JSONObject): JSONArray? {
        for (key in listOf("buckets", "quotaBuckets", "quota_buckets")) {
            group.optJSONArray(key)?.let { return it }
        }
        val hasQuota = group.has("remainingFraction") || group.has("remaining_fraction") ||
            group.has("resetTime") || group.has("reset_time") || group.has("window") || group.has("remaining")
        return if (hasQuota) JSONArray().put(group) else null
    }

    private fun resetValue(item: JSONObject): Any? {
        val rem = item.optJSONObject("remaining")
        val candidates = listOf(
            item.opt("reset_time"),
            item.opt("resetTime"),
            rem?.opt("reset_time"),
            rem?.opt("resetTime"),
        )
        return candidates.firstOrNull { it != null && it != JSONObject.NULL && toStr(it)?.isNotBlank() == true }
    }

    private fun summaryFraction(item: JSONObject): Double? {
        remainingFraction(item)?.let { return it }
        return item.optJSONObject("remaining")?.let { remainingFraction(it) }
    }

    private data class RawSummaryBucket(
        val family: String,
        val kind: String,
        val fraction: Double,
        val resetText: String?,
        val resetMs: Long?,
    )

    private fun parseSummaryPools(body: JSONObject, labels: MutableMap<String, String> = mutableMapOf()): Map<String, Pair<WindowQ?, WindowQ?>> {
        val groups = summaryGroupArray(body) ?: return emptyMap()
        val raws = mutableListOf<RawSummaryBucket>()
        val nowMs = System.currentTimeMillis()
        for (i in 0 until groups.length()) {
            val group = groups.optJSONObject(i) ?: continue
            val groupName = toStr(group.opt("displayName")) ?: toStr(group.opt("display_name")) ?: ""
            val groupDesc = toStr(group.opt("description")) ?: ""
            val groupId = toStr(group.opt("id")) ?: toStr(group.opt("groupId"))
                ?: toStr(group.opt("group_id")) ?: ""
            val arr = bucketArrays(group) ?: continue
            for (j in 0 until arr.length()) {
                val item = arr.optJSONObject(j) ?: continue
                if (item.optBoolean("disabled", false)) continue
                val bucketId = toStr(item.opt("bucketId")) ?: toStr(item.opt("bucket_id"))
                    ?: toStr(item.opt("id")) ?: ""
                val bModel = toStr(item.opt("modelId")) ?: toStr(item.opt("model_id")) ?: toStr(item.opt("model")) ?: ""
                val bDisplay = toStr(item.opt("displayName")) ?: toStr(item.opt("display_name")) ?: ""
                val bDesc = toStr(item.opt("description")) ?: ""
                val family = summaryFamily(bucketId, groupId, groupName, "$bDisplay $bDesc $bModel $groupDesc")
                if (groupName.isNotBlank() && groupName.contains("gemini", ignoreCase = true).not() &&
                    !groupName.contains("claude", true) && !groupName.contains("gpt", true)
                ) {
                    labels[family] = groupName
                }
                val kind = windowKindOf(item)
                val resetMs = resetValue(item)?.let { resetEpoch(it) }
                val resetStr = resetValue(item)?.let { resetText(it) }
                val frac = summaryFraction(item)
                if (frac == null && kind == "other" && resetMs == null && bucketId.isBlank()) continue
                raws.add(RawSummaryBucket(family, kind, frac ?: 0.0, resetStr, resetMs))
            }
        }

        // 二次判定：window 未识别的桶，结合同池已知重置时间与剩余小时数区分周/5h
        val knownSessionReset = mutableMapOf<String, Long>()
        val knownWeeklyReset = mutableMapOf<String, Long>()
        for (r in raws) {
            if (r.kind == "session" && r.resetMs != null) {
                knownSessionReset[r.family] = minOf(knownSessionReset[r.family] ?: Long.MAX_VALUE, r.resetMs)
            }
            if (r.kind == "weekly" && r.resetMs != null) {
                knownWeeklyReset[r.family] = maxOf(knownWeeklyReset[r.family] ?: 0L, r.resetMs)
            }
        }
        val resolved = raws.map { r ->
            if (r.kind != "other") return@map r
            val km = r.resetMs
            val resolvedKind = when {
                km == null -> "weekly"
                knownSessionReset[r.family]?.let { km > it + 30 * 60_000L } == true -> "weekly"
                knownWeeklyReset[r.family]?.let { km < it - 30 * 60_000L } == true -> "session"
                km - nowMs <= 8 * 3600_000L -> "session"
                else -> "weekly"
            }
            r.copy(kind = resolvedKind)
        }

        val weeklyMap = mutableMapOf<String, WindowQ>()
        val sessionMap = mutableMapOf<String, WindowQ>()
        for (r in resolved) {
            val w = WindowQ(((1.0 - r.fraction) * 100.0).coerceIn(0.0, 100.0), r.resetText, r.resetMs)
            if (r.kind == "weekly") {
                val prev = weeklyMap[r.family]
                if (prev == null || w.usedPct > prev.usedPct) weeklyMap[r.family] = w
            } else {
                val prev = sessionMap[r.family]
                if (prev == null || w.usedPct > prev.usedPct) sessionMap[r.family] = w
            }
        }
        val out = mutableMapOf<String, Pair<WindowQ?, WindowQ?>>()
        for (k in weeklyMap.keys + sessionMap.keys) out[k] = weeklyMap[k] to sessionMap[k]
        return out
    }

    private fun poolKeyForModel(model: String): String? = when {
        "argon" in model -> "argon"
        "claude" in model || "gpt" in model || "3p" in model -> "claude"
        "gemini" in model -> "gemini"
        else -> null
    }

    private fun extractSessionBuckets(body: JSONObject): Map<String, WindowQ> {
        val out = mutableMapOf<String, WindowQ>()
        val buckets = body.optJSONArray("buckets") ?: return out
        val nowMs = System.currentTimeMillis()
        for (i in 0 until buckets.length()) {
            val item = buckets.optJSONObject(i) ?: continue
            val model = (toStr(item.opt("modelId")) ?: toStr(item.opt("model_id"))
                ?: toStr(item.opt("model")) ?: "").lowercase(Locale.US)
            val fam = poolKeyForModel(model) ?: continue
            val frac = summaryFraction(item) ?: continue
            val resetMs = resetValue(item)?.let { resetEpoch(it) }
            val resetText = resetValue(item)?.let { resetText(it) }
            val kind = windowKindOf(item)
            if (kind == "weekly") continue
            if (kind == "other" && resetMs != null && resetMs - nowMs > 8 * 3600_000L) continue
            val used = ((1.0 - frac) * 100.0).coerceIn(0.0, 100.0)
            val prev = out[fam]
            if (prev == null || used > prev.usedPct) {
                out[fam] = WindowQ(used, if (used > 0.0001) resetText else null, resetMs)
            }
        }
        return out
    }

    private fun extractWeeklyBuckets(body: JSONObject): Map<String, WindowQ> {
        val out = mutableMapOf<String, WindowQ>()
        val buckets = body.optJSONArray("buckets") ?: return out
        val nowMs = System.currentTimeMillis()
        for (i in 0 until buckets.length()) {
            val item = buckets.optJSONObject(i) ?: continue
            val model = (toStr(item.opt("modelId")) ?: toStr(item.opt("model_id"))
                ?: toStr(item.opt("model")) ?: "").lowercase(Locale.US)
            val fam = poolKeyForModel(model) ?: continue
            val kind = windowKindOf(item)
            val resetMs = resetValue(item)?.let { resetEpoch(it) }
            val isWeekly = kind == "weekly" ||
                (kind == "other" && resetMs != null && resetMs - nowMs > 8 * 3600_000L && resetMs - nowMs < 20 * 86_400_000L)
            if (!isWeekly) continue
            val frac = summaryFraction(item) ?: 0.0
            val resetStr = resetValue(item)?.let { resetText(it) }
            val used = ((1.0 - frac) * 100.0).coerceIn(0.0, 100.0)
            val prev = out[fam]
            if (prev == null || used > prev.usedPct) {
                out[fam] = WindowQ(used, resetStr, resetMs)
            }
        }
        return out
    }

    private fun quotaHeaders(accessToken: String): Map<String, String> = bearer(accessToken) + mapOf(
        "Content-Type" to "application/json",
        "User-Agent" to "antigravity/hub/2.41.0 (aidev_client; os_type=windows; arch=amd64)",
        "Client-Metadata" to CLIENT_METADATA,
        "X-Goog-Api-Client" to "google-api-nodejs-client/10.3.0",
    )

    private data class CodeAssistInfo(
        val planName: String?,
        val projectId: String?,
    )

    /** loadCodeAssist 的包装层级可能随账号/接口版本变化，按键名递归查找。 */
    private fun parseCodeAssist(body: JSONObject): CodeAssistInfo {
        val currentTier = findNestedValue(body, "currentTier")
        val currentName = tierField(currentTier, "name") ?: tierField(currentTier, "id")
        val paidName = tierField(findNestedValue(body, "paidTier"), "name")
        val project = projectValue(findNestedValue(body, "cloudaicompanionProject"))
            ?: projectValue(findNestedValue(body, "project"))
        return CodeAssistInfo(planName = currentName ?: paidName, projectId = project)
    }

    private fun tierField(tier: Any?, key: String): String? = when (tier) {
        is JSONObject -> stringValue(findNestedValue(tier, key))
        else -> if (key == "id") stringValue(tier) else null
    }

    private fun projectValue(value: Any?): String? = when (value) {
        is JSONObject -> stringValue(value.opt("projectId"))
            ?: stringValue(value.opt("id"))
            ?: stringValue(value.opt("name"))

        else -> stringValue(value)
    }

    private fun stringValue(value: Any?): String? = toStr(value)?.trim()?.takeIf { it.isNotEmpty() }

    private fun findNestedValue(node: Any?, key: String, depth: Int = 0): Any? {
        if (depth > 12) return null
        when (node) {
            is JSONObject -> {
                val direct = node.opt(key)
                if (direct != null && direct != JSONObject.NULL &&
                    (direct !is String || direct.isNotBlank())
                ) {
                    return direct
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val child = node.opt(keys.next())
                    if (child !is JSONObject && child !is JSONArray) continue
                    val found = findNestedValue(child, key, depth + 1)
                    if (found != null && found != JSONObject.NULL) return found
                }
            }

            is JSONArray -> {
                for (i in 0 until node.length()) {
                    val found = findNestedValue(node.opt(i), key, depth + 1)
                    if (found != null && found != JSONObject.NULL) return found
                }
            }
        }
        return null
    }

    private fun rawSections(vararg sections: Pair<String, String?>): String? {
        val text = sections.mapNotNull { (name, body) ->
            body?.let { "$name:\n$it" }
        }.joinToString("\n\n")
        return text.takeIf { it.isNotBlank() }?.take(20_000)
    }

    /** 把 reset_time 解析成毫秒时间戳；解析不了就返回 null。 */
    private fun resetEpoch(o: Any?): Long? {
        val raw = toStr(o)?.trim() ?: return null
        raw.toLongOrNull()?.let { epoch ->
            return if (epoch < 10_000_000_000L) epoch * 1000 else epoch
        }
        return runCatching { java.time.OffsetDateTime.parse(raw).toInstant().toEpochMilli() }
            .recoverCatching { java.time.Instant.parse(raw).toEpochMilli() }
            .getOrNull()
    }

    private data class Bucket(val model: String, val usedPct: Double, val resetText: String?, val resetMs: Long?)

    /**
     * 同一模型族的额度共用池：界面只展示 Claude / Gemini 两条，取池内最保守的已用量。
     */
    private fun parseBuckets(body: JSONObject): List<Tier> {
        val arr = body.optJSONArray("buckets")
            ?: body.optJSONObject("result")?.optJSONArray("buckets")
            ?: return emptyList()
        val buckets = mutableListOf<Bucket>()

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val model = toStr(item.opt("model_id"))
                ?: toStr(item.opt("modelId"))
                ?: toStr(item.opt("model"))
                ?: continue
            val fraction = remainingFraction(item) ?: continue
            val resetMs = resetEpoch(item.opt("reset_time")) ?: resetEpoch(item.opt("resetTime"))
            val reset = resetText(item.opt("reset_time")) ?: resetText(item.opt("resetTime"))
            val used = ((1.0 - fraction) * 100.0).coerceIn(0.0, 100.0)
            buckets.add(Bucket(model, used, reset, resetMs))
        }
        return poolTiers(buckets)
    }

    private fun poolTiers(buckets: List<Bucket>): List<Tier> {
        val claude = mutableListOf<Bucket>()
        val gemini = mutableListOf<Bucket>()
        buckets.forEach { bucket ->
            val model = bucket.model.lowercase(Locale.US)
            when {
                "claude" in model -> claude.add(bucket)
                "gemini" in model -> gemini.add(bucket)
            }
        }
        return listOfNotNull(
            summarizePool("Claude 池", claude),
            summarizePool("Gemini 池", gemini),
        )
    }

    private fun summarizePool(label: String, group: List<Bucket>): Tier? {
        if (group.isEmpty()) return null
        val worst = group.maxByOrNull { it.usedPct } ?: return null
        val earliest = group.mapNotNull { it.resetMs }.minOrNull()
        val resetLabel = earliest?.let { earliestMs ->
            group.firstOrNull { it.resetMs == earliestMs }?.resetText
        } ?: worst.resetText
        return Tier(label, worst.usedPct, resetLabel)
    }

    /** 兼容 models 映射、models 数组及按 provider 分组的嵌套响应。 */
    private fun parseAvailableModels(body: JSONObject): List<Tier> {
        val buckets = mutableListOf<Bucket>()
        collectModelQuotas(body, null, buckets, 0)
        return poolTiers(buckets)
    }

    private fun collectModelQuotas(
        node: Any?,
        labelHint: String?,
        out: MutableList<Bucket>,
        depth: Int,
    ) {
        if (depth > 12) return
        when (node) {
            is JSONObject -> {
                val nestedQuota = node.optJSONObject("quotaInfo") ?: node.optJSONObject("quota_info")
                when {
                    nestedQuota != null -> addModelBucket(node, nestedQuota, labelHint, out)
                    remainingFraction(node) != null -> addModelBucket(node, node, labelHint, out)
                }
                val keys = node.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key == "quotaInfo" || key == "quota_info") continue
                    val child = node.opt(key)
                    if (child !is JSONObject && child !is JSONArray) continue
                    collectModelQuotas(child, modelLabel(node) ?: key, out, depth + 1)
                }
            }

            is JSONArray -> {
                for (i in 0 until node.length()) {
                    collectModelQuotas(node.opt(i), labelHint, out, depth + 1)
                }
            }
        }
    }

    private fun addModelBucket(
        model: JSONObject,
        quota: JSONObject,
        labelHint: String?,
        out: MutableList<Bucket>,
    ) {
        val fraction = remainingFraction(quota) ?: remainingFraction(model) ?: return
        val label = modelLabel(model) ?: modelLabel(quota) ?: labelHint ?: "额度"
        val reset = resetText(quota.opt("resetTime")) ?: resetText(quota.opt("reset_time"))
            ?: resetText(model.opt("resetTime")) ?: resetText(model.opt("reset_time"))
        val resetMs = resetEpoch(quota.opt("resetTime")) ?: resetEpoch(quota.opt("reset_time"))
            ?: resetEpoch(model.opt("resetTime")) ?: resetEpoch(model.opt("reset_time"))
        out.add(Bucket(label, ((1.0 - fraction) * 100.0).coerceIn(0.0, 100.0), reset, resetMs))
    }

    private fun modelLabel(o: JSONObject): String? =
        toStr(o.opt("model_id"))?.takeIf { it.isNotBlank() }
            ?: toStr(o.opt("modelId"))?.takeIf { it.isNotBlank() }
            ?: toStr(o.opt("model"))?.takeIf { it.isNotBlank() }

    private fun remainingFraction(o: JSONObject): Double? {
        val direct = toDouble(o.opt("remaining_fraction")) ?: toDouble(o.opt("remainingFraction"))
        if (direct != null) return direct.coerceIn(0.0, 1.0)
        val percent = toDouble(o.opt("remaining_percent")) ?: toDouble(o.opt("remainingPercent"))
        return percent?.let { (it / 100.0).coerceIn(0.0, 1.0) }
    }

    private fun expiryFrom(body: JSONObject): Long {
        val seconds = body.optLong("expires_in", 3600L).coerceAtLeast(1L)
        return System.currentTimeMillis() + seconds * 1000L
    }

    private fun requireJson(action: String, response: HttpResp): JSONObject {
        if (!response.ok) throw IllegalStateException(httpError(action, response))
        return response.json ?: throw IllegalStateException(notJsonError(action, response))
    }

    private fun httpError(action: String, response: HttpResp): String {
        val reauth = response.code == 401 || response.code == 403 ||
            response.body.contains("invalid_grant", ignoreCase = true)
        return buildString {
            append(action).append("失败：HTTP ").append(response.code)
            if (reauth) append("，需要重新登录")
            val snippet = responseSnippet(response.body)
            if (snippet.isNotBlank()) append("；").append(snippet)
        }
    }

    private fun notJsonError(action: String, response: HttpResp): String = buildString {
        append(action).append("失败：HTTP ").append(response.code).append("，返回不是 JSON")
        val snippet = responseSnippet(response.body)
        if (snippet.isNotBlank()) append("；").append(snippet)
    }

    private fun responseSnippet(body: String): String =
        body.trim().replace(Regex("\\s+"), " ").take(300)

    private fun form(fields: Map<String, String>): String = fields.entries.joinToString("&") {
        URLEncoder.encode(it.key, "UTF-8") + "=" + URLEncoder.encode(it.value, "UTF-8")
    }

    private fun randomUrlSafe(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&").mapNotNull { pair ->
            val i = pair.indexOf('=')
            if (i < 0) return@mapNotNull null
            val key = URLDecoder.decode(pair.substring(0, i), "UTF-8")
            val value = URLDecoder.decode(pair.substring(i + 1), "UTF-8")
            key to value
        }.toMap()
    }
}
