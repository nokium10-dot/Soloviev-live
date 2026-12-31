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
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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

private const val REN_LIVE_URL = "https://ren.tv/live"
private const val REN_ORIGIN = "https://ren.tv"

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
    var qualityMode by remember { mutableStateOf(false) }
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
                var command = '$command';
                document.querySelectorAll('video').forEach(function(video) {
                    try {
                        if (command === 'player:pause') video.pause();
                        else {
                            var result = video.play();
                            if (result && result.catch) result.catch(function(){});
                        }
                    } catch (e) {}
                });
                var message = JSON.stringify({type: command, data: {}});
                document.querySelectorAll('iframe').forEach(function(frame) {
                    try { frame.contentWindow.postMessage(message, '*'); } catch (e) {}
                });
            })();
        """.trimIndent()
        webView?.evaluateJavascript(script, null)
        revealControls()
    }

    fun openOfficialQualityMenu() {
        val script = """
            (function() {
                var pattern = /(quality|settings|настрой|качеств)/i;
                var items = Array.from(document.querySelectorAll(
                    'button,[role="button"],[aria-label],[title]'
                ));
                var target = items.find(function(item) {
                    var value = (item.innerText || '') + ' ' +
                        (item.getAttribute('aria-label') || '') + ' ' +
                        (item.getAttribute('title') || '');
                    return pattern.test(value);
                });
                if (target) target.click();
                var message = JSON.stringify({type: 'player:settings', data: {}});
                document.querySelectorAll('iframe').forEach(function(frame) {
                    try { frame.contentWindow.postMessage(message, '*'); } catch (e) {}
                });
            })();
        """.trimIndent()
        webView?.evaluateJavascript(script, null)
        qualityMode = true
        controlsVisible = false
    }

    fun handleRemoteKey(keyCode: Int): Boolean {
        if (qualityMode) {
            if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
                qualityMode = false
                revealControls()
                return true
            }
            // Let the official REN TV player receive the D-pad and OK while its own
            // quality selector is active.
            return false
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

    LaunchedEffect(controlsVisible, interactionToken, qualityMode) {
        if (controlsVisible && !qualityMode) {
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
                            val autoplayScript = """
                                (function() {
                                    document.querySelectorAll('video').forEach(function(video) {
                                        try {
                                            var p = video.play();
                                            if (p && p.catch) p.catch(function(){});
                                        } catch (e) {}
                                    });
                                    var message = JSON.stringify({type:'player:play',data:{}});
                                    document.querySelectorAll('iframe').forEach(function(frame) {
                                        try { frame.contentWindow.postMessage(message,'*'); } catch(e) {}
                                    });
                                })();
                            """.trimIndent()
                            evaluateJavascript(autoplayScript, null)
                            // Automatically dismiss the REN TV cookie-consent banner when it appears.
                            // The site can inject the banner after the initial page load, so observe DOM changes.
                            val cookieConsentScript = """
                                (function() {
                                    if (window.__renCookieAutoAcceptInstalled) return;
                                    window.__renCookieAutoAcceptInstalled = true;
                                    function acceptCookieNotice() {
                                        var candidates = Array.from(document.querySelectorAll(
                                            'button, [role="button"], input[type="button"], input[type="submit"], a'
                                        ));
                                        for (var i = 0; i < candidates.length; i++) {
                                            var element = candidates[i];
                                            var text = ((element.innerText || element.value || '') + ' ' +
                                                (element.getAttribute('aria-label') || '') + ' ' +
                                                (element.getAttribute('title') || '')).replace(/\\s+/g, ' ').trim().toLowerCase();
                                            var rect = element.getBoundingClientRect();
                                            var visible = rect.width > 0 && rect.height > 0 &&
                                                getComputedStyle(element).visibility !== 'hidden' &&
                                                getComputedStyle(element).display !== 'none';
                                            if (visible && /^(понятно|принять|хорошо|согласен|accept|agree|ok)$/.test(text)) {
                                                element.click();
                                                return true;
                                            }
                                        }
                                        return false;
                                    }
                                    acceptCookieNotice();
                                    var observer = new MutationObserver(function() { acceptCookieNotice(); });
                                    if (document.documentElement) {
                                        observer.observe(document.documentElement, {childList: true, subtree: true, attributes: true});
                                    }
                                    var attempts = 0;
                                    var timer = setInterval(function() {
                                        attempts++;
                                        if (acceptCookieNotice() || attempts >= 30) clearInterval(timer);
                                    }, 500);
                                })();
                            """.trimIndent()
                            evaluateJavascript(cookieConsentScript, null)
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
                    loadUrl(REN_LIVE_URL)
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
                        awaitFirstDown(requireUnconsumed = false)
                        waitForUpOrCancellation()
                        revealControls()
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
                        Surface(
                            modifier = Modifier.border(
                                width = if (selectedControl == "quality") 3.dp else 1.dp,
                                color = Color.White.copy(
                                    alpha = if (selectedControl == "quality") 0.96f else 0.18f
                                ),
                                shape = RoundedCornerShape(24.dp)
                            ),
                            onClick = {
                                selectedControl = "quality"
                                openOfficialQualityMenu()
                            },
                            color = Color(0xCC25211F),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Качество",
                                    tint = Color.White,
                                    modifier = Modifier.size(19.dp)
                                )
                                Text(
                                    text = "Качество",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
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

        if (qualityMode) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 24.dp),
                color = Color(0xCC171717),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = "Меню качества официального плеера · BACK — вернуться",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp)
                )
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
