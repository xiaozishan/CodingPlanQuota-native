package io.paimon.quota

import android.os.Bundle
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Job
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import io.paimon.quota.data.Prefs
import io.paimon.quota.data.Provider
import io.paimon.quota.data.ProviderKind
import io.paimon.quota.data.QuotaApi
import io.paimon.quota.data.QuotaResult
import io.paimon.quota.data.provider.GeminiWebQuota
import io.paimon.quota.ui.AddProviderPage
import io.paimon.quota.ui.EditScreen
import io.paimon.quota.ui.HomeScreen
import io.paimon.quota.ui.QuotaBottomDock
import io.paimon.quota.ui.QuotaDestination
import io.paimon.quota.ui.QuotaSideDock
import io.paimon.quota.ui.QuotaTheme
import io.paimon.quota.ui.SettingsScreen
import io.paimon.quota.ui.ThemeMode
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val REFRESH_LOG_TAG = "QuotaRefresh"

private sealed interface Screen {
    data object Home : Screen
    data class Edit(
        val provider: Provider?,
        val initialKind: ProviderKind = ProviderKind.DEEPSEEK,
    ) : Screen
    data object Settings : Screen
    data object Add : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            // 两个系统栏都不加 scrim；图标仍按深浅色主题自动切换。
            statusBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
            navigationBarStyle = SystemBarStyle.auto(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
            ),
        )
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        super.onCreate(savedInstanceState)
        GeminiWebQuota.initialize(applicationContext)
        val prefs = Prefs(this)
        setContent { AppRoot(prefs) }
    }
}

@OptIn(androidx.activity.ExperimentalActivityApi::class)
@Composable
private fun AppRoot(prefs: Prefs) {
    var mode by rememberSaveable { mutableStateOf(ThemeMode.from(prefs.themeMode)) }
    var mergeAccounts by rememberSaveable { mutableStateOf(prefs.mergeAccounts) }
    var autoRefreshEnabled by rememberSaveable { mutableStateOf(prefs.autoRefreshEnabled) }
    var autoRefreshIntervalSeconds by rememberSaveable {
        mutableStateOf(prefs.autoRefreshIntervalSeconds)
    }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var providers by remember { mutableStateOf(prefs.loadProviders()) }
    // 首次组合同步读取本地成功结果；网络刷新只在界面渲染后进行。
    var results by remember { mutableStateOf(prefs.loadQuotaResults()) }
    var loading by remember { mutableStateOf(false) }
    var queryGeneration by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    // 加号展开 / 收缩：内容随圆同步渲染；退出时缩回加号圆钮位置，同时放出底层首页与 dock
    var addVisible by remember { mutableStateOf(false) }
    var addOrigin by remember { mutableStateOf(Offset.Unspecified) }
    var screenBeforeAdd by remember { mutableStateOf<Screen>(Screen.Home) }
    val addReveal = remember { Animatable(0f) }
    var addJob by remember { mutableStateOf<Job?>(null) }

    fun openAddPage() {
        addJob?.cancel()
        if (!addVisible) {
            screenBeforeAdd = if (screen is Screen.Settings) Screen.Settings else Screen.Home
        }
        screen = screenBeforeAdd
        addVisible = true
        addJob = scope.launch {
            addReveal.animateTo(
                1f,
                animationSpec = tween(durationMillis = 460, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            )
        }
    }

    fun closeAddPage() {
        if (!addVisible) return
        addJob?.cancel()
        screen = if (screenBeforeAdd is Screen.Settings) Screen.Settings else Screen.Home
        addJob = scope.launch {
            addReveal.animateTo(
                0f,
                animationSpec = tween(durationMillis = 380, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)),
            )
            addVisible = false
        }
    }

    // 加号展开成整页的选择器过渡：先铺满整屏，铺满后才渲染 AddProviderPage
    var addExpanding by remember { mutableStateOf(false) }
    var addOrigin by remember { mutableStateOf(Offset.Unspecified) }
    val addReveal = remember { Animatable(0f) }

    fun openAddPage() {
        if (addExpanding) return
        addExpanding = true
        scope.launch {
            addReveal.snapTo(0f)
            addReveal.animateTo(
                1f,
                animationSpec = tween(durationMillis = 460, easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)),
            )
            screen = Screen.Add
            addReveal.snapTo(0f)
            addExpanding = false
        }
    }

    // OAuth 刷新发生在 IO 线程；回到主线程只合并登录态，保留用户同时编辑的名称等字段。
    fun persistProviderAuth(updated: Provider) {
        scope.launch {
            providers = providers.map { old ->
                if (old.id != updated.id) old
                else old.copy(
                    token = updated.token,
                    extra = old.extra + updated.extra.filterKeys {
                        it == "accessToken" || it == "expiresAt" || it == "refresh_token" || it == "accountId"
                    },
                )
            }
            prefs.saveProviders(providers)
        }
    }

    suspend fun fetchQuota(p: Provider): QuotaResult =
        QuotaApi.fetch(p) { updated -> persistProviderAuth(updated) }

    fun refreshAll() {
        if (loading) return
        val requestedProviders = providers
        if (requestedProviders.isEmpty()) return
        loading = true
        scope.launch {
            val refreshStartedAt = SystemClock.elapsedRealtime()
            Log.d(REFRESH_LOG_TAG, "begin count=${requestedProviders.size}")
            try {
                coroutineScope {
                    requestedProviders.map { p ->
                        async {
                            val startedAt = SystemClock.elapsedRealtime()
                            Log.d(
                                REFRESH_LOG_TAG,
                                "start id=${p.id} afterMs=${startedAt - refreshStartedAt}",
                            )
                            val result = fetchQuota(p)
                            // 每家完成立即合并，卡片无需等待最慢的一家。
                            results = results + (p.id to result)
                            if (result.ok) prefs.saveQuotaResults(results)
                            Log.d(
                                REFRESH_LOG_TAG,
                                "done id=${p.id} ok=${result.ok} totalMs=${SystemClock.elapsedRealtime() - startedAt}",
                            )
                            p.id to result
                        }
                    }.awaitAll()
                }
            } finally {
                loading = false
                Log.d(
                    REFRESH_LOG_TAG,
                    "end totalMs=${SystemClock.elapsedRealtime() - refreshStartedAt}",
                )
            }
        }
    }

    // 每次进入前台立即查询，并仅在前台按设定间隔轮询。
    // 离开前台会自动取消协程，不在后台耗电。
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsState()
    val isForeground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(isForeground, autoRefreshEnabled, autoRefreshIntervalSeconds) {
        if (isForeground && autoRefreshEnabled) {
            refreshAll()
            while (true) {
                delay(autoRefreshIntervalSeconds * 1_000L)
                refreshAll()
            }
        }
    }

    // 自动刷新开启时，首次查询由前台效果负责；关闭时仍保留启动查询。
    // 用户保存/删除后开启新一轮查询；OAuth 回写登录态本身不重复刷新。
    LaunchedEffect(queryGeneration) {
        if (providers.isNotEmpty() && (queryGeneration > 0 || !autoRefreshEnabled)) {
            refreshAll()
        }
    }

    QuotaTheme(mode) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val bgColor = MaterialTheme.colorScheme.background
                val liquidBackdrop = rememberLayerBackdrop {
                    drawRect(bgColor)
                    drawContent()
                }
                val sideDock = maxWidth >= 600.dp
                val selectedDestination = if (screen == Screen.Settings) {
                    QuotaDestination.SETTINGS
                } else {
                    QuotaDestination.HOME
                }
                val onDestinationSelect: (QuotaDestination) -> Unit = { destination ->
                    screen = when (destination) {
                        QuotaDestination.HOME -> Screen.Home
                        QuotaDestination.SETTINGS -> Screen.Settings
                    }
                }

                // 预测性返回：侧滑拖动时圆跟着手指收缩，松手确认缩回加号，反悔取消恢复铺满
                androidx.activity.compose.PredictiveBackHandler(enabled = addVisible) { events ->
                    val cancelled = try {
                        events.collect { ev ->
                            addJob?.cancel()
                            val mapped = (1f - ev.progress.coerceIn(0f, 1f) * 1.35f).coerceIn(0f, 1f)
                            addReveal.snapTo(mapped)
                        }
                        false
                    } catch (c: kotlinx.coroutines.CancellationException) {
                        true
                    }
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                        if (cancelled) {
                            if (addVisible) {
                                addReveal.animateTo(
                                    1f,
                                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing()),
                                )
                            }
                        } else {
                            closeAddPage()
                        }
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = bgColor,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (!sideDock) {
                            QuotaBottomDock(
                                backdrop = liquidBackdrop,
                                selected = selectedDestination,
                                onSelect = onDestinationSelect,
                                onAdd = { openAddPage() },
                                onAddOrigin = { addOrigin = it },
                            )
                        }
                    },
                ) { _ ->
                    Row(Modifier.fillMaxSize()) {
                        if (sideDock) {
                            QuotaSideDock(
                                backdrop = liquidBackdrop,
                                selected = selectedDestination,
                                onSelect = onDestinationSelect,
                                onAdd = { openAddPage() },
                            )
                        }

                        Box(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .layerBackdrop(liquidBackdrop),
                        ) {
                            when (val s = screen) {
                                Screen.Home -> HomeScreen(
                                    providers = providers,
                                    results = results,
                                    loading = loading,
                                    onRefresh = { refreshAll() },
                                    onEdit = { screen = Screen.Edit(it) },
                                    onDelete = { removed ->
                                        val removedIds = removed.mapTo(mutableSetOf()) { it.id }
                                        providers = providers.filterNot { it.id in removedIds }
                                        results = results.filterKeys { it !in removedIds }
                                        prefs.saveProviders(providers)
                                        prefs.saveQuotaResults(results)
                                        queryGeneration++
                                    },
                                    mergeAccounts = mergeAccounts,
                                )

                                is Screen.Edit -> EditScreen(
                                    existing = s.provider,
                                    initialKind = s.initialKind,
                                    onBack = { screen = Screen.Home },
                                    onSave = { p ->
                                        providers = if (s.provider == null) providers + p
                                        else providers.map { if (it.id == p.id) p else it }
                                        prefs.saveProviders(providers)
                                        queryGeneration++
                                        screen = Screen.Home
                                    },
                                    onDelete = if (s.provider == null) null else { p ->
                                        providers = providers.filterNot { it.id == p.id }
                                        prefs.saveProviders(providers)
                                        queryGeneration++
                                        screen = Screen.Home
                                    },
                                )

                                Screen.Add -> AddProviderPage(
                                    onDismiss = { closeAddPage() },
                                    onSelect = { kind -> screen = Screen.Edit(null, kind) },
                                    handleBackInternally = false,
                                )

                                Screen.Settings -> SettingsScreen(
                                    mode = mode,
                                    onModeChange = { m ->
                                        mode = m
                                        prefs.themeMode = m.key
                                    },
                                    mergeAccounts = mergeAccounts,
                                    onMergeAccountsChange = { enabled ->
                                        mergeAccounts = enabled
                                        prefs.mergeAccounts = enabled
                                    },
                                    autoRefreshEnabled = autoRefreshEnabled,
                                    onAutoRefreshEnabledChange = { enabled ->
                                        autoRefreshEnabled = enabled
                                        prefs.autoRefreshEnabled = enabled
                                    },
                                    autoRefreshIntervalSeconds = autoRefreshIntervalSeconds,
                                    onAutoRefreshIntervalChange = { seconds ->
                                        autoRefreshIntervalSeconds = seconds
                                        prefs.autoRefreshIntervalSeconds = seconds
                                    },
                                    onBack = { screen = Screen.Home },
                                    onBackupRestored = {
                                        providers = prefs.loadProviders()
                                        results = prefs.loadQuotaResults()
                                        mode = ThemeMode.from(prefs.themeMode)
                                        mergeAccounts = prefs.mergeAccounts
                                        autoRefreshEnabled = prefs.autoRefreshEnabled
                                        autoRefreshIntervalSeconds = prefs.autoRefreshIntervalSeconds
                                        queryGeneration++
                                    },
                                )
                            }
                        }
                    }
                }

                // 加号圆形扩散层：供应商选择器在圆内同步渲染；铺满后盖住 dock；退出时圆缩回加号位置露出首页与 dock
                if (addVisible) {
                    val density = LocalDensity.current
                    val maxWPx = constraints.maxWidth.toFloat()
                    val maxHPx = constraints.maxHeight.toFloat()
                    val startC = if (addOrigin != Offset.Unspecified) {
                        addOrigin
                    } else {
                        Offset(
                            maxWPx - with(density) { 45.dp.toPx() },
                            maxHPx - with(density) { 72.dp.toPx() },
                        )
                    }
                    val targetR = listOf(
                        Offset.Zero,
                        Offset(maxWPx, 0f),
                        Offset(0f, maxHPx),
                        Offset(maxWPx, maxHPx),
                    ).maxOf { (it - startC).getDistance() }
                    val startRPx = with(density) { 29.dp.toPx() }
                    val p = addReveal.value.coerceIn(0f, 1f)
                    val r = (startRPx + (targetR - startRPx) * p).coerceAtLeast(1f)

                    Box(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .drawWithContent {
                                    if (p >= 0.999f) {
                                        drawContent()
                                    } else {
                                        val cp = Path().apply {
                                            addCircle(startC.x, startC.y, r, Path.Direction.Clockwise)
                                        }
                                        clipPath(cp) {
                                            this@drawWithContent.drawContent()
                                        }
                                    }
                                },
                        ) {
                            AddProviderPage(
                                onDismiss = { closeAddPage() },
                                onSelect = { kind ->
                                    addJob?.cancel()
                                    addVisible = false
                                    scope.launch { addReveal.snapTo(0f) }
                                    screen = Screen.Edit(null, kind)
                                },
                                handleBackInternally = false,
                            )
                        }
                        if (p < 0.995f) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                drawCircle(
                                    color = Color.White.copy(alpha = 0.8f * (1f - p)),
                                    radius = r,
                                    center = startC,
                                    style = Stroke(width = with(density) { 2.dp.toPx() }),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
