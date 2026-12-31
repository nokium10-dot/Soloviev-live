package tv.rentv.live

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultTrackSelector
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

private const val LIMEHD_API = "https://pl.iptv2021.com/api/v4"
private const val LIMEHD_PAGE = "https://limehd.tv/channel/rentv"
private const val LIMEHD_USER_AGENT =
    "Mozilla/5.0 (Linux; Android 15; Android TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private data class LimeHdStream(
    val title: String,
    val url: String,
    val headers: Map<String, String>
)

private data class QualityOption(
    val label: String,
    val trackGroup: TrackGroup? = null,
    val trackIndex: Int? = null
)

private fun httpGetText(url: String, headers: Map<String, String>): String {
    val connection = URL(url).openConnection() as HttpURLConnection
    connection.requestMethod = "GET"
    connection.connectTimeout = 15_000
    connection.readTimeout = 20_000
    connection.instanceFollowRedirects = true
    headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }

    try {
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (code !in 200..299) {
            throw IllegalStateException("LimeHD API вернул HTTP $code")
        }
        return body
    } finally {
        connection.disconnect()
    }
}

private fun resolveLimeHdStream(deviceId: String): LimeHdStream {
    val agent = JSONObject()
        .put("platform", "web")
        .put("app", "limehd.tv")
        .put("device_id", deviceId)
        .toString()

    val headers = mapOf(
        "User-Agent" to LIMEHD_USER_AGENT,
        "Accept" to "application/json, text/plain, */*",
        "Accept-Language" to "ru-RU,ru;q=0.9,en;q=0.8",
        "Referer" to LIMEHD_PAGE,
        "x-lhd-agent" to agent
    )

    // 77 / UTC+3 are the standard Moscow catalogue parameters used by LimeHD.
    // No proxy is configured: the service's own availability response is respected.
    val playlistUrl = "$LIMEHD_API/playlist?region=77&tz=3&limit=1000&page=1"
    val playlist = JSONObject(httpGetText(playlistUrl, headers))
    val channels = playlist.optJSONArray("channels")
        ?: throw IllegalStateException("LimeHD не вернул список телеканалов")

    val candidates = (0 until channels.length()).mapNotNull { index ->
        channels.optJSONObject(index)
    }.mapNotNull { channel ->
        val title = sequenceOf(
            channel.optString("name_ru"),
            channel.optString("title"),
            channel.optString("name_en"),
            channel.optString("address")
        ).firstOrNull { it.isNotBlank() }.orEmpty()

        val searchable = listOf(
            channel.optString("name_ru"),
            channel.optString("title"),
            channel.optString("name_en"),
            channel.optString("address")
        ).joinToString(" ").lowercase()

        if (searchable.contains("рен") || searchable.contains("ren tv") ||
            searchable.contains("rentv") || searchable.contains("ren-tv")) {
            Triple(channel, title, if (title.equals("РЕН ТВ", ignoreCase = true)) 0 else 1)
        } else null
    }.sortedBy { it.third }

    val chosen = candidates.firstOrNull()
        ?: throw IllegalStateException("В каталоге LimeHD не найден канал РЕН ТВ")
    val channel = chosen.first
    val slug = channel.optString("address")
    if (slug.isBlank()) {
        throw IllegalStateException("LimeHD не вернул адрес канала РЕН ТВ")
    }

    val encodedSlug = URLEncoder.encode(slug, "UTF-8")
    val streamUrl = "$LIMEHD_API/stream/$encodedSlug" +
        "?epg=0&podcasts=0&installts=${System.currentTimeMillis()}&region=77&tz=3"
    val stream = JSONObject(httpGetText(streamUrl, headers))

    if (!stream.optBoolean("available", false)) {
        throw IllegalStateException(
            "LimeHD сообщает, что РЕН ТВ недоступен в текущем регионе или требует авторизации"
        )
    }

    val masterUrl = stream.optString("url")
    if (masterUrl.isBlank()) {
        throw IllegalStateException("LimeHD не вернул ссылку на видеопоток")
    }

    return LimeHdStream(
        title = chosen.second.ifBlank { "РЕН ТВ" },
        url = masterUrl,
        headers = headers
    )
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersiveMode()

        setContent {
            MaterialTheme {
                RenTvPlayerScreen()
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
}

@Composable
private fun RenTvPlayerScreen() {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }

    var exoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var trackSelector by remember { mutableStateOf<DefaultTrackSelector?>(null) }
    var currentTracks by remember { mutableStateOf<Tracks?>(null) }
    var playbackState by remember { mutableIntStateOf(Player.STATE_IDLE) }
    var isPlaying by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var controlsVisible by remember { mutableStateOf(true) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    var selectedQuality by remember { mutableStateOf("Авто") }
    var interactionToken by remember { mutableIntStateOf(0) }

    val qualityOptions = remember(currentTracks) {
        val manual = mutableListOf<QualityOption>()
        currentTracks?.groups
            ?.filter { it.type == C.TRACK_TYPE_VIDEO }
            ?.forEach { group ->
                for (index in 0 until group.length) {
                    if (!group.isTrackSupported(index)) continue
                    val format = group.getTrackFormat(index)
                    if (format.height > 0) {
                        manual += QualityOption(
                            label = "${format.height}p",
                            trackGroup = group.mediaTrackGroup,
                            trackIndex = index
                        )
                    }
                }
            }

        listOf(QualityOption("Авто")) +
            manual.distinctBy { it.label }
                .sortedByDescending { it.label.removeSuffix("p").toIntOrNull() ?: 0 }
    }

    fun revealControls() {
        controlsVisible = true
        interactionToken++
    }

    fun applyQuality(label: String) {
        val player = exoPlayer ?: return
        val selector = trackSelector ?: return
        val builder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)

        val option = qualityOptions.firstOrNull { it.label == label }
        if (option?.trackGroup != null && option.trackIndex != null) {
            builder.addOverride(
                androidx.media3.common.TrackSelectionOverride(
                    option.trackGroup,
                    listOf(option.trackIndex)
                )
            )
        }

        selector.setParameters(builder.build())
        selectedQuality = label
        qualityMenuExpanded = false
        revealControls()
    }

    fun togglePlayback() {
        val player = exoPlayer ?: return
        if (player.isPlaying) player.pause() else player.play()
        revealControls()
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
        loading = true
        try {
            val androidId = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ANDROID_ID
            ).orEmpty().ifBlank { UUID.randomUUID().toString() }

            val stream = withContext(Dispatchers.IO) {
                resolveLimeHdStream(androidId)
            }

            val selector = DefaultTrackSelector(context)
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setUserAgent(LIMEHD_USER_AGENT)
                .setDefaultRequestProperties(stream.headers)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(20_000)

            val player = ExoPlayer.Builder(context)
                .setTrackSelector(selector)
                .setMediaSourceFactory(HlsMediaSource.Factory(dataSourceFactory))
                .build()

            trackSelector = selector
            exoPlayer = player
            player.volume = 1f
            player.setMediaItem(
                MediaItem.Builder()
                    .setUri(stream.url)
                    .setMimeType("application/x-mpegURL")
                    .build()
            )
            player.prepare()
            player.playWhenReady = true
            playerError = null
        } catch (error: Exception) {
            playerError = error.message ?: "Не удалось получить эфир РЕН ТВ"
        } finally {
            loading = false
        }
    }

    DisposableEffect(exoPlayer) {
        val player = exoPlayer
        if (player == null) {
            onDispose { }
        } else {
            val listener = object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    playbackState = state
                    if (state == Player.STATE_READY) playerError = null
                }

                override fun onIsPlayingChanged(playing: Boolean) {
                    isPlaying = playing
                }

                override fun onTracksChanged(tracks: Tracks) {
                    currentTracks = tracks
                    if (selectedQuality != "Авто" &&
                        qualityOptions.none { it.label == selectedQuality }) {
                        selectedQuality = "Авто"
                    }
                }

                override fun onPlayerError(error: PlaybackException) {
                    playerError = when (error.errorCode) {
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                            "Нет соединения с потоком LimeHD"
                        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                            "LimeHD вернул некорректный HLS-плейлист"
                        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW ->
                            "Поток переместился. Перезапустите эфир"
                        else -> "Не удалось воспроизвести эфир РЕН ТВ"
                    }
                }
            }

            player.addListener(listener)
            onDispose {
                player.removeListener(listener)
                player.release()
            }
        }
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
            .focusRequester(focusRequester)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else {
                    when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_UP -> {
                            if (qualityMenuExpanded) {
                                val labels = qualityOptions.map { it.label }
                                val current = labels.indexOf(selectedQuality).coerceAtLeast(0)
                                selectedQuality = labels[(current - 1 + labels.size) % labels.size]
                            } else {
                                qualityMenuExpanded = true
                                revealControls()
                            }
                            true
                        }

                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (qualityMenuExpanded) {
                                val labels = qualityOptions.map { it.label }
                                val current = labels.indexOf(selectedQuality).coerceAtLeast(0)
                                selectedQuality = labels[(current + 1) % labels.size]
                            } else {
                                togglePlayback()
                            }
                            true
                        }

                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BUTTON_A -> {
                            if (qualityMenuExpanded) applyQuality(selectedQuality)
                            else togglePlayback()
                            true
                        }

                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                        KeyEvent.KEYCODE_SPACE -> {
                            qualityMenuExpanded = false
                            togglePlayback()
                            true
                        }

                        KeyEvent.KEYCODE_MEDIA_PLAY -> {
                            exoPlayer?.play()
                            revealControls()
                            true
                        }

                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            exoPlayer?.pause()
                            revealControls()
                            true
                        }

                        KeyEvent.KEYCODE_BACK -> {
                            if (qualityMenuExpanded) {
                                qualityMenuExpanded = false
                                revealControls()
                                true
                            } else false
                        }

                        else -> {
                            revealControls()
                            false
                        }
                    }
                }
            }
            .focusable()
    ) {
        exoPlayer?.let { player ->
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        this.player = player
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShutterBackgroundColor(android.graphics.Color.BLACK)
                        setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                        isFocusable = false
                        isFocusableInTouchMode = false
                    }
                },
                update = { view ->
                    if (view.player !== player) view.player = player
                }
            )
        }

        val isBuffering = loading ||
            playbackState == Player.STATE_BUFFERING ||
            playbackState == Player.STATE_IDLE && playerError == null

        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(42.dp),
                color = Color.White,
                strokeWidth = 3.dp
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && playerError == null,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 22.dp, end = 26.dp)
                ) {
                    Surface(
                        onClick = {
                            qualityMenuExpanded = true
                            selectedQuality = selectedQuality.takeIf { q ->
                                qualityOptions.any { it.label == q }
                            } ?: "Авто"
                            revealControls()
                        },
                        color = Color(0xB8202020),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(24.dp)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 17.dp, vertical = 11.dp),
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
                                fontSize = 14.sp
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
                        qualityOptions.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        option.label,
                                        color = if (option.label == selectedQuality)
                                            Color(0xFFFF7A24) else Color.Unspecified
                                    )
                                },
                                onClick = { applyQuality(option.label) },
                                enabled = option.label == "Авто" ||
                                    option.trackGroup != null
                            )
                        }
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(106.dp)
                        .border(2.dp, Color.White.copy(alpha = 0.72f), CircleShape),
                    shape = CircleShape,
                    color = Color(0x77000000),
                    onClick = { togglePlayback() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying)
                                Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Пауза" else "Продолжить",
                            tint = Color.White,
                            modifier = Modifier.size(48.dp)
                        )
                    }
                }
            }
        }

        if (playerError != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xD9000000), RoundedCornerShape(14.dp))
                    .padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = playerError ?: "",
                    color = Color.White,
                    fontSize = 16.sp
                )
                Surface(
                    onClick = {
                        exoPlayer?.release()
                        exoPlayer = null
                        trackSelector = null
                        currentTracks = null
                        playerError = null
                        loading = true
                        // Recreate resolver/player on the same screen.
                        controlsVisible = true
                    },
                    color = Color(0xFFFF5A00),
                    shape = RoundedCornerShape(9.dp)
                ) {
                    Text(
                        "Повторить",
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
