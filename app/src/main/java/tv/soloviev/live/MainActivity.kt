package tv.soloviev.live

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private const val LIVE_EMBED_HTML = """
<!doctype html>
<html>
<head>
<meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no">
<style>
html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#000}
iframe{position:absolute;inset:0;width:100%;height:100%;border:0;background:#000}
</style>
</head>
<body>
<iframe id="live"
 src="https://rutube.ru/play/embed/c9b87c0b00cfff9b37f95b9c8e4eed42?autoplay=true&autostartmute=false&skinColor=000000&q=720"
 allow="autoplay; fullscreen; picture-in-picture; encrypted-media; clipboard-write"
 allowfullscreen
 referrerpolicy="strict-origin-when-cross-origin"></iframe>
<script>
(function(){
  var frame=document.getElementById('live');
  var started=false;
  function send(type){
    try {
      if(frame && frame.contentWindow){
        frame.contentWindow.postMessage(JSON.stringify({type:type,data:{}}),'*');
      }
    } catch(e) {}
  }
  window.pauseStream=function(){send('player:pause');};
  window.playStream=function(){send('player:play');};
  window.addEventListener('message',function(event){
    if(!frame || event.source!==frame.contentWindow) return;
    var message=event.data;
    try { if(typeof message==='string') message=JSON.parse(message); } catch(e) { return; }
    if(message && message.type==='player:ready' && !started){
      started=true;
      setTimeout(function(){window.playStream();},250);
    }
  });
})();
</script>
</body>
</html>
"""

class MainActivity : ComponentActivity() {
    private var playerWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        setContent {
            MinimalLivePlayer(
                onWebViewCreated = { playerWebView = it }
            )
        }
    }

    override fun onPause() {
        playerWebView?.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        playerWebView?.onResume()
    }

    override fun onDestroy() {
        playerWebView?.apply {
            stopLoading()
            loadUrl("about:blank")
            removeAllViews()
            destroy()
        }
        playerWebView = null
        super.onDestroy()
    }
}

@Composable
private fun MinimalLivePlayer(onWebViewCreated: (WebView) -> Unit) {
    var isPlaying by remember { mutableStateOf(true) }
    var webView by remember { mutableStateOf<WebView?>(null) }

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
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.setSupportMultipleWindows(false)
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    overScrollMode = View.OVER_SCROLL_NEVER
                    webChromeClient = WebChromeClient()
                    webViewClient = WebViewClient()
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webView = this
                    onWebViewCreated(this)
                    loadDataWithBaseURL(
                        "https://rutube.ru/",
                        LIVE_EMBED_HTML,
                        "text/html",
                        "UTF-8",
                        null
                    )
                }
            },
            update = {}
        )

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp)
                .size(58.dp)
                .clip(CircleShape)
                .background(Color(0xB51B1B1B))
                .clickable {
                    isPlaying = !isPlaying
                    val command = if (isPlaying) "playStream" else "pauseStream"
                    webView?.evaluateJavascript(
                        "window.$command && window.$command();",
                        null
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (isPlaying) "Пауза" else "Воспроизвести",
                tint = Color.White,
                modifier = Modifier.size(29.dp)
            )
        }
    }
}
