package tv.rentv.live

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay

private const val LIMEHD_RENTV_PAGE = "https://limehd.tv/channel/rentv"

private val PLAYER_ONLY_SCRIPT = """
(function () {
  try {
    var styleId = 'rentv-player-only-style';
    if (!document.getElementById(styleId)) {
      var style = document.createElement('style');
      style.id = styleId;
      style.textContent =
        'html,body{margin:0!important;padding:0!important;width:100%!important;height:100%!important;overflow:hidden!important;background:#000!important}' +
        'video,iframe{background:#000!important}';
      (document.head || document.documentElement).appendChild(style);
    }

    var videos = Array.prototype.slice.call(document.querySelectorAll('video'));
    videos.sort(function(a,b) {
      var ra=a.getBoundingClientRect(), rb=b.getBoundingClientRect();
      return (rb.width*rb.height)-(ra.width*ra.height);
    });
    var frames = Array.prototype.slice.call(document.querySelectorAll('iframe'));
    frames = frames.filter(function(f) {
      var s=(f.src||'').toLowerCase();
      var r=f.getBoundingClientRect();
      return r.width>180 && r.height>90 &&
        (/player|video|stream|tv|live/.test(s) || frames.length===1);
    });
    frames.sort(function(a,b) {
      var ra=a.getBoundingClientRect(), rb=b.getBoundingClientRect();
      return (rb.width*rb.height)-(ra.width*ra.height);
    });

    var target = videos.length ? videos[0] : (frames.length ? frames[0] : null);
    if (!target) {
      document.documentElement.style.background='#000';
      document.body.style.background='#000';
      return 'waiting';
    }

    var root = target;
    var node = target.parentElement;
    var depth = 0;
    while (node && node !== document.body && depth < 7) {
      var signature = ((node.id || '') + ' ' +
        (typeof node.className === 'string' ? node.className : '')).toLowerCase();
      root = node;
      if (/player|video|stream|plyr|jwplayer|video-js|live-player/.test(signature)) break;
      var buttons = node.querySelectorAll('button,[role="button"],[aria-label],[title]');
      if (buttons.length > 0) break;
      node = node.parentElement;
      depth++;
    }

    var keep = [];
    for (var p=root; p && p!==document.body; p=p.parentElement) keep.push(p);
    document.querySelectorAll('body *').forEach(function(el) {
      if (keep.indexOf(el) !== -1 || root.contains(el)) return;
      el.style.setProperty('display','none','important');
    });

    keep.forEach(function(el) {
      el.style.setProperty('display','block','important');
      el.style.setProperty('visibility','visible','important');
      el.style.setProperty('max-width','none','important');
      el.style.setProperty('max-height','none','important');
      el.style.setProperty('margin','0','important');
      el.style.setProperty('padding','0','important');
      el.style.setProperty('overflow','visible','important');
    });

    root.style.setProperty('position','fixed','important');
    root.style.setProperty('inset','0','important');
    root.style.setProperty('width','100vw','important');
    root.style.setProperty('height','100vh','important');
    root.style.setProperty('z-index','2147483000','important');
    root.style.setProperty('background','#000','important');

    target.style.setProperty('width','100%','important');
    target.style.setProperty('height','100%','important');
    target.style.setProperty('max-width','none','important');
    target.style.setProperty('max-height','none','important');
    target.style.setProperty('object-fit','contain','important');
    if (target.tagName === 'VIDEO') {
      target.controls = true;
      target.playsInline = true;
      target.muted = false;
      target.volume = 1;
      target.autoplay = true;
      target.addEventListener('play', function() {
        if (window.AndroidPlayer) window.AndroidPlayer.onPlaybackState(true);
      });
      target.addEventListener('pause', function() {
        if (window.AndroidPlayer) window.AndroidPlayer.onPlaybackState(false);
      });
      var playResult = target.play();
      if (playResult && playResult.catch) playResult.catch(function(){});
      if (window.AndroidPlayer) window.AndroidPlayer.onPlayerFound('video');
    } else {
      target.setAttribute('allow','autoplay; fullscreen; picture-in-picture');
      target.setAttribute('allowfullscreen','');
      if (window.AndroidPlayer) window.AndroidPlayer.onPlayerFound('iframe');
    }
    return target.tagName.toLowerCase();
  } catch (e) {
    return 'error';
  }
})();
""".trimIndent()

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()
        setContent { MaterialTheme { RenTvPlayerScreen() } }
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
}

@Composable
private fun RenTvPlayerScreen() {
    val context = LocalContext.current
    var webView by remember { mutableStateOf<WebView?>(null) }
    var playerReady by remember { mutableStateOf(false) }
    var playerKind by remember { mutableStateOf("none") }
    var playerError by remember { mutableStateOf<String?>(null) }
    var pageLoaded by remember { mutableStateOf(false) }

    val bridge = remember {
        object {
            @JavascriptInterface
            fun onPlayerFound(kind: String) {
                Handler(Looper.getMainLooper()).post {
                    playerKind = kind
                    playerReady = true
                    playerError = null
                }
            }

            @JavascriptInterface
            fun onPlaybackState(playing: Boolean) {
                // The site's own player controls are authoritative.
            }
        }
    }

    fun isolatePlayer(view: WebView) {
        view.evaluateJavascript(PLAYER_ONLY_SCRIPT, null)
    }

    val retryHandler = remember { Handler(Looper.getMainLooper()) }
    val retryRunnable = remember {
        object : Runnable {
            var attempts = 0
            override fun run() {
                val view = webView ?: return
                if (playerReady || attempts >= 35) {
                    if (!playerReady && pageLoaded) {
                        playerError = "LimeHD не предоставил плеер для этого подключения"
                    }
                    return
                }
                attempts++
                isolatePlayer(view)
                retryHandler.postDelayed(this, 900)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            retryHandler.removeCallbacks(retryRunnable)
            webView?.stopLoading()
            webView?.removeJavascriptInterface("AndroidPlayer")
            webView?.destroy()
            webView = null
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                WebView(viewContext).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.databaseEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.loadsImagesAutomatically = true
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    isFocusable = true
                    isFocusableInTouchMode = true
                    webChromeClient = WebChromeClient()
                    addJavascriptInterface(bridge, "AndroidPlayer")
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            super.onPageFinished(view, url)
                            if (url.startsWith("https://limehd.tv/")) {
                                pageLoaded = true
                                retryRunnable.attempts = 0
                                retryHandler.removeCallbacks(retryRunnable)
                                retryHandler.post(retryRunnable)
                            }
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest
                        ): Boolean {
                            if (!request.isForMainFrame) return false
                            val host = request.url.host.orEmpty().lowercase()
                            return !(host == "limehd.tv" || host.endsWith(".limehd.tv"))
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError
                        ) {
                            if (request.isForMainFrame) {
                                playerError = "Не удалось открыть источник LimeHD"
                            }
                        }
                    }
                    webView = this
                    loadUrl(LIMEHD_RENTV_PAGE)
                }
            },
            update = { view -> if (webView !== view) webView = view }
        )

        if (!playerReady && playerError == null) {
            Column(
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0xB8000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(color = Color.White)
                Text("Загрузка эфира РЕН ТВ", color = Color.White, fontSize = 16.sp)
            }
        }

        if (playerError != null) {
            Column(
                modifier = Modifier.align(Alignment.Center)
                    .background(Color(0xE6000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(playerError ?: "", color = Color.White, fontSize = 16.sp)
                Surface(
                    onClick = {
                        playerReady = false
                        pageLoaded = false
                        playerError = null
                        webView?.reload()
                    },
                    color = Color(0xFFFF5A00),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Text("Повторить", color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
    }
}
