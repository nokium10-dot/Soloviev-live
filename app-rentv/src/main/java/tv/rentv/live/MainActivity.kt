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
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val REN_LIVE_URL = "https://ren.tv/live"

class MainActivity : ComponentActivity() {
    private var webView: WebView? = null
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private var keyHandler: ((Int) -> Boolean)? = null

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && keyHandler?.invoke(event.keyCode) == true) {
            return true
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
                    onWebViewCreated = { webView = it },
                    onKeyHandlerChanged = { keyHandler = it }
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

    private fun showCustomView(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (customView != null) {
            callback.onCustomViewHidden()
            return
        }
        customView = view
        customViewCallback = callback
        (window.decorView as FrameLayout).addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        view.bringToFront()
        applyImmersiveMode()
    }

    private fun hideCustomView() {
        val view = customView ?: return
        (window.decorView as FrameLayout).removeView(view)
        customView = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
        applyImmersiveMode()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (customView != null) hideCustomView()
        else if (webView?.canGoBack() == true) webView?.goBack()
        else super.onBackPressed()
    }

    override fun onPause() {
        webView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        webView?.onResume()
        applyImmersiveMode()
    }

    override fun onDestroy() {
        hideCustomView()
        webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            removeAllViews()
            destroy()
        }
        webView = null
        super.onDestroy()
    }
}

@Composable
private fun RenTvScreen(
    onWebViewCreated: (WebView?) -> Unit,
    onKeyHandlerChanged: (((Int) -> Boolean)?) -> Unit
) {
    var pageWebView by remember { mutableStateOf<WebView?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var pageError by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }
    var isPaused by remember { mutableStateOf(false) }
    var interactionToken by remember { mutableStateOf(0) }

    fun revealControls() {
        controlsVisible = true
        interactionToken++
    }

    fun sendPlaybackCommand(command: String) {
        val js = """
            (function() {
                var videos = Array.prototype.slice.call(document.querySelectorAll('video'));
                if (!videos.length) {
                    var active = document.activeElement;
                    if (active && active.tagName === 'IFRAME') {
                        active.focus();
                        active.contentWindow && active.contentWindow.postMessage(
                            {type:'$command'}, '*'
                        );
                    }
                    return;
                }
                videos.forEach(function(video) {
                    try {
                        if ('$command' === 'pause') {
                            video.pause();
                        } else {
                            video.muted = false;
                            video.volume = 1.0;
                            var p = video.play();
                            if (p && p.catch) p.catch(function(){});
                        }
                    } catch (e) {}
                });
            })();
        """.trimIndent()
        pageWebView?.evaluateJavascript(js, null)
        isPaused = command == "pause"
        revealControls()
    }

    fun handleRemoteKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_SPACE -> {
                sendPlaybackCommand(if (isPaused) "play" else "pause")
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                sendPlaybackCommand("play")
                true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                sendPlaybackCommand("pause")
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A -> {
                if (controlsVisible) {
                    sendPlaybackCommand(if (isPaused) "play" else "pause")
                } else {
                    revealControls()
                    pageWebView?.requestFocus()
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                revealControls()
                false
            }
            else -> false
        }
    }

    val latestKeyHandler = rememberUpdatedState<(Int) -> Boolean> { handleRemoteKey(it) }
    DisposableEffect(Unit) {
        onKeyHandlerChanged { latestKeyHandler.value(it) }
        onDispose { onKeyHandlerChanged(null) }
    }

    LaunchedEffect(controlsVisible, interactionToken) {
        if (controlsVisible) {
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
            factory = { context ->
                WebView(context).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    setLayerType(View.LAYER_TYPE_HARDWARE, null)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    settings.setSupportMultipleWindows(false)
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    isFocusable = true
                    isFocusableInTouchMode = true
                    overScrollMode = View.OVER_SCROLL_NEVER

                    webChromeClient = object : WebChromeClient() {
                        override fun onShowCustomView(
                            view: View,
                            callback: CustomViewCallback
                        ) {
                            val activity = context as? MainActivity
                            activity?.let { it.javaClass.getDeclaredMethod(
                                "showCustomView", View::class.java, CustomViewCallback::class.java
                            ).apply { isAccessible = true }.invoke(it, view, callback) }
                        }

                        override fun onHideCustomView() {
                            val activity = context as? MainActivity
                            activity?.let { it.javaClass.getDeclaredMethod(
                                "hideCustomView"
                            ).apply { isAccessible = true }.invoke(it) }
                        }
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            isLoading = false
                            pageError = false
                            val pageBridge = """
                                (function() {
                                    function enableVideo() {
                                        document.querySelectorAll('video').forEach(function(v) {
                                            v.controls = true;
                                            v.playsInline = true;
                                            v.muted = false;
                                            v.volume = 1.0;
                                        });
                                    }
                                    enableVideo();
                                    new MutationObserver(enableVideo).observe(document.documentElement, {
                                        childList: true, subtree: true
                                    });
                                    document.addEventListener('keydown', function(e) {
                                        if (e.key === 'MediaPlayPause' || e.key === ' ') {
                                            var v = document.querySelector('video');
                                            if (v) { e.preventDefault(); v.paused ? v.play() : v.pause(); }
                                        }
                                    }, true);
                                })();
                            """.trimIndent()
                            view.evaluateJavascript(pageBridge, null)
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
                    pageWebView = this
                    onWebViewCreated(this)
                    loadUrl(REN_LIVE_URL)
                }
            },
            update = { view ->
                if (pageWebView !== view) {
                    pageWebView = view
                    onWebViewCreated(view)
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
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xCC000000), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 26.dp, vertical = 18.dp),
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
                        fontSize = 16.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = "Нажми OK — пауза / продолжить",
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 13.sp
                    )
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(108.dp),
                    shape = CircleShape,
                    color = Color(0x77000000),
                    onClick = {
                        sendPlaybackCommand(if (isPaused) "play" else "pause")
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                            contentDescription = if (isPaused) "Продолжить" else "Пауза",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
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
                    Text("Не удалось открыть официальный эфир РЕН ТВ", color = Color.White)
                    Text(
                        "Проверь интернет или доступность трансляции в регионе.",
                        color = Color.LightGray,
                        fontSize = 13.sp
                    )
                    Surface(
                        onClick = {
                            pageError = false
                            isLoading = true
                            pageWebView?.reload()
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
                androidx.compose.material3.CircularProgressIndicator(
                    color = Color(0xFFFF5A00),
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 3.dp
                )
                Text("Подключаем прямой эфир…", color = Color.White, fontSize = 14.sp)
            }
        }
    }
}
