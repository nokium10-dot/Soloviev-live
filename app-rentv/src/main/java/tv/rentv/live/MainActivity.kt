package tv.rentv.live

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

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
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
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
    val focusRequester = remember { FocusRequester() }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var isPlaying by remember { mutableStateOf(true) }
    var isPlayerReady by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    var qualities by remember { mutableStateOf(listOf("Авто")) }
    var selectedQuality by remember { mutableStateOf("Авто") }
    var playerError by remember { mutableStateOf<String?>(null) }
    var interactionToken by remember { mutableIntStateOf(0) }

    fun sendPlayerCommand(type: String, data: JSONObject = JSONObject()) {
        val payload = JSONObject().put("type", type).put("data", data)
        val script = "var p={type:" + JSONObject.quote(type) + ",data:" + data.toString() + "};" +
            "if(typeof window.rutubeCommand==='function'){" +
            "window.rutubeCommand(p.type,p.data);" +
            "}else{" +
            "window.__rutubeAndroidQueue=window.__rutubeAndroidQueue||[];" +
            "window.__rutubeAndroidQueue.push(p);" +
            "}"
        webView?.evaluateJavascript(script, null)
    }

    fun revealControls() {
        controlsVisible = true
        interactionToken++
    }

    fun togglePlayback() {
        if (isPlaying) sendPlayerCommand("player:pause") else sendPlayerCommand("player:play")
        isPlaying = !isPlaying
        revealControls()
    }

    val html = remember {
        """
        <!doctype html><html><head>
        <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
        <style>
        html,body{margin:0;padding:0;width:100%;height:100%;overflow:hidden;background:#000}
        #rentv-player{position:absolute;inset:0;width:100%;height:100%;border:0;background:#000}
        </style></head><body>
        <iframe id="rentv-player"
          src="https://rutube.ru/play/embed/54395b96ad1a7b49966f46a6eee370a4?autoplay=true&autostartmute=false&q=auto&skinColor=ffffff"
          title="Прямой эфир РЕН ТВ"
          allow="clipboard-write; autoplay; encrypted-media; fullscreen; picture-in-picture"
          allowfullscreen webkitallowfullscreen mozallowfullscreen frameborder="0"></iframe>
        <script>
        var rutubeFrameReady = false;
        var rutubeCommands = window.__rutubeAndroidQueue || [];
        window.__rutubeAndroidQueue = [];
        window.rutubeCommand = function(type,data){
          var f=document.getElementById('rentv-player');
          var command={type:type,data:data||{}};
          if(!f||!f.contentWindow||!rutubeFrameReady){
            rutubeCommands.push(command);
            return;
          }
          f.contentWindow.postMessage(JSON.stringify(command),'*');
        };
        window.addEventListener('message',function(event){
          if(event.origin.indexOf('rutube.ru')===-1)return;
          try{
            var m=typeof event.data==='string'?JSON.parse(event.data):event.data;
            if(!m||!m.type)return;
            if(window.AndroidPlayer)window.AndroidPlayer.onPlayerEvent(m.type,JSON.stringify(m.data||{}));
            if(m.type==='player:ready'){
              var f=document.getElementById('rentv-player');
              rutubeFrameReady=true;
              // RUTUBE requires commands after player:ready.
              window.rutubeCommand('player:unMute',{});
              window.rutubeCommand('player:setVolume',{volume:1});
              window.rutubeCommand('player:play',{});
              window.rutubeCommand('player:hideControls',{});
              var pending=rutubeCommands.splice(0);
              pending.forEach(function(command){
                f.contentWindow.postMessage(JSON.stringify(command),'*');
              });
            }
            if(m.type==='player:qualityList'){
              window.rutubeCommand('player:hideControls',{});
            }
          }catch(e){}
        });
        </script></body></html>
        """.trimIndent()
    }

    val bridge = remember {
        object {
            @JavascriptInterface
            fun onPlayerEvent(type: String, data: String) {
                Handler(Looper.getMainLooper()).post {
                    when (type) {
                        "player:ready" -> {
                            playerError = null
                            isPlayerReady = true
                            isPlaying = true
                        }
                        "player:qualityList" -> runCatching {
                            val list = JSONObject(data).optJSONArray("list") ?: JSONArray()
                            val found = (0 until list.length())
                                .mapNotNull { list.optInt(it).takeIf { q -> q > 0 } }
                                .distinct().sortedDescending().map { it.toString() + "p" }
                            if (found.isNotEmpty()) qualities = listOf("Авто") + found
                        }
                        "player:changeState" -> {
                            isPlaying = JSONObject(data).optString("state") == "playing"
                        }
                        "player:playStart" -> isPlaying = true
                        "player:volumeChange" -> {
                            val volumeState = JSONObject(data)
                            if (volumeState.optBoolean("muted", false) || volumeState.optDouble("volume", 1.0) <= 0.0) {
                                sendPlayerCommand("player:unMute")
                                sendPlayerCommand("player:setVolume", JSONObject().put("volume", 1))
                            }
                        }
                        "player:error" -> playerError = "Не удалось загрузить эфир РЕН ТВ"
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
    LaunchedEffect(isPlayerReady, playerError) {
        if (!isPlayerReady && playerError == null) {
            delay(18_000)
            if (!isPlayerReady && playerError == null) {
                playerError = "Плеер RUTUBE не ответил. Проверь подключение и нажми «Повторить»."
                controlsVisible = true
            }
        }
    }
    LaunchedEffect(controlsVisible, interactionToken, qualityMenuExpanded) {
        if (controlsVisible && !qualityMenuExpanded) {
            delay(5_000)
            controlsVisible = false
        }
    }
    DisposableEffect(Unit) {
        onDispose { webView?.destroy(); webView = null }
    }

    Box(
        Modifier.fillMaxSize().background(Color.Black).focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false
                else when (event.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (qualityMenuExpanded) {
                            val i = qualities.indexOf(selectedQuality).coerceAtLeast(0)
                            selectedQuality = qualities[(i - 1 + qualities.size) % qualities.size]
                        } else { qualityMenuExpanded = true; revealControls() }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (qualityMenuExpanded) {
                            val i = qualities.indexOf(selectedQuality).coerceAtLeast(0)
                            selectedQuality = qualities[(i + 1) % qualities.size]
                        } else togglePlayback()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> {
                        if (qualityMenuExpanded) {
                            val q = selectedQuality.removeSuffix("p")
                            sendPlayerCommand("player:changeQuality", JSONObject().put("quality", if (q == "Авто") "auto" else q))
                            qualityMenuExpanded = false
                            revealControls()
                        } else togglePlayback()
                        true
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { togglePlayback(); true }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> { sendPlayerCommand("player:play"); isPlaying = true; revealControls(); true }
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> { sendPlayerCommand("player:pause"); isPlaying = false; revealControls(); true }
                    KeyEvent.KEYCODE_BACK -> if (qualityMenuExpanded) { qualityMenuExpanded = false; revealControls(); true } else false
                    else -> { revealControls(); false }
                }
            }.focusable()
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
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onReceivedError(
                            view: WebView,
                            request: android.webkit.WebResourceRequest,
                            error: android.webkit.WebResourceError
                        ) {
                            val host = request.url.host.orEmpty()
                            if (request.isForMainFrame || host.contains("rutube.ru", ignoreCase = true)) {
                                playerError = "Не удалось загрузить плеер RUTUBE"
                                controlsVisible = true
                            }
                        }
                    }
                    addJavascriptInterface(bridge, "AndroidPlayer")
                    webView = this
                    loadDataWithBaseURL("https://rutube.ru/", html, "text/html", "UTF-8", null)
                }
            },
            update = { webView = it }
        )

        AnimatedVisibility(
            visible = controlsVisible, modifier = Modifier.fillMaxSize(),
            enter = fadeIn(), exit = fadeOut()
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 26.dp)) {
                    Surface(
                        onClick = {
                            qualityMenuExpanded = true
                            if (selectedQuality !in qualities) selectedQuality = "Авто"
                            revealControls()
                        },
                        color = Color(0xB8202020), shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.border(1.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(24.dp))
                    ) {
                        Row(
                            Modifier.padding(horizontal = 17.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Settings, "Качество", tint = Color.White, modifier = Modifier.size(18.dp))
                            Text(selectedQuality, color = Color.White, fontSize = 14.sp)
                        }
                    }
                    DropdownMenu(
                        expanded = qualityMenuExpanded,
                        onDismissRequest = { qualityMenuExpanded = false; revealControls() }
                    ) {
                        qualities.forEach { q ->
                            DropdownMenuItem(
                                text = { Text(q, color = if (q == selectedQuality) Color(0xFFFF7A24) else Color.Unspecified) },
                                onClick = {
                                    selectedQuality = q
                                    val value = q.removeSuffix("p")
                                    sendPlayerCommand("player:changeQuality", JSONObject().put("quality", if (value == "Авто") "auto" else value))
                                    qualityMenuExpanded = false
                                    revealControls()
                                }
                            )
                        }
                    }
                }
                Surface(
                    modifier = Modifier.align(Alignment.Center).size(106.dp)
                        .border(2.dp, Color.White.copy(alpha = .72f), CircleShape),
                    shape = CircleShape, color = Color(0x77000000), onClick = { togglePlayback() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            if (isPlaying) "Пауза" else "Продолжить",
                            tint = Color.White, modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }
        }

        if (!isPlayerReady && playerError == null) {
            Column(
                Modifier.align(Alignment.Center)
                    .background(Color(0xB8000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 22.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator(
                    color = Color(0xFFFF5A00),
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 3.dp
                )
                Text("Подключаем прямой эфир РЕН ТВ…", color = Color.White, fontSize = 14.sp)
            }
        }

        if (playerError != null) {
            Column(
                Modifier.align(Alignment.Center).background(Color(0xD9000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(playerError ?: "", color = Color.White, fontSize = 16.sp)
                Surface(
                    onClick = {
                        playerError = null
                        isPlayerReady = false
                        isPlaying = true
                        webView?.reload()
                        revealControls()
                    },
                    color = Color(0xFFFF5A00), shape = RoundedCornerShape(9.dp)
                ) {
                    Text("Повторить", color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                }
            }
        }
    }
}
