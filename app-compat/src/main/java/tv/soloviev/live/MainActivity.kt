@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package tv.soloviev.live

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val RUTUBE_LIVE_URL = "https://rutube.ru/live/video/c9b87c0b00cfff9b37f95b9c8e4eed42/"
private const val RUTUBE_OPTIONS_URL = "https://rutube.ru/api/play/options/c9b87c0b00cfff9b37f95b9c8e4eed42/?format=json&no_404=true&mq=all&pver=v2&client=wdp&av1=1&ac_client=web&referer=https%3A%2F%2Frutube.ru%2Flive%2Fvideo%2Fc9b87c0b00cfff9b37f95b9c8e4eed42%2F"
private const val RUTUBE_ORIGIN = "https://rutube.ru"
private const val PLAYER_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/159.0.8154.112 Mobile Safari/537.36"

private data class VideoQuality(
    val label: String,
    val trackGroup: TrackGroup,
    val trackIndex: Int,
    val height: Int
)

class MainActivity : ComponentActivity() {
    private var activePlayer: ExoPlayer? = null
    private var resumeAfterPause = false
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
                LiveScreen(
                    onPlayerCreated = { activePlayer = it },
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
        resumeAfterPause = activePlayer?.playWhenReady == true
        activePlayer?.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (resumeAfterPause) {
            activePlayer?.play()
            resumeAfterPause = false
        }
    }
}

@Composable
private fun LiveScreen(
    onPlayerCreated: (ExoPlayer?) -> Unit,
    onRemoteKeyHandler: (((Int) -> Boolean)?) -> Unit
) {
    val context = LocalContext.current
    val httpFactory = remember {
        DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to RUTUBE_LIVE_URL,
                    "Origin" to RUTUBE_ORIGIN,
                    "User-Agent" to PLAYER_USER_AGENT
                )
            )
    }
    val player = remember {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .build()
            .also(onPlayerCreated)
    }

    var isLoading by remember { mutableStateOf(true) }
    var controlsVisible by remember { mutableStateOf(false) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    var interactionToken by remember { mutableStateOf(0) }
    var selectedQuality by remember { mutableStateOf("Авто") }
    var qualities by remember { mutableStateOf(emptyList<VideoQuality>()) }
    var selectedControl by remember { mutableStateOf("pause") }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var retryToken by remember { mutableStateOf(0) }

    fun revealControls() {
        controlsVisible = true
        interactionToken++
    }

    fun setPlayback(playing: Boolean) {
        if (playing) player.play() else player.pause()
        revealControls()
    }

    fun handleRemoteKey(keyCode: Int): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_BUTTON_SELECT,
            KeyEvent.KEYCODE_SPACE -> {
                if (qualityMenuExpanded) false
                else {
                    val playing = player.isPlaying
                    setPlayback(!playing)
                    true
                }
            }

            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (qualityMenuExpanded) false
                else if (selectedControl == "quality") {
                    qualityMenuExpanded = true
                    revealControls()
                    true
                } else {
                    val playing = player.isPlaying
                    setPlayback(!playing)
                    true
                }
            }

            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                setPlayback(true)
                true
            }

            KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                setPlayback(false)
                true
            }

            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                revealControls()
                if (player.isCurrentMediaItemSeekable) player.seekBack()
                true
            }

            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                revealControls()
                if (player.isCurrentMediaItemSeekable) player.seekForward()
                true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                if (qualityMenuExpanded) false
                else {
                    selectedControl = "quality"
                    revealControls()
                    true
                }
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (qualityMenuExpanded) false
                else {
                    selectedControl = "pause"
                    revealControls()
                    true
                }
            }

            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT -> false

            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_ESCAPE -> {
                if (qualityMenuExpanded) {
                    qualityMenuExpanded = false
                    selectedControl = "quality"
                    revealControls()
                    true
                } else false
            }

            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SETTINGS -> {
                selectedControl = "quality"
                revealControls()
                qualityMenuExpanded = true
                true
            }

            else -> false
        }
    }

    val latestRemoteKeyHandler = rememberUpdatedState<(Int) -> Boolean> { keyCode ->
        handleRemoteKey(keyCode)
    }

    DisposableEffect(Unit) {
        onRemoteKeyHandler { keyCode -> latestRemoteKeyHandler.value(keyCode) }
        onDispose { onRemoteKeyHandler(null) }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                qualities = extractVideoQualities(tracks)
            }

            override fun onPlayerError(error: PlaybackException) {
                isLoading = false
                playbackError = error.message?.take(280)
                    ?: "Ошибка воспроизведения (код ${error.errorCode})"
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
            onPlayerCreated(null)
        }
    }

    LaunchedEffect(retryToken) {
        isLoading = true
        playbackError = null
        try {
            val streamUrl = withContext(Dispatchers.IO) { fetchLiveHlsUrl() }
            player.setMediaItem(MediaItem.fromUri(streamUrl))
            player.prepare()
            player.play()
        } catch (error: Exception) {
            playbackError = error.message?.take(280)
                ?: "Не удалось получить адрес прямого эфира RUTUBE"
        } finally {
            isLoading = false
        }
    }

    LaunchedEffect(controlsVisible, interactionToken) {
        if (controlsVisible) {
            delay(5_000)
            controlsVisible = false
            qualityMenuExpanded = false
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
                PlayerView(viewContext).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    this.player = player
                }
            },
            update = { it.player = player }
        )

        if (playbackError != null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(28.dp),
                color = Color(0xE61A1D24),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Не удалось подключить эфир",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = playbackError ?: "Проверьте подключение к интернету.",
                        color = Color(0xFFD8DCE5),
                        fontSize = 13.sp
                    )
                    Surface(
                        onClick = { retryToken++ },
                        color = Color(0xFF168DE0),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "Повторить",
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 11.dp),
                            color = Color.White,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { revealControls() }
                }
        )

            AnimatedVisibility(
                visible = controlsVisible && playbackError == null,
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
                                    listOf(Color(0xCC000000), Color(0x00000000))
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
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFFFF4545))
                            )
                            Text(
                                text = "  СОЛОВЬЁВ LIVE",
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                            Spacer(Modifier.weight(1f))
                            Box {
                                Surface(
                                    modifier = Modifier
                                        .border(
                                            width = if (selectedControl == "quality") 2.5.dp else 1.dp,
                                            color = Color.White.copy(alpha = if (selectedControl == "quality") 0.95f else 0.16f),
                                            shape = RoundedCornerShape(24.dp)
                                        ),
                                    onClick = {
                                        selectedControl = "quality"
                                        qualityMenuExpanded = true
                                        revealControls()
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
                                    DropdownMenuItem(
                                        text = { Text("Авто") },
                                        onClick = {
                                            player.trackSelectionParameters =
                                                player.trackSelectionParameters.buildUpon()
                                                    .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                                    .build()
                                            selectedQuality = "Авто"
                                            qualityMenuExpanded = false
                                            revealControls()
                                        }
                                    )
                                    qualities.forEach { quality ->
                                        DropdownMenuItem(
                                            text = { Text(quality.label) },
                                            onClick = {
                                                player.trackSelectionParameters =
                                                    player.trackSelectionParameters.buildUpon()
                                                        .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
                                                        .setOverrideForType(
                                                            TrackSelectionOverride(
                                                                quality.trackGroup,
                                                                quality.trackIndex
                                                            )
                                                        )
                                                        .build()
                                                selectedQuality = quality.label
                                                qualityMenuExpanded = false
                                                revealControls()
                                            }
                                        )
                                    }
                                    if (qualities.isEmpty()) {
                                        DropdownMenuItem(
                                            text = { Text("Качество загружается…") },
                                            onClick = {
                                                qualityMenuExpanded = false
                                                revealControls()
                                            },
                                            enabled = false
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
                                color = Color.White.copy(alpha = if (selectedControl == "pause") 0.96f else 0.18f),
                                shape = CircleShape
                            ),
                        shape = CircleShape,
                        color = Color(0x66434D5D),
                        onClick = {
                            selectedControl = "pause"
                            setPlayback(!player.isPlaying)
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (player.isPlaying) "Пауза" else "Воспроизвести",
                                tint = Color.White,
                                modifier = Modifier.size(50.dp)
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
                    color = Color.White,
                    modifier = Modifier.size(34.dp),
                    strokeWidth = 3.dp
                )
                Text(
                    text = "Подключаем эфир RUTUBE…",
                    color = Color.White,
                    fontSize = 14.sp
                )
            }
        }
    }
}

private fun fetchLiveHlsUrl(): String {
    val endpoints = listOf(
        "https://rutube.ru/api/play/options/c9b87c0b00cfff9b37f95b9c8e4eed42/?format=json&no_404=true",
        "https://rutube.ru/api/play/options/c9b87c0b00cfff9b37f95b9c8e4eed42/?format=json"
    )
    var lastError: Exception = IllegalStateException("RUTUBE не вернул адрес HLS-потока")

    for (endpoint in endpoints) {
        val connection = URL(endpoint).openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 20_000
        connection.setRequestProperty("Accept", "application/json, text/plain, */*")
        connection.setRequestProperty("Referer", RUTUBE_LIVE_URL)
        connection.setRequestProperty("Origin", RUTUBE_ORIGIN)
        connection.setRequestProperty("User-Agent", PLAYER_USER_AGENT)
        connection.setRequestProperty("Accept-Language", "ru-RU,ru;q=0.9,en-US;q=0.8")
        connection.setRequestProperty("Cache-Control", "no-cache")

        try {
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                lastError = IllegalStateException("RUTUBE options API: HTTP $code")
                continue
            }
            val root = JSONObject(body)
            val hlsUrl = extractRutubeHlsUrl(root)
            if (hlsUrl != null) return hlsUrl
            val reason = root.optJSONObject("detail")?.optString("type").orEmpty()
            lastError = IllegalStateException(
                if (reason.isNotBlank()) "RUTUBE не выдал поток: $reason"
                else "RUTUBE не вернул HLS в live_streams или video_balancer"
            )
        } catch (error: Exception) {
            lastError = error
        } finally {
            connection.disconnect()
        }
    }
    throw lastError
}

private fun extractRutubeHlsUrl(root: JSONObject): String? {
    val candidates = mutableListOf<String>()
    val hls = root.optJSONObject("live_streams")?.optJSONArray("hls")
    if (hls != null) {
        for (index in 0 until hls.length()) {
            val item = hls.opt(index)
            val candidate = when (item) {
                is JSONObject -> item.optString("url")
                is String -> item
                else -> ""
            }
            normalizeRutubeUrl(candidate)?.let(candidates::add)
        }
    }
    val balancer = root.optJSONObject("video_balancer")
    if (balancer != null) {
        val keys = balancer.keys()
        while (keys.hasNext()) {
            val value = balancer.opt(keys.next())
            when (value) {
                is String -> normalizeRutubeUrl(value)?.let(candidates::add)
                is JSONObject -> {
                    val nestedKeys = value.keys()
                    while (nestedKeys.hasNext()) {
                        val nested = value.optString(nestedKeys.next())
                        normalizeRutubeUrl(nested)?.let(candidates::add)
                    }
                }
            }
        }
    }
    return candidates.firstOrNull()
}

private fun normalizeRutubeUrl(raw: String): String? {
    val value = raw.trim()
    val normalized = when {
        value.startsWith("https://") -> value
        value.startsWith("//") -> "https:$value"
        else -> return null
    }
    return normalized.takeIf { it.contains(".m3u8", ignoreCase = true) }
}

private fun extractVideoQualities(tracks: Tracks): List<VideoQuality> {
    val result = mutableListOf<VideoQuality>()
    for (group in tracks.groups) {
        if (group.type != C.TRACK_TYPE_VIDEO || !group.isSupported) continue
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            val height = format.height
            val label = when {
                height > 0 -> "${height}p"
                format.bitrate > 0 -> "${format.bitrate / 1000} кбит/с"
                else -> "Поток ${index + 1}"
            }
            result += VideoQuality(label, group.mediaTrackGroup, index, height)
        }
    }
    return result
        .distinctBy { it.label }
        .sortedByDescending { it.height }
}
