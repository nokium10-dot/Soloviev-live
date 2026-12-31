package tv.rentv.live

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.ui.draw.border
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private const val REN_TV_STREAM = "https://ad-hls-rentv.cdnvideo.ru/ren/smil:ren.smil/playlist.m3u8"

private data class QualityOption(
    val label: String,
    val trackGroup: TrackGroup? = null,
    val trackIndex: Int? = null
)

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

    val exoPlayer = remember {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("Mozilla/5.0 (Linux; Android TV) REN-TV-Live-Box/1.4")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)

        val mediaSourceFactory = HlsMediaSource.Factory(httpFactory)

        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                volume = 1f
                setMediaItem(
                    MediaItem.Builder()
                        .setUri(REN_TV_STREAM)
                        .setMimeType("application/x-mpegURL")
                        .build()
                )
                prepare()
                playWhenReady = true
            }
    }

    var playbackState by remember { mutableIntStateOf(exoPlayer.playbackState) }
    var isPlaying by remember { mutableStateOf(exoPlayer.isPlaying) }
    var playerError by remember { mutableStateOf<String?>(null) }
    var currentTracks by remember { mutableStateOf(exoPlayer.currentTracks) }
    var controlsVisible by remember { mutableStateOf(true) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    var selectedQualityIndex by remember { mutableIntStateOf(0) }
    var interactionToken by remember { mutableIntStateOf(0) }

    val qualityOptions = remember(currentTracks) {
        val options = mutableListOf(QualityOption("Авто"))
        currentTracks.groups
            .filter { it.type == C.TRACK_TYPE_VIDEO }
            .forEach { group ->
                for (index in 0 until group.length) {
                    if (!group.isTrackSupported(index)) continue
                    val format = group.getTrackFormat(index)
                    if (format.height > 0) {
                        options += QualityOption(
                            label = format.height.toString() + "p",
                            trackGroup = group.mediaTrackGroup,
                            trackIndex = index
                        )
                    }
                }
            }
        val manual = options
            .filter { it.label != "Авто" }
            .distinctBy { it.label }
            .sortedByDescending { it.label.removeSuffix("p").toIntOrNull() ?: 0 }
        listOf(QualityOption("Авто")) + manual
    }

    fun revealControls() {
        controlsVisible = true
        interactionToken++
    }

    fun applyQuality(index: Int) {
        selectedQualityIndex = index.coerceIn(0, qualityOptions.lastIndex)
        val option = qualityOptions[selectedQualityIndex]
        val builder = exoPlayer.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)

        if (option.trackGroup != null && option.trackIndex != null) {
            builder.addOverride(
                TrackSelectionOverride(
                    option.trackGroup,
                    listOf(option.trackIndex)
                )
            )
        }

        exoPlayer.trackSelectionParameters = builder.build()
        qualityMenuExpanded = false
        revealControls()
    }

    fun togglePlayback() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
        revealControls()
    }

    DisposableEffect(exoPlayer) {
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
                selectedQualityIndex = selectedQualityIndex.coerceIn(0, qualityOptions.lastIndex.coerceAtLeast(0))
            }

            override fun onPlayerError(error: PlaybackException) {
                playerError = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                        "Нет соединения с потоком"
                    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED ->
                        "Источник эфира вернул некорректный плейлист"
                    else -> "Не удалось запустить трансляцию"
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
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
                                selectedQualityIndex =
                                    (selectedQualityIndex - 1 + qualityOptions.size) % qualityOptions.size
                            } else {
                                qualityMenuExpanded = true
                                revealControls()
                            }
                            true
                        }

                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            if (qualityMenuExpanded) {
                                selectedQualityIndex = (selectedQualityIndex + 1) % qualityOptions.size
                            } else {
                                togglePlayback()
                            }
                            true
                        }

                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_BUTTON_A -> {
                            if (qualityMenuExpanded) applyQuality(selectedQualityIndex)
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
                            exoPlayer.play()
                            revealControls()
                            true
                        }

                        KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                            exoPlayer.pause()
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
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    player = exoPlayer
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    isFocusable = false
                    isFocusableInTouchMode = false
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
            }
        )

        val isBuffering = playbackState == Player.STATE_BUFFERING ||
            playbackState == Player.STATE_IDLE && playerError == null

        if (isBuffering && playerError == null) {
            CircularProgressIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(42.dp),
                color = Color.White,
                strokeWidth = 3.dp
            )
        }

        AnimatedVisibility(
            visible = controlsVisible,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 22.dp, end = 26.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        Surface(
                            onClick = {
                                selectedQualityIndex = selectedQualityIndex.coerceIn(
                                    0, qualityOptions.lastIndex.coerceAtLeast(0)
                                )
                                qualityMenuExpanded = true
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
                                    text = qualityOptions.getOrNull(selectedQualityIndex)?.label ?: "Авто",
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
                            qualityOptions.forEachIndexed { index, option ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            option.label,
                                            color = if (index == selectedQualityIndex)
                                                Color(0xFFFF7A24) else Color.Unspecified
                                        )
                                    },
                                    onClick = { applyQuality(index) }
                                )
                            }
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
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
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
                        playerError = null
                        exoPlayer.prepare()
                        exoPlayer.play()
                        revealControls()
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
