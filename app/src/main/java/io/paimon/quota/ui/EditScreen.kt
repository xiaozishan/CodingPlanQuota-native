package io.paimon.quota.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import io.paimon.quota.data.Provider
import io.paimon.quota.data.ProviderKind
import io.paimon.quota.data.provider.AntigravityProvider
import io.paimon.quota.data.provider.AuthSession
import io.paimon.quota.data.provider.ChatgptPlusProvider
import io.paimon.quota.data.provider.GeminiProvider
import io.paimon.quota.data.provider.GeminiWebQuota
import io.paimon.quota.data.provider.QwenCodingPlanProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** 每种供应商除主凭据外还要填的字段 */
private data class ExtraField(
    val key: String,
    val label: String,
    val secret: Boolean = false,
    val multiline: Boolean = false,
)

private fun fieldsFor(kind: ProviderKind): List<ExtraField> = when (kind) {
    ProviderKind.ZHIPU_TEAM -> listOf(
        ExtraField("organizationId", "组织 ID"),
        ExtraField("projectId", "项目 ID"),
    )

    ProviderKind.VOLCENGINE -> listOf(
        ExtraField("accessKeyId", "AccessKey ID"),
        ExtraField("secretAccessKey", "Secret AccessKey", secret = true),
        ExtraField("region", "region（可空，默认 cn-beijing）"),
    )

    ProviderKind.CODEX -> listOf(ExtraField("accountId", "ChatGPT Account ID（可选）"))

    ProviderKind.CHATGPT_PLUS -> listOf(
        ExtraField("sessionJson", "Session JSON（旧版兼容，可留空）", secret = true, multiline = true),
    )

    ProviderKind.MIMO -> listOf(
        ExtraField("backendUrl", "后端地址（模式①）"),
        ExtraField("backendToken", "后端 Token（模式①）", secret = true),
        ExtraField("cookie", "Cookie（模式②直连）", secret = true),
    )

    ProviderKind.QWEN_CLOUD_INDIVIDUAL -> listOf(
        ExtraField("cookie", "阿里云控制台 Cookie（默认）", secret = true, multiline = true),
    )

    ProviderKind.QWEN_TOKEN_PLAN -> listOf(
        ExtraField("consoleBaseUrl", "控制台地址（可空；填国际站地址走国际）"),
    )

    else -> emptyList()
}

/** 主凭据字段是否显示 */
private fun showsMainKey(kind: ProviderKind): Boolean = when (kind) {
    ProviderKind.CHATGPT_PLUS, ProviderKind.VOLCENGINE, ProviderKind.MIMO,
    ProviderKind.ANTIGRAVITY -> false
    else -> true
}

private fun tokenLabel(kind: ProviderKind): String = when (kind) {
    ProviderKind.CODEX -> "ChatGPT access_token"
    ProviderKind.ANTHROPIC -> "Claude OAuth access_token"
    ProviderKind.GEMINI -> "Google OAuth access_token（可留空，推荐下方登录）"
    ProviderKind.CODEX_FEELOL -> "feelol token"
    ProviderKind.GITHUB_COPILOT -> "GitHub Copilot OAuth token"
    ProviderKind.QWEN_CLOUD_INDIVIDUAL -> "Coding Plan API Key（备用，可留空）"
    ProviderKind.QWEN_TOKEN_PLAN -> "控制台 access_token（可用下方浏览器登录）"
    else -> "API Key"
}

private fun hintText(kind: ProviderKind): String = when (kind) {
    ProviderKind.CODEX ->
        "access_token 从 chatgpt.com/api/auth/session 取；内部接口，过期需重新获取。"
    ProviderKind.ANTHROPIC ->
        "OAuth access_token，走 platform.claude.com 的 usage 接口；实验性支持。"
    ProviderKind.GEMINI ->
        "默认读取 Gemini 网页版（Google AI Pro）额度；Cloud Code 仅是可选模型配额备用，手贴 access_token 仍保留。"
    ProviderKind.ANTIGRAVITY ->
        "使用 Google OAuth + PKCE 登录；refresh_token 与 access_token 只加密保存在本机。"
    ProviderKind.ZHIPU -> "国内站走 open.bigmodel.cn，国际站走 api.z.ai（按你填的地址判断）。"
    ProviderKind.ZHIPU_TEAM -> "团队版端点带 ?type=2，需要组织 ID 与项目 ID 两个头部。"
    ProviderKind.MINIMAX -> "留空走国内 api.minimaxi.com；填含 minimax.io 的地址则走国际站。"
    ProviderKind.ZENMUX -> "填 ZenMux 控制台复制的完整额度端点（返回 usage_percentage 的那个）。"
    ProviderKind.OPENCODE_GO -> "固定走 opencode.ai/zen/go/v1/usage；403 表示没有 Go 订阅。"
    ProviderKind.VOLCENGINE -> "用 AK/SK 签名请求；region 留空按 cn-beijing 处理。"
    ProviderKind.CODEX_FEELOL -> "第三方中转 feea.lol，实验性支持。"
    ProviderKind.CHATGPT_PLUS -> "主路径使用 OpenAI OAuth + PKCE 登录并查询用量；旧版手贴 Session JSON 仍可按续费日显示倒计时。"
    ProviderKind.MIMO -> "两种模式二选一：后端地址 + Token，或直连 Cookie。"
    ProviderKind.GITHUB_COPILOT ->
        "粘贴 Copilot 登录使用的 GitHub OAuth token（通常以 ghu_ 开头）；查询 api.github.com/copilot_internal/user 的 Premium requests 余额。内部接口可能变动。"
    ProviderKind.QWEN_CLOUD_INDIVIDUAL ->
        "默认使用控制台会话：先登录对应区域的阿里云百炼 Coding Plan 页面，再从浏览器开发者工具 Network 复制该控制台请求的完整 Cookie。Cookie 与备用 API Key 都加密保存，只发往所选控制台；自定义地址会收到凭据，请只填写信任的 HTTPS 地址。控制台地址留空时依次查询国际站和国内站，填写后只查该分区。失败卡片会显示 HTTP 状态码和限量响应片段。"
    ProviderKind.QWEN_TOKEN_PLAN ->
        "百炼 Individual（个人版 Token Plan）：点下方按钮用系统浏览器打开控制台登录，登录完自动把 access_token 带回来，不用手工抓 Cookie。查询走 cli/api.json 的 tokenplan/personal/api/v2/usage。"
    ProviderKind.CUSTOM -> "地址返回 JSON 时优先读 used_pct，否则显示原始返回片段。"
    else -> "凭据只保存在本机，用 Android Keystore 加密（AES-256-GCM）。"
}

private fun expiryText(raw: String?): String {
    val ms = raw?.toLongOrNull() ?: return "未知"
    val text = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ms))
    return if (ms <= System.currentTimeMillis()) "$text（已过期）" else text
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScreen(
    existing: Provider?,
    initialKind: ProviderKind = ProviderKind.DEEPSEEK,
    onBack: () -> Unit,
    onSave: (Provider) -> Unit,
    onDelete: ((Provider) -> Unit)?,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val providerId = remember { existing?.id ?: UUID.randomUUID().toString() }
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var kind by remember { mutableStateOf(existing?.kind ?: initialKind) }
    var baseUrl by remember { mutableStateOf(existing?.baseUrl ?: "") }
    var keyText by remember { mutableStateOf(existing?.token ?: "") }
    var loginBusy by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var authSession by remember { mutableStateOf<AuthSession?>(null) }
    var manualLogin by remember { mutableStateOf(false) }
    var manualCallback by remember { mutableStateOf("") }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    var chatGptAuthSession by remember { mutableStateOf<AuthSession?>(null) }
    var qwenLoginUrl by remember { mutableStateOf<String?>(null) }
    val extras = remember {
        mutableStateMapOf<String, String>().apply {
            existing?.extra?.forEach { (k, v) -> put(k, v) }
        }
    }

    // 登录弹窗打开时由弹窗独占返回，避免关闭弹窗的同时又退出编辑页。
    BackHandler(
        enabled = authSession == null && chatGptAuthSession == null && qwenLoginUrl == null,
        onBack = onBack,
    )

    qwenLoginUrl?.let { url ->
        QwenLoginDialog(
            startUrl = url,
            onCancel = { qwenLoginUrl = null },
            onCookie = { cookie, landedUrl ->
                extras["cookie"] = cookie
                if (landedUrl.contains("alibabacloud.com")) {
                    extras["consoleBaseUrl"] = QwenCodingPlanProvider.INTL_DASHBOARD_URL
                }
                qwenLoginUrl = null
            },
        )
    }

    fun cancelLogin() {
        loginJob?.cancel()
        loginJob = null
        loginBusy = false
        loginError = null
        authSession = null
        chatGptAuthSession = null
    }

    fun openManualAuthorization(session: AuthSession) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(session.url)))
        } catch (_: ActivityNotFoundException) {
            loginError = "没有找到可打开 Google 登录页的浏览器，请复制授权链接后手动打开"
        }
    }

    fun exchange(session: AuthSession, code: String) {
        if (loginBusy) return
        loginBusy = true
        loginError = null
        loginJob = scope.launch {
            try {
                val loginKind = kind
                val loggedIn = when (loginKind) {
                    ProviderKind.GEMINI -> GeminiProvider.exchangeCode(code, session.codeVerifier)
                    else -> AntigravityProvider.exchangeCode(code, session.codeVerifier)
                }
                val mergedExtra = buildMap {
                    putAll(loggedIn.extra)
                    if (loginKind == ProviderKind.ANTIGRAVITY) {
                        extras["projectId"]?.takeIf { it.isNotBlank() }?.let { put("projectId", it) }
                    }
                }
                // 保留当前表单的 id、名称和项目，复用保存入口回到列表并自动查询额度。
                onSave(
                    loggedIn.copy(
                        id = providerId,
                        name = name.ifBlank { loginKind.label },
                        baseUrl = baseUrl,
                        extra = mergedExtra,
                    )
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                loginError = e.message ?: "Google 登录失败"
            } finally {
                loginBusy = false
                loginJob = null
            }
        }
    }

    fun exchangeChatGpt(session: AuthSession, code: String) {
        if (loginBusy) return
        loginBusy = true
        loginError = null
        loginJob = scope.launch {
            try {
                val loggedIn = ChatgptPlusProvider.exchangeCode(code, session.codeVerifier)
                onSave(
                    loggedIn.copy(
                        id = providerId,
                        name = name.ifBlank { ProviderKind.CHATGPT_PLUS.label },
                        baseUrl = baseUrl,
                    )
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                loginError = e.message ?: "OpenAI 登录失败"
            } finally {
                loginBusy = false
                loginJob = null
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = androidx.compose.ui.Alignment.TopCenter,
        ) {
            val pagePadding = if (maxWidth >= 600.dp) 24.dp else 16.dp
            Column(
                Modifier
                    .widthIn(max = 840.dp)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(start = pagePadding, end = pagePadding),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 8.dp,
                ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (existing == null) "添加供应商" else "编辑供应商",
                    modifier = Modifier.weight(1f),
                    fontSize = 30.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                )
                TextButton(onClick = onBack, shape = UiShapes.Control) { Text("返回") }
                TextButton(
                    enabled = !loginBusy,
                    shape = UiShapes.Control,
                    onClick = {
                        onSave(
                            Provider(
                                id = providerId,
                                kind = kind,
                                name = name.ifBlank { kind.label },
                                baseUrl = baseUrl,
                                token = keyText.trim(),
                                extra = extras.filterValues { it.isNotBlank() },
                            )
                        )
                    },
                ) { Text("保存") }
            }
            Text("类型", color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChipRows(
                options = ProviderKind.entries,
                selected = kind,
                label = { it.label },
                onSelect = { kind = it },
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                shape = UiShapes.Panel,
                label = { Text("名称（可留空）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            if (showsMainKey(kind)) {
                OutlinedTextField(
                    value = keyText,
                    onValueChange = { keyText = it },
                    shape = UiShapes.Panel,
                    label = { Text(tokenLabel(kind)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (kind == ProviderKind.QWEN_TOKEN_PLAN) {
                var regionIndex by remember { mutableStateOf(0) }
                Button(
                    shape = UiShapes.Control,
                    enabled = !loginBusy,
                    onClick = {
                        loginError = null
                        loginBusy = true
                        val target = if (regionIndex == 0) {
                            "https://bailian.console.aliyun.com"
                        } else {
                            "https://modelstudio.console.alibabacloud.com"
                        }
                        scope.launch {
                            try {
                                val token = QwenConsoleLogin.login(context, target)
                                keyText = token
                                extras["consoleBaseUrl"] = target
                                loginError = "登录成功，access_token 已填好"
                            } catch (e: Exception) {
                                loginError = "登录失败：" + (e.message ?: "超时或回调没到")
                            } finally {
                                loginBusy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (loginBusy) "等待浏览器登录…" else "用系统浏览器登录（百炼 Individual）")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    listOf("国内控制台" to 0, "国际控制台" to 1).forEach { (label, idx) ->
                        OutlinedButton(
                            shape = UiShapes.Control,
                            border = BorderStroke(
                                UiDimens.BorderWidth,
                                MaterialTheme.colorScheme.outline,
                            ),
                            onClick = { regionIndex = idx },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (regionIndex == idx) "✓ $label" else label)
                        }
                    }
                }

                loginError?.let { msg ->
                    Text(
                        msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (kind == ProviderKind.QWEN_CLOUD_INDIVIDUAL) {
                var regionIndex by remember { mutableStateOf(0) }
                Button(
                    shape = UiShapes.Control,
                    onClick = {
                        loginError = null
                        qwenLoginUrl = if (regionIndex == 0) {
                            QwenCodingPlanProvider.DASHBOARD_URL
                        } else {
                            QwenCodingPlanProvider.INTL_DASHBOARD_URL
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("登录并自动获取 Cookie") }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    listOf(
                        "国内控制台" to QwenCodingPlanProvider.DASHBOARD_URL,
                        "国际控制台" to QwenCodingPlanProvider.INTL_DASHBOARD_URL,
                    ).forEachIndexed { index, (label, _) ->
                        OutlinedButton(
                            shape = UiShapes.Control,
                            border = BorderStroke(
                                UiDimens.BorderWidth,
                                MaterialTheme.colorScheme.outline,
                            ),
                            onClick = {
                                regionIndex = index
                                loginError = "已选$label，点上面的按钮直接登录"
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(label) }
                    }
                }
                loginError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }

            if (kind == ProviderKind.ANTIGRAVITY || kind == ProviderKind.GEMINI) {
                Button(
                    enabled = !loginBusy,
                    shape = UiShapes.Control,
                    onClick = {
                        loginError = null
                        manualLogin = false
                        authSession = if (kind == ProviderKind.GEMINI) {
                            GeminiProvider.buildAuthUrl()
                        } else {
                            AntigravityProvider.buildAuthUrl()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        when {
                            loginBusy -> "正在完成 Google 登录…"
                            keyText.isBlank() -> "使用 Google 登录"
                            else -> "重新使用 Google 登录"
                        }
                    )
                }

                TextButton(
                    enabled = !loginBusy,
                    shape = UiShapes.Control,
                    onClick = {
                        val session = if (kind == ProviderKind.GEMINI) {
                            GeminiProvider.buildAuthUrl()
                        } else {
                            AntigravityProvider.buildAuthUrl()
                        }
                        loginError = null
                        manualCallback = ""
                        manualLogin = true
                        authSession = session
                        openManualAuthorization(session)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("无法打开网页？手动粘贴回调链接", fontSize = 12.sp)
                }

                if (kind == ProviderKind.GEMINI) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Cloud Code 备用", fontSize = 14.sp)
                            Text(
                                "网页额度失败时查询模型配额；不是 Google AI Pro 网页用量",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = extras["cloudcodeFallback"]?.toBooleanStrictOrNull() == true,
                            onCheckedChange = { extras["cloudcodeFallback"] = it.toString() },
                        )
                    }
                }

                loginError?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                if (keyText.isNotBlank() ||
                    (kind == ProviderKind.GEMINI && !extras["refresh_token"].isNullOrBlank())
                ) {
                    if (kind == ProviderKind.GEMINI && extras["refresh_token"].isNullOrBlank()) {
                        Text("当前使用手动 access_token；过期后需重新粘贴或改用 Google 登录。")
                    } else {
                        Text("登录账号：" + extras["email"].orEmpty().ifBlank { "未知" })
                        Text(
                            "访问令牌到期：" + expiryText(extras["expiresAt"]),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                        )
                    }
                    OutlinedButton(
                        enabled = !loginBusy,
                        shape = UiShapes.Control,
                        border = BorderStroke(UiDimens.BorderWidth, MaterialTheme.colorScheme.outline),
                        onClick = {
                            keyText = ""
                            listOf("accessToken", "refresh_token", "expiresAt", "email").forEach(extras::remove)
                            // 退出登录也立即保存，避免仅清空界面而旧凭据仍留在本机。
                            onSave(
                                Provider(
                                    id = providerId,
                                    kind = kind,
                                    name = name.ifBlank { kind.label },
                                    token = "",
                                    extra = extras.filterValues { it.isNotBlank() },
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("退出登录") }
                }
            }

            if (kind == ProviderKind.CHATGPT_PLUS) {
                Button(
                    enabled = !loginBusy,
                    shape = UiShapes.Control,
                    onClick = {
                        loginError = null
                        chatGptAuthSession = ChatgptPlusProvider.buildAuthUrl()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (keyText.isBlank()) "使用 OpenAI 登录" else "重新使用 OpenAI 登录")
                }
                if (keyText.isNotBlank()) {
                    Text("已通过 OpenAI OAuth 登录")
                    Text(
                        "访问令牌到期：" + expiryText(extras["expiresAt"]),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                } else if (!extras["sessionJson"].isNullOrBlank()) {
                    Text(
                        "当前使用旧版 Session JSON；建议改用 OpenAI 登录。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                    )
                }
            }

            if (kind.needsBaseUrl) {
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    shape = UiShapes.Panel,
                    label = {
                        Text(
                            when (kind) {
                                ProviderKind.ZENMUX -> "额度端点 URL"
                                ProviderKind.QWEN_CLOUD_INDIVIDUAL -> "控制台地址（分区，可空）"
                                else -> "接口地址（返回 JSON）"
                            },
                        )
                    },
                    placeholder = {
                        if (kind == ProviderKind.QWEN_CLOUD_INDIVIDUAL) {
                            Text("留空自动探测；也可粘贴控制台分区地址")
                        }
                    },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            fieldsFor(kind).forEach { f ->
                val v = extras[f.key].orEmpty()
                OutlinedTextField(
                    value = v,
                    onValueChange = { extras[f.key] = it },
                    shape = UiShapes.Panel,
                    label = { Text(f.label) },
                    singleLine = !f.multiline,
                    minLines = if (f.multiline) 4 else 1,
                    visualTransformation = if (f.secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text(
                hintText(kind),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 12.sp,
            )

            if (existing != null && onDelete != null) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onDelete(existing) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = UiShapes.Control,
                    border = BorderStroke(UiDimens.BorderWidth, MaterialTheme.colorScheme.outline),
                ) {
                    Text("删除这个供应商")
                }
            }
            // 透明占位只提供滚动余量，末项可以滚过 Dock，后方仍由 Haze 采集页面内容。
            Spacer(Modifier.fillMaxWidth().height(84.dp))
            }
        }
    }

    authSession?.let { session ->
        if (manualLogin) {
            ManualCallbackDialog(
                value = manualCallback,
                onValueChange = { manualCallback = it },
                busy = loginBusy,
                errorMessage = loginError,
                onOpenBrowser = { openManualAuthorization(session) },
                onCopyUrl = { clipboard.setText(AnnotatedString(session.url)) },
                onCancel = { cancelLogin() },
                onSubmit = {
                    val result = AntigravityProvider.parseCallback(manualCallback)
                    val validationError = callbackValidationError(result, session.state)
                    if (validationError != null) loginError = validationError
                    else exchange(session, result.code)
                },
            )
        } else {
            AntigravityLoginDialog(
                session = session,
                onCancel = { cancelLogin() },
                onCode = { code -> exchange(session, code) },
                onError = { loginError = it },
                busy = loginBusy,
                errorMessage = loginError,
                onRetry = { loginError = null },
                sharedWebView = if (kind == ProviderKind.GEMINI) {
                    GeminiWebQuota.obtainWebView(context)
                } else null,
            )
        }
    }

    chatGptAuthSession?.let { session ->
        ChatgptLoginDialog(
            session = session,
            onCancel = { cancelLogin() },
            onCode = { code -> exchangeChatGpt(session, code) },
            onError = { loginError = it },
            busy = loginBusy,
            errorMessage = loginError,
            onRetry = { loginError = null },
        )
    }
}

@Composable
private fun ManualCallbackDialog(
    value: String,
    onValueChange: (String) -> Unit,
    busy: Boolean,
    errorMessage: String?,
    onOpenBrowser: () -> Unit,
    onCopyUrl: () -> Unit,
    onCancel: () -> Unit,
    onSubmit: () -> Unit,
) {
    BackHandler(onBack = onCancel)

    AlertDialog(
        onDismissRequest = onCancel,
        shape = UiShapes.Card,
        properties = DialogProperties(dismissOnBackPress = false),
        title = { Text("手动完成 Google 登录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "在浏览器完成授权后，地址会跳到 localhost。页面打不开是正常的，复制地址栏里的完整回调链接粘到下面。",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onOpenBrowser, shape = UiShapes.Control) {
                        Text("打开授权页", fontSize = 12.sp)
                    }
                    TextButton(onClick = onCopyUrl, shape = UiShapes.Control) {
                        Text("复制授权链接", fontSize = 12.sp)
                    }
                }
                OutlinedTextField(
                    value = value,
                    onValueChange = onValueChange,
                    shape = UiShapes.Panel,
                    label = { Text("完整回调链接") },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                errorMessage?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && value.isNotBlank(),
                onClick = onSubmit,
                shape = UiShapes.Control,
            ) {
                Text(if (busy) "正在登录…" else "完成登录")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, shape = UiShapes.Control) { Text("取消") }
        },
    )
}

@Composable
private fun <T> ChipRows(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    options.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { o ->
                FilterChip(
                    selected = o == selected,
                    onClick = { onSelect(o) },
                    shape = UiShapes.Control,
                    label = { Text(label(o), maxLines = 1, fontSize = 12.sp) },
                )
            }
        }
    }
}
