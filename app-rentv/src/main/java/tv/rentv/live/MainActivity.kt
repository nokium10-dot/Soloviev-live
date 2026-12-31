@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package tv.rentv.live

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlin.math.abs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

private const val REN_EMBED_URL = "https://rutube.ru/play/embed/54395b96ad1a7b49966f46a6eee370a4?autostartmute=false&autoplay=true&skinColor=ff5a00&q=auto"

class MainActivity : ComponentActivity() {
    private var pageWebView: WebView? = null
    private var remoteKeyHandler: ((Int) -> Boolean)? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (remoteKeyHandler?.invoke(event.keyCode) == true) return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()

        setContent {
            MaterialTheme {
                RenTvScreen(
                    onWebViewCreated = { pageWebView = it },
                    onRemoteKeyHandler = { remoteKeyHandler = it }
                )
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    override fun onPause() {
        pageWebView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        pageWebView?.onResume()
    }

    override fun onDestroy() {
        pageWebView?.apply {
            stopLoading()
            loadUrl("about:blank")
            removeAllViews()
            destroy()
        }
        pageWebView = null
        super.onDestroy()
    }
}

@Composable
private fun RenTvScreen(
    onWebViewCreated: (WebView?) -> Unit,
    onRemoteKeyHandler: (((Int) -> Boolean)?) -> Unit
) {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var controlsVisible by remember { mutableStateOf(false) }
    var selectedControl by remember { mutableStateOf("pause") }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    val qualityOptions = listOf("Авто" to "auto", "1080p" to "1080", "720p" to "720", "480p" to "480", "360p" to "360")
    var qualityIndex by remember { mutableStateOf(0) }
    var selectedQuality by remember { mutableStateOf("Авто") }
    var interactionToken by remember { mutableStateOf(0) }
    var isPaused by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var pageError by remember { mutableStateOf(false) }

    fun revealControls() {
        controlsVisible = true
        interactionToken++
    }

    fun runPageCommand(playing: Boolean) {
        isPaused = !playing
        val command = if (playing) "player:play" else "player:pause"
        val script = """
            (function() {
                if (typeof window.renPlayerCommand === 'function') {
                    window.renPlayerCommand('$command', {});
                    if ('$command' === 'player:play') {
                        window.renPlayerCommand('player:unMute', {});
                        window.renPlayerCommand('player:setVolume', {volume: 1});
                    }
                    return;
                }
                var frame = document.getElementById('renRutubePlayer');
                if (frame && frame.contentWindow) {
                    frame.contentWindow.postMessage(
                        JSON.stringify({type:'$command', data:{}}), '*'
                    );
                }
            })();
        """.trimIndent()
        webView?.evaluateJavascript(script, null)
        revealControls()
    }

    fun openOfficialQualityMenu() {
        qualityIndex = qualityOptions.indexOfFirst { it.first == selectedQuality }.coerceAtLeast(0)
        qualityMenuExpanded = true
        revealControls()
    }

    fun applySelectedQuality() {
        val selected = qualityOptions[qualityIndex]
        selectedQuality = selected.first
        val safeQuality = selected.second
        webView?.evaluateJavascript(
            "window.setRenQuality && window.setRenQuality('$safeQuality');",
            null
        )
        qualityMenuExpanded = false
        revealControls()
    }

    fun handleRemoteKey(keyCode: Int): Boolean {
        if (qualityMenuExpanded) {
            return when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> {
                    qualityIndex = (qualityIndex - 1 + qualityOptions.size) % qualityOptions.size
                    revealControls()
                    true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    qualityIndex = (qualityIndex + 1) % qualityOptions.size
                    revealControls()
                    true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BUTTON_A,
                KeyEvent.KEYCODE_BUTTON_SELECT -> {
                    applySelectedQuality()
                    true
                }
                KeyEvent.KEYCODE_BACK,
                KeyEvent.KEYCODE_ESCAPE -> {
                    qualityMenuExpanded = false
                    revealControls()
                    true
                }
                else -> false
            }
        }

        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                selectedControl = "quality"
                revealControls()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                selectedControl = "pause"
                revealControls()
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (selectedControl == "quality") {
                    openOfficialQualityMenu()
                } else {
                    runPageCommand(isPaused)
                }
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_SPACE -> {
                runPageCommand(isPaused)
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                runPageCommand(true)
                true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                runPageCommand(false)
                true
            }
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS -> {
                selectedControl = "quality"
                revealControls()
                openOfficialQualityMenu()
                true
            }
            KeyEvent.KEYCODE_BACK -> false
            else -> false
        }
    }

    val latestRemoteHandler = rememberUpdatedState<(Int) -> Boolean> { keyCode ->
        handleRemoteKey(keyCode)
    }

    DisposableEffect(Unit) {
        onRemoteKeyHandler { keyCode -> latestRemoteHandler.value(keyCode) }
        onDispose { onRemoteKeyHandler(null) }
    }

    LaunchedEffect(controlsVisible, interactionToken, qualityMenuExpanded) {
        if (controlsVisible && !qualityMenuExpanded) {
            delay(5_000)
            controlsVisible = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                WebView(viewContext).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.setSupportMultipleWindows(false)
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    isFocusable = true
                    isFocusableInTouchMode = true
                    overScrollMode = View.OVER_SCROLL_NEVER
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            isLoading = false
                            pageError = false
                            // Player API commands are queued by the page bridge until player:ready.
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: android.webkit.WebResourceError
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request.isForMainFrame) {
                                isLoading = false
                                pageError = true
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean {
                            val scheme = request.url.scheme
                            return scheme != "http" && scheme != "https"
                        }
                    }
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webView = this
                    onWebViewCreated(this)
                    val embedPage = """
                        <!doctype html>
                        <html>
                        <head>
                            <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
                            <style>
                                html, body {
                                    margin: 0; padding: 0; width: 100%; height: 100%;
                                    overflow: hidden; background: #000;
                                }
                                #renRutubePlayer {
                                    position: fixed; inset: 0; width: 100%; height: 100%;
                                    border: 0; background: #000;
                                }
                            </style>
                        </head>
                        <body>
                            <iframe
                                id="renRutubePlayer"
                                src="$REN_EMBED_URL"
                                title="Прямой эфир РЕН ТВ"
                                frameborder="0"
                                allow="autoplay; encrypted-media; clipboard-write; fullscreen; picture-in-picture"
                                allowfullscreen
                                webkitallowfullscreen
                                mozallowfullscreen>
                            </iframe>
                            <script>
                                (function() {
                                    var frame = document.getElementById('renRutubePlayer');
                                    var playerReady = false;
                                    var qualityListReady = false;
                                    var pendingCommands = [];
                                    var pendingQuality = null;

                                    function postToPlayer(type, data) {
                                        if (!frame || !frame.contentWindow) return;
                                        try {
                                            var message = {type: type};
                                            if (data && Object.keys(data).length > 0) message.data = data;
                                            frame.contentWindow.postMessage(JSON.stringify(message), '*');
                                        } catch (e) {}
                                    }

                                    function flushPendingCommands() {
                                        if (!playerReady) return;
                                        if (pendingCommands.length) {
                                            var queued = pendingCommands.splice(0);
                                            queued.forEach(function(command) {
                                                postToPlayer(command.type, command.data);
                                            });
                                        }
                                    }

                                    function applyPendingQuality() {
                                        if (!playerReady || !qualityListReady || pendingQuality === null) return;
                                        var quality = pendingQuality;
                                        pendingQuality = null;
                                        postToPlayer('player:changeQuality', {quality: quality});
                                    }

                                    window.renPlayerCommand = function(type, data) {
                                        var command = {type: type, data: data || {}};
                                        if (!playerReady) {
                                            pendingCommands.push(command);
                                            return;
                                        }
                                        postToPlayer(command.type, command.data);
                                    };

                                    // Change quality in the existing player session. Replacing frame.src
                                    // would restart the live stream and can trigger another preroll.
                                    window.setRenQuality = function(quality) {
                                        pendingQuality = quality || 'auto';
                                        applyPendingQuality();
                                    };

                                    window.addEventListener('message', function(event) {
                                        var message = event.data;
                                        try {
                                            if (typeof message === 'string') message = JSON.parse(message);
                                        } catch (e) {
                                            return;
                                        }
                                        if (!message || typeof message.type !== 'string') return;

                                        if (message.type === 'player:ready') {
                                            playerReady = true;
                                            qualityListReady = false;
                                            postToPlayer('player:play', {});
                                            postToPlayer('player:unMute', {});
                                            postToPlayer('player:setVolume', {volume: 1});
                                            window.setTimeout(function() {
                                                postToPlayer('player:unMute', {});
                                                postToPlayer('player:setVolume', {volume: 1});
                                            }, 350);
                                            flushPendingCommands();
                                        } else if (message.type === 'player:qualityList') {
                                            qualityListReady = true;
                                            applyPendingQuality();
                                        }
                                    });
                                })();
                            </script>
                        </body>
                        </html>
                    """.trimIndent()
                    loadDataWithBaseURL("https://rutube.ru/", embedPage, "text/html", "UTF-8", null)
                }
            },
            update = { view ->
                if (webView !== view) webView = view
            }
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var lastPosition = down.position
                        var totalX = 0f
                        var totalY = 0f
                        var released = false
                        while (!released) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change != null) {
                                val delta = change.position - lastPosition
                                totalX += delta.x
                                totalY += delta.y
                                lastPosition = change.position
                            }
                            released = event.changes.none { it.pressed }
                        }
                        val swipeLeft = totalX < -80.dp.toPx() && abs(totalX) > abs(totalY) * 1.25f
                        if (swipeLeft) {
                            controlsVisible = false
                            qualityMenuExpanded = false
                        } else {
                            revealControls()
                        }
                    }
                }
        )

        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xCC000000), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 26.dp, vertical = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFFF5A00))
                        )
                        Text(
                            text = "  РЕН ТВ LIVE",
                            color = Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.1.sp
                        )
                        Spacer(Modifier.weight(1f))
                        Box {
                            Surface(
                                modifier = Modifier.border(
                                    width = if (selectedControl == "quality") 2.5.dp else 1.dp,
                                    color = Color.White.copy(
                                        alpha = if (selectedControl == "quality") 0.95f else 0.16f
                                    ),
                                    shape = RoundedCornerShape(24.dp)
                                ),
                                onClick = {
                                    selectedControl = "quality"
                                    openOfficialQualityMenu()
                                },
                                color = Color(0xCC20242D),
                                shape = RoundedCornerShape(24.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Качество",
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = selectedQuality,
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = qualityMenuExpanded,
                                onDismissRequest = {
                                    qualityMenuExpanded = false
                                    revealControls()
                                }
                            ) {
                                qualityOptions.forEachIndexed { index, option ->
                                    DropdownMenuItem(
                                        modifier = Modifier.background(
                                            if (index == qualityIndex) Color(0x33FF5A00) else Color.Transparent,
                                            RoundedCornerShape(8.dp)
                                        ),
                                        text = {
                                            Text(
                                                text = option.first,
                                                fontWeight = if (index == qualityIndex) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            qualityIndex = index
                                            applySelectedQuality()
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(112.dp)
                        .border(
                            width = if (selectedControl == "pause") 3.dp else 1.dp,
                            color = Color.White.copy(
                                alpha = if (selectedControl == "pause") 0.96f else 0.20f
                            ),
                            shape = CircleShape
                        ),
                    shape = CircleShape,
                    color = Color(0x66434D5D),
                    onClick = {
                        selectedControl = "pause"
                        runPageCommand(isPaused)
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Воспроизвести" else "Пауза",
                            tint = Color.White,
                            modifier = Modifier.size(50.dp)
                        )
                    }
                }
            }
        }

        if (pageError) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(24.dp),
                color = Color(0xDD151515),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Не удалось открыть эфир РЕН ТВ", color = Color.White, fontWeight = FontWeight.Bold)
                    Text(
                        "Проверь подключение или доступность официального эфира в твоём регионе.",
                        color = Color.LightGray,
                        fontSize = 13.sp
                    )
                    Surface(
                        onClick = {
                            pageError = false
                            isLoading = true
                            webView?.reload()
                        },
                        color = Color(0xFFFF5A00),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            "Повторить",
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }

        if (isLoading) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xB8000000), RoundedCornerShape(18.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    color = Color(0xFFFF5A00),
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 3.dp
                )
                Text("Подключаем прямой эфир…", color = Color.White, fontSize = 14.sp)
            }
        }
    }
}
