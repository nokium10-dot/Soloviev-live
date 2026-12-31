package tv.soloviev.live

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex

private const val RUTUBE_EMBED_URL = "https://rutube.ru/play/embed/c9b87c0b00cfff9b37f95b9c8e4eed42?autoplay=true&autostartmute=false&skinColor=b8a7ff&q=360"
private const val RUTUBE_WATCH_URL = "https://rutube.ru/live/video/c9b87c0b00cfff9b37f95b9c8e4eed42/"
private const val VK_ARCHIVE_URL = "https://live.vkvideo.ru/solovievlive/records"
private const val DESKTOP_USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private val Bg = Color(0xFF10101B)
private val SurfaceGlass = Color(0xFF1B1B2A)
private val Violet = Color(0xFFB8A7FF)
private val Mint = Color(0xFF8FE5D5)
private val Pink = Color(0xFFFFB5D2)
private val Muted = Color(0xFFAAA9BE)
private val MainText = Color(0xFFF7F3FF)

private enum class AppTab { LIVE, ARCHIVE, SETTINGS }
private enum class BrowserState { LOADING, READY, ERROR }

class MainActivity : ComponentActivity() {
    private var activeWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = AndroidColor.BLACK
        window.navigationBarColor = AndroidColor.BLACK
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            android.view.View.SYSTEM_UI_FLAG_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        setContent {
            SolovievTheme {
                PlayerApp(
                    onWebViewCreated = { activeWebView = it },
                    onRutubeCommand = { type, seconds ->
                        val data = if (type == "player:relativelySeek") "{\"time\":$seconds}" else "{}"
                        activeWebView?.evaluateJavascript("window.rutubeCommand && window.rutubeCommand('$type',$data);", null)
                    },
                    onKeepScreenOnChanged = { enabled ->
                        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    },
                    onOpenExternal = { url ->
                        runCatching {
                            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }.onFailure {
                            Toast.makeText(this, "Не удалось открыть ссылку", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }

    override fun onPause() {
        activeWebView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        activeWebView?.onResume()
    }

    override fun onDestroy() {
        activeWebView?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
        activeWebView = null
        super.onDestroy()
    }
}

@Composable
private fun SolovievTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Violet,
            onPrimary = Bg,
            secondary = Mint,
            onSecondary = Bg,
            tertiary = Pink,
            background = Bg,
            onBackground = MainText,
            surface = SurfaceGlass,
            onSurface = MainText,
            surfaceVariant = Color(0xFF28283D),
            onSurfaceVariant = Muted,
            outline = Color(0xFF5C5878)
        ),
        content = content
    )
}

@Composable
private fun PlayerApp(
    onWebViewCreated: (WebView) -> Unit,
    onRutubeCommand: (String, Int) -> Unit,
    onKeepScreenOnChanged: (Boolean) -> Unit,
    onOpenExternal: (String) -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("soloviev_ui", 0) }
    var tab by rememberSaveable { mutableStateOf(AppTab.LIVE) }
    var titleVisible by remember { mutableStateOf(prefs.getBoolean("title_visible", true)) }
    var keepScreenOn by remember { mutableStateOf(prefs.getBoolean("keep_screen_on", true)) }
    var reloadToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(keepScreenOn) {
        prefs.edit().putBoolean("keep_screen_on", keepScreenOn).apply()
        onKeepScreenOnChanged(keepScreenOn)
    }
    LaunchedEffect(titleVisible) {
        prefs.edit().putBoolean("title_visible", titleVisible).apply()
    }

    BackHandler(enabled = tab != AppTab.LIVE) { tab = AppTab.LIVE }

    Box(Modifier.fillMaxSize().background(Bg)) {
        if (tab == AppTab.LIVE) {
            LiveScreen(
                reloadToken = reloadToken,
                onReload = { reloadToken++ },
                onTabSelected = { tab = it },
                onWebViewCreated = onWebViewCreated,
                onRutubeCommand = onRutubeCommand
            )
        } else {
            Column(
                Modifier.fillMaxSize().systemBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)
            ) {
                TopBar()
                AnimatedContent(
                    targetState = tab,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        (fadeIn(tween(230)) + slideInHorizontally { it / 22 }) togetherWith
                            (fadeOut(tween(160)) + slideOutHorizontally { -it / 24 })
                    },
                    label = "mainTab"
                ) { selected ->
                    when (selected) {
                        AppTab.LIVE -> Unit
                        AppTab.ARCHIVE -> ArchiveScreen(
                            reloadToken = reloadToken,
                            onReload = { reloadToken++ },
                            onWebViewCreated = onWebViewCreated,
                            onOpenExternal = onOpenExternal
                        )
                        AppTab.SETTINGS -> SettingsScreen(
                            titleVisible = titleVisible,
                            onTitleVisibleChange = { titleVisible = it },
                            keepScreenOn = keepScreenOn,
                            onKeepScreenOnChange = { keepScreenOn = it },
                            onArchive = { tab = AppTab.ARCHIVE },
                            onOpenExternal = onOpenExternal
                        )
                    }
                }
                Spacer(Modifier.height(9.dp))
                LiquidNavigationBar(selected = tab, onSelected = { tab = it })
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
private fun TopBar() {
    Row(
        Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.19f), Violet.copy(alpha = 0.18f), Mint.copy(alpha = 0.11f))
                    )
                )
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.35f), Violet.copy(alpha = 0.26f), Mint.copy(alpha = 0.2f))),
                    RoundedCornerShape(17.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.LiveTv, contentDescription = null, tint = Violet, modifier = Modifier.size(25.dp))
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("СОЛОВЬЁВ", color = MainText, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.1.sp)
                Text(" LIVE", color = Mint, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
            }
            Text("Прямой эфир телеканала", color = Muted, fontSize = 11.sp)
        }
        Row(
            Modifier
                .clip(CircleShape)
                .background(Color(0xFF4A1E33).copy(alpha = 0.74f))
                .border(1.dp, Pink.copy(alpha = 0.22f), CircleShape)
                .padding(horizontal = 11.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(Pink))
            Text("  LIVE", color = Pink, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
    }
}

@Composable
private fun LiveScreen(
    reloadToken: Int,
    onReload: () -> Unit,
    onTabSelected: (AppTab) -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    onRutubeCommand: (String, Int) -> Unit
) {
    var controlsVisible by rememberSaveable { mutableStateOf(false) }
    var controlsTimer by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(true) }
    var embedReady by remember { mutableStateOf(false) }
    var useWatchPageFallback by remember { mutableStateOf(false) }

    LaunchedEffect(reloadToken) {
        embedReady = false
        useWatchPageFallback = false
        controlsVisible = false
    }
    LaunchedEffect(reloadToken, embedReady, useWatchPageFallback) {
        if (!embedReady && !useWatchPageFallback) {
            kotlinx.coroutines.delay(16000)
            if (!embedReady) useWatchPageFallback = true
        }
    }
    LaunchedEffect(controlsVisible, controlsTimer) {
        if (controlsVisible) {
            kotlinx.coroutines.delay(4200)
            controlsVisible = false
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        PlayerCard(
            url = if (useWatchPageFallback) RUTUBE_WATCH_URL else RUTUBE_EMBED_URL,
            reloadToken = reloadToken,
            onWebViewCreated = onWebViewCreated,
            onPlayerTouch = {
                controlsVisible = true
                controlsTimer++
            },
            modifier = Modifier.fillMaxSize(),
            isRutubeEmbed = !useWatchPageFallback,
            isRutubeWatchPage = useWatchPageFallback,
            embedReady = embedReady,
            onRutubeReady = { embedReady = true }
        )

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(260)),
            modifier = Modifier.fillMaxSize().zIndex(2f)
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().height(116.dp).align(Alignment.TopCenter)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.78f), Color.Black.copy(alpha = 0.22f), Color.Transparent)))
                )
                Box(
                    Modifier.fillMaxWidth().height(145.dp).align(Alignment.BottomCenter)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.30f), Color.Black.copy(alpha = 0.82f))))
                )
                Row(
                    Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = 24.dp, vertical = 17.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("СОЛОВЬЁВ LIVE", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, letterSpacing = 1.25.sp)
                        Text("КРУГЛОСУТОЧНЫЙ ЭФИР", color = Color.White.copy(alpha = 0.66f), fontSize = 9.sp, letterSpacing = 1.8.sp)
                    }
                    IconOnlyControl(
                        icon = Icons.Default.Refresh,
                        description = "Переподключить эфир",
                        accent = Violet,
                        compact = true,
                        onClick = {
                            embedReady = false
                            useWatchPageFallback = false
                            onReload()
                            controlsTimer++
                        }
                    )
                    Spacer(Modifier.size(12.dp))
                    IconOnlyControl(
                        icon = Icons.Default.Archive,
                        description = "Архив трансляций",
                        accent = Mint,
                        compact = true,
                        onClick = { onTabSelected(AppTab.ARCHIVE) }
                    )
                    Spacer(Modifier.size(12.dp))
                    IconOnlyControl(
                        icon = Icons.Default.Settings,
                        description = "Настройки",
                        accent = Pink,
                        compact = true,
                        onClick = { onTabSelected(AppTab.SETTINGS) }
                    )
                }

                Row(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconOnlyControl(
                        icon = Icons.Default.Replay10,
                        description = "Назад на 10 секунд",
                        accent = Color.White,
                        onClick = {
                            onRutubeCommand("player:relativelySeek", -10)
                            controlsTimer++
                        }
                    )
                    Spacer(Modifier.size(28.dp))
                    IconOnlyControl(
                        icon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        description = if (playing) "Пауза" else "Продолжить",
                        accent = Violet,
                        prominent = true,
                        onClick = {
                            if (playing) onRutubeCommand("player:pause", 0)
                            else onRutubeCommand("player:play", 0)
                            playing = !playing
                            controlsTimer++
                        }
                    )
                    Spacer(Modifier.size(28.dp))
                    IconOnlyControl(
                        icon = Icons.Default.Forward10,
                        description = "Вперёд на 10 секунд",
                        accent = Color.White,
                        onClick = {
                            onRutubeCommand("player:relativelySeek", 10)
                            controlsTimer++
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerCard(
    url: String,
    reloadToken: Int,
    onWebViewCreated: (WebView) -> Unit,
    onPlayerTouch: () -> Unit = {},
    modifier: Modifier = Modifier,
    isRutubeEmbed: Boolean = true,
    isRutubeWatchPage: Boolean = false,
    embedReady: Boolean = false,
    onRutubeReady: () -> Unit = {}
) {
    var pageState by remember(url, reloadToken) { mutableStateOf(BrowserState.LOADING) }
    val waitingForEmbed = isRutubeEmbed && !embedReady
    Box(modifier.background(Color.Black)) {
        BrowserSurface(
            url = url,
            reloadToken = reloadToken,
            modifier = Modifier.fillMaxSize(),
            onState = { pageState = it },
            onWebViewCreated = onWebViewCreated,
            onPlayerTouch = onPlayerTouch,
            isRutubeEmbed = isRutubeEmbed,
            isRutubeWatchPage = isRutubeWatchPage,
            onRutubeReady = onRutubeReady
        )
        if (pageState == BrowserState.LOADING || waitingForEmbed) {
            Box(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.42f)),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(color = Violet, strokeWidth = 2.5.dp, modifier = Modifier.size(34.dp))
                    Text("Подключаем эфир…", color = Color.White.copy(alpha = 0.82f), fontSize = 11.sp, letterSpacing = 0.5.sp)
                }
            }
        } else if (pageState == BrowserState.ERROR) {
            Box(
                Modifier.fillMaxSize().background(Color(0xEE10101B)).clickable(onClick = onPlayerTouch),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = Pink, modifier = Modifier.size(30.dp))
                    Text("Не удалось загрузить эфир", color = MainText, fontWeight = FontWeight.Bold)
                    Text("Коснись экрана для управления", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
private fun LiveInfoCard() {
    GlassPanel(Modifier.fillMaxWidth(), padding = 17.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(14.dp)).background(Mint.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Mint, modifier = Modifier.size(21.dp))
            }
            Column(Modifier.weight(1f).padding(start = 11.dp)) {
                Text("Сейчас в эфире", color = Muted, fontSize = 11.sp)
                Text("Соловьёв LIVE", color = MainText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            }
            Text("RUTUBE", color = Mint, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text(
            "Круглосуточная трансляция. Управление воспроизведением находится в самом видеоплеере.",
            color = Muted,
            fontSize = 12.sp,
            lineHeight = 17.sp
        )
    }
}

@Composable
private fun PlayerActions(
    onReload: () -> Unit,
    onArchive: () -> Unit,
    onOpenExternal: (String) -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        GlassActionButton(
            text = "Обновить эфир",
            icon = Icons.Default.Refresh,
            modifier = Modifier.weight(1f),
            accent = Violet,
            onClick = onReload
        )
        GlassActionButton(
            text = "Архив",
            icon = Icons.Default.Archive,
            modifier = Modifier.weight(0.76f),
            accent = Mint,
            onClick = onArchive
        )
    }
}

@Composable
private fun QualityHelpCard() {
    GlassPanel(Modifier.fillMaxWidth(), padding = 15.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Tune, contentDescription = null, tint = Violet, modifier = Modifier.size(19.dp))
            Text("Качество и перемотка", color = MainText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 9.dp))
        }
        Text(
            "Нажми на видео и открой настройки плеера. Там доступны качество, пауза и перемотка, когда их предоставляет трансляция.",
            color = Muted,
            fontSize = 11.sp,
            lineHeight = 16.sp,
            modifier = Modifier.padding(top = 7.dp)
        )
    }
}

@Composable
private fun ArchiveScreen(
    reloadToken: Int,
    onReload: () -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    onOpenExternal: (String) -> Unit
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("АРХИВ ЭФИРОВ", color = MainText, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
                Text("Записи программ и трансляций · СОЛОВЬЁВ LIVE", color = Muted, fontSize = 10.sp, letterSpacing = 0.3.sp)
            }
            GlassIconButton(
                icon = Icons.Default.Refresh,
                description = "Обновить архив",
                onClick = onReload
            )
            Spacer(Modifier.size(10.dp))
            GlassIconButton(
                icon = Icons.Default.OpenInNew,
                description = "Открыть архив в браузере",
                onClick = { onOpenExternal(VK_ARCHIVE_URL) }
            )
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(Color(0xFF0D0E17))
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.30f), Violet.copy(alpha = 0.22f), Mint.copy(alpha = 0.16f))),
                    RoundedCornerShape(24.dp)
                )
        ) {
            var pageState by remember(reloadToken) { mutableStateOf(BrowserState.LOADING) }
            BrowserSurface(
                url = VK_ARCHIVE_URL,
                reloadToken = reloadToken,
                modifier = Modifier.fillMaxSize(),
                onState = { pageState = it },
                onWebViewCreated = onWebViewCreated,
                desktopMode = true,
                archiveMode = true
            )
            if (pageState == BrowserState.LOADING) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(color = Violet, strokeWidth = 2.5.dp)
                        Text("Загружаем записи…", color = Muted, fontSize = 11.sp)
                    }
                }
            } else if (pageState == BrowserState.ERROR) {
                Column(
                    Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    Icon(Icons.Default.Info, null, tint = Pink, modifier = Modifier.size(30.dp))
                    Text("Архив временно недоступен", color = MainText, fontWeight = FontWeight.Bold)
                    Text("Проверь соединение и нажми обновить.", color = Muted, fontSize = 11.sp)
                    GlassActionButton(
                        text = "Открыть веб-архив",
                        icon = Icons.Default.OpenInNew,
                        accent = Mint,
                        onClick = { onOpenExternal(VK_ARCHIVE_URL) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(
    titleVisible: Boolean,
    onTitleVisibleChange: (Boolean) -> Unit,
    keepScreenOn: Boolean,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onArchive: () -> Unit,
    onOpenExternal: (String) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).widthIn(max = 850.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Column {
            Text("Настройки", color = MainText, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Text("Настрой внешний вид и поведение плеера", color = Muted, fontSize = 11.sp)
        }
        GlassPanel(Modifier.fillMaxWidth(), padding = 16.dp) {
            SettingToggle(
                title = "Название программы",
                subtitle = "Показывать верхнюю панель с названием канала",
                checked = titleVisible,
                onCheckedChange = onTitleVisibleChange
            )
            Spacer(Modifier.height(9.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.07f)))
            Spacer(Modifier.height(9.dp))
            SettingToggle(
                title = "Не выключать экран",
                subtitle = "Экран остаётся включённым во время просмотра",
                checked = keepScreenOn,
                onCheckedChange = onKeepScreenOnChange
            )
        }
        GlassPanel(Modifier.fillMaxWidth(), padding = 16.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Violet, modifier = Modifier.size(20.dp))
                Text("Управление видео", color = MainText, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 9.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Качество, пауза и перемотка доступны в меню самого RUTUBE-плеера. Для Android TV используй стрелки пульта и кнопку OK.",
                color = Muted,
                fontSize = 11.sp,
                lineHeight = 17.sp
            )
        }
        GlassActionButton(
            text = "Открыть прямой эфир в RUTUBE",
            icon = Icons.Default.OpenInNew,
            modifier = Modifier.fillMaxWidth(),
            accent = Mint,
            onClick = { onOpenExternal(RUTUBE_WATCH_URL) }
        )
        GlassActionButton(
            text = "Перейти к архиву",
            icon = Icons.Default.Archive,
            modifier = Modifier.fillMaxWidth(),
            accent = Violet,
            onClick = onArchive
        )
        Text("Soloviev Live TV · версия приложения 1.1.2", color = Muted.copy(alpha = 0.72f), fontSize = 10.sp, modifier = Modifier.padding(start = 3.dp, top = 2.dp))
    }
}

@Composable
private fun SettingToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = MainText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Muted, fontSize = 10.sp, lineHeight = 14.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private class RutubeJavascriptBridge(private val onReady: () -> Unit) {
    @JavascriptInterface
    fun onPlayerReady() {
        Handler(Looper.getMainLooper()).post { onReady() }
    }
}

@Composable
private fun BrowserSurface(
    url: String,
    reloadToken: Int,
    modifier: Modifier = Modifier,
    onState: (BrowserState) -> Unit,
    onWebViewCreated: (WebView) -> Unit,
    onPlayerTouch: () -> Unit = {},
    onRutubeReady: () -> Unit = {},
    isRutubeEmbed: Boolean = false,
    isRutubeWatchPage: Boolean = false,
    desktopMode: Boolean = false,
    archiveMode: Boolean = false
) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                setBackgroundColor(AndroidColor.BLACK)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.mediaPlaybackRequiresUserGesture = false
                settings.loadsImagesAutomatically = true
                settings.cacheMode = WebSettings.LOAD_DEFAULT
                settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                settings.javaScriptCanOpenWindowsAutomatically = false
                settings.setSupportMultipleWindows(false)
                settings.allowFileAccess = false
                settings.allowContentAccess = true
                settings.useWideViewPort = desktopMode
                settings.loadWithOverviewMode = desktopMode
                settings.builtInZoomControls = false
                settings.displayZoomControls = false
                if (desktopMode) settings.userAgentString = DESKTOP_USER_AGENT

                webChromeClient = WebChromeClient()
                setOnTouchListener { _, event ->
                    if (event.action == android.view.MotionEvent.ACTION_UP) onPlayerTouch()
                    false
                }
                if (isRutubeEmbed) {
                    addJavascriptInterface(RutubeJavascriptBridge(onRutubeReady), "NativeRutube")
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val scheme = request?.url?.scheme?.lowercase().orEmpty()
                        return scheme != "http" && scheme != "https"
                    }

                    override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: android.graphics.Bitmap?) {
                        onState(BrowserState.LOADING)
                    }

                    override fun onPageFinished(view: WebView?, pageUrl: String?) {
                        onState(BrowserState.READY)
                        if (archiveMode) view?.evaluateJavascript(archivePagePatchScript(), null)
                        if (isRutubeWatchPage) view?.evaluateJavascript(rutubeWatchPageFullscreenScript(), null)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: android.webkit.WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) onState(BrowserState.ERROR)
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: android.webkit.WebResourceResponse?
                    ) {
                        if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 200) >= 400) {
                            onState(BrowserState.ERROR)
                        }
                    }
                }
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                tag = url + "|" + reloadToken
                onWebViewCreated(this)
                if (isRutubeEmbed) {
                    loadDataWithBaseURL("https://rutube.ru/", rutubeEmbedHtml(), "text/html", "UTF-8", null)
                } else {
                    loadUrl(url)
                }
            }
        },
        update = { view ->
            val requestTag = url + "|" + reloadToken
            if (view.tag != requestTag) {
                view.tag = requestTag
                onState(BrowserState.LOADING)
                if (isRutubeEmbed) {
                    view.loadDataWithBaseURL("https://rutube.ru/", rutubeEmbedHtml(), "text/html", "UTF-8", null)
                } else {
                    view.loadUrl(url)
                }
            }
        }
    )
}

@Composable
private fun PlaybackControls(onCommand: (String, Int) -> Unit) {
    var playing by remember { mutableStateOf(true) }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconOnlyControl(
            icon = Icons.Default.Replay10,
            description = "Назад на 10 секунд",
            accent = Violet,
            onClick = { onCommand("player:relativelySeek", -10) }
        )
        Spacer(Modifier.size(13.dp))
        IconOnlyControl(
            icon = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
            description = if (playing) "Пауза" else "Продолжить",
            accent = Mint,
            prominent = true,
            onClick = {
                if (playing) onCommand("player:pause", 0) else onCommand("player:play", 0)
                playing = !playing
            }
        )
        Spacer(Modifier.size(13.dp))
        IconOnlyControl(
            icon = Icons.Default.Forward10,
            description = "Вперёд на 10 секунд",
            accent = Violet,
            onClick = { onCommand("player:relativelySeek", 10) }
        )
    }
}

@Composable
private fun IconOnlyControl(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    accent: Color,
    prominent: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit
) {
    val size = when {
        compact -> 42.dp
        prominent -> 62.dp
        else -> 52.dp
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (prominent) 0.27f else 0.17f),
                        accent.copy(alpha = if (prominent) 0.23f else 0.13f),
                        Color.White.copy(alpha = 0.07f)
                    )
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(listOf(Color.White.copy(alpha = 0.38f), accent.copy(alpha = 0.28f))),
                CircleShape
            )
            .clickable(onClick = onClick)
            .focusable(),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = description,
            tint = accent,
            modifier = Modifier.size(if (compact) 19.dp else if (prominent) 30.dp else 25.dp)
        )
    }
}

private fun rutubeEmbedHtml(): String = """
<!doctype html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<meta name="referrer" content="strict-origin-when-cross-origin">
<style>
html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden}
iframe{position:absolute;inset:0;width:100%;height:100%;border:0;background:#000}
</style>
</head>
<body>
<iframe id="rutube-frame"
 src="$RUTUBE_EMBED_URL"
 width="100%" height="100%"
 allow="autoplay; clipboard-write; encrypted-media; picture-in-picture; fullscreen"
 referrerpolicy="strict-origin-when-cross-origin"
 frameborder="0"
 allowfullscreen webkitallowfullscreen mozallowfullscreen></iframe>
<script>
(function(){
  var frame=document.getElementById('rutube-frame');
  var ready=false;
  var pending=[];
  function deliver(message){
    if(!frame || !frame.contentWindow) return;
    frame.contentWindow.postMessage(JSON.stringify(message),'*');
  }
  window.rutubeCommand=function(type,data){
    var message={type:type,data:data||{}};
    if(!ready){pending.push(message);return;}
    deliver(message);
  };
  window.addEventListener('message',function(event){
    if(event.source!==frame.contentWindow) return;
    var message=event.data;
    if(typeof message==='string'){
      try{message=JSON.parse(message);}catch(e){return;}
    }
    if(!message || !message.type) return;
    if(message.type==='player:ready'){
      ready=true;
      try{window.NativeRutube.onPlayerReady();}catch(e){}
      deliver({type:'player:play',data:{}});
      while(pending.length) deliver(pending.shift());
    }
  });
})();
</script>
</body>
</html>
""".trimIndent()

private fun rutubeWatchPageFullscreenScript(): String = """
(function(){
  function findPlayer(){
    return document.querySelector('iframe[src*="/play/embed/"]') ||
           document.querySelector('video') ||
           document.querySelector('[class*="player-container"]');
  }
  window.rutubeCommand=function(type,data){
    data=data||{};
    var frame=document.querySelector('iframe[src*="/play/embed/"]');
    if(frame && frame.contentWindow){
      frame.contentWindow.postMessage(JSON.stringify({type:type,data:data}),'*');
      return;
    }
    var video=document.querySelector('video');
    if(!video) return;
    if(type==='player:pause') video.pause();
    else if(type==='player:play') video.play();
    else if(type==='player:relativelySeek'){
      video.currentTime=Math.max(0,video.currentTime+(Number(data.time)||0));
    }
  };
  function isolatePlayer(){
    var target=findPlayer();
    if(!target) return;
    var node=target;
    for(var i=0;i<7 && node && node.parentElement;i++){
      var parent=node.parentElement;
      Array.from(parent.children).forEach(function(sibling){
        if(sibling!==node) sibling.style.setProperty('display','none','important');
      });
      node.style.setProperty('display','block','important');
      node.style.setProperty('width','100vw','important');
      node.style.setProperty('height','100vh','important');
      node.style.setProperty('max-width','none','important');
      node.style.setProperty('max-height','none','important');
      node.style.setProperty('margin','0','important');
      node.style.setProperty('padding','0','important');
      node=parent;
    }
    document.documentElement.style.cssText='width:100%;height:100%;margin:0;overflow:hidden;background:#000';
    document.body.style.cssText='width:100%;height:100%;margin:0;overflow:hidden;background:#000';
  }
  isolatePlayer();
  new MutationObserver(isolatePlayer).observe(document.documentElement,{childList:true,subtree:true});
  setTimeout(isolatePlayer,1200);
  setTimeout(isolatePlayer,3500);
})();
""".trimIndent()

private fun archivePagePatchScript(): String = """
(function(){
  var blocked = /скачать\s+(vk\s*)?видео|установить\s+приложение|открыть\s+в\s+приложении|download\s+(the\s+)?app/i;
  function clean(){
    document.querySelectorAll('a,button,[role="button"],[role="dialog"]').forEach(function(el){
      var text=(el.innerText||el.getAttribute('aria-label')||'').trim();
      if(text && blocked.test(text)){
        var node=el;
        for(var i=0;i<3 && node.parentElement && node.parentElement!==document.body;i++){
          var pos=getComputedStyle(node).position;
          var z=parseInt(getComputedStyle(node).zIndex||'0',10);
          if(pos==='fixed' || z>20) break;
          node=node.parentElement;
        }
        node.style.setProperty('display','none','important');
      }
    });
    document.querySelectorAll('a[href^="vk://"],a[href^="intent://"],a[href^="market://"],a[href^="android-app://"]').forEach(function(el){
      el.removeAttribute('href');
    });
    document.documentElement.style.setProperty('background','#0d0e17');
  }
  clean();
  new MutationObserver(clean).observe(document.documentElement,{childList:true,subtree:true});
  setTimeout(clean,1000);
  setTimeout(clean,3000);
})();
""".trimIndent()



@Composable
private fun LiquidNavigationBar(
    selected: AppTab,
    onSelected: (AppTab) -> Unit
) {
    GlassPanel(
        modifier = Modifier.fillMaxWidth(),
        padding = 5.dp,
        shape = RoundedCornerShape(25.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(61.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            NavItem(
                modifier = Modifier.weight(1f),
                label = "Эфир",
                icon = Icons.Default.LiveTv,
                selected = selected == AppTab.LIVE,
                accent = Violet,
                onClick = { onSelected(AppTab.LIVE) }
            )
            NavItem(
                modifier = Modifier.weight(1f),
                label = "Архив",
                icon = Icons.Default.Archive,
                selected = selected == AppTab.ARCHIVE,
                accent = Mint,
                onClick = { onSelected(AppTab.ARCHIVE) }
            )
            NavItem(
                modifier = Modifier.weight(1f),
                label = "Настройки",
                icon = Icons.Default.Settings,
                selected = selected == AppTab.SETTINGS,
                accent = Pink,
                onClick = { onSelected(AppTab.SETTINGS) }
            )
        }
    }
}

@Composable
private fun NavItem(
    modifier: Modifier,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val emphasis by animateFloatAsState(
        targetValue = if (selected) 1f else 0.73f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "navigationEmphasis"
    )
    Column(
        modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(19.dp))
            .background(
                if (selected) Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.17f), accent.copy(alpha = 0.16f), Color.White.copy(alpha = 0.06f))
                ) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .border(
                if (selected) 1.dp else 0.dp,
                if (selected) Brush.linearGradient(listOf(Color.White.copy(alpha = 0.27f), accent.copy(alpha = 0.23f))) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)),
                RoundedCornerShape(19.dp)
            )
            .clickable(onClick = onClick)
            .focusable()
            .graphicsLayer { alpha = emphasis },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) accent else Muted, modifier = Modifier.size(20.dp))
        Text(label, color = if (selected) MainText else Muted, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
private fun GlassActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = Violet,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    Row(
        modifier
            .clip(RoundedCornerShape(19.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = if (focused) 0.21f else 0.13f),
                        accent.copy(alpha = if (focused) 0.18f else 0.10f),
                        Color.White.copy(alpha = 0.055f)
                    )
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(listOf(Color.White.copy(alpha = if (focused) 0.4f else 0.22f), accent.copy(alpha = 0.24f))),
                RoundedCornerShape(19.dp)
            )
            .clickable(onClick = onClick)
            .onPreviewKeyEvent { false }
            .focusable()
            .padding(horizontal = 12.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
        Text(text, color = MainText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 7.dp))
    }
}

@Composable
private fun GlassIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(42.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.14f), Violet.copy(alpha = 0.12f))))
            .border(1.dp, Color.White.copy(alpha = 0.17f), RoundedCornerShape(15.dp))
            .clickable(onClick = onClick)
            .focusable(),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = MainText, modifier = Modifier.size(19.dp))
    }
}

@Composable
private fun GlassPanel(
    modifier: Modifier = Modifier,
    padding: androidx.compose.ui.unit.Dp = 16.dp,
    shape: RoundedCornerShape = RoundedCornerShape(27.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.105f),
                        Color(0xFF1D2031).copy(alpha = 0.88f),
                        Color(0xFF242A3B).copy(alpha = 0.82f)
                    )
                )
            )
            .border(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.30f),
                        Violet.copy(alpha = 0.20f),
                        Mint.copy(alpha = 0.15f)
                    )
                ),
                shape
            )
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(7.dp),
        content = content
    )
}
