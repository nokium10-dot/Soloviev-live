package tv.soloviev.liveplayer

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        immersive()
        setContent { MaterialTheme { LivePlayerScreen() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }
}

@Composable
private fun LivePlayerScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("live_player", 0) }
    var url by remember { mutableStateOf(prefs.getString("url", "").orEmpty()) }
    var editUrl by remember { mutableStateOf(url) }
    var showUrlEditor by remember { mutableStateOf(url.isBlank()) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var selector by remember { mutableStateOf<DefaultTrackSelector?>(null) }
    var tracks by remember { mutableStateOf<Tracks?>(null) }
    var playing by remember { mutableStateOf(false) }
    var buffering by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var quality by remember { mutableStateOf("Авто") }
    var retry by remember { mutableIntStateOf(0) }

    val qualities = remember(tracks) {
        buildList {
            add("Авто")
            tracks?.groups?.filter { it.type == C.TRACK_TYPE_VIDEO }?.forEach { group ->
                for (i in 0 until group.length) {
                    if (group.isTrackSupported(i)) {
                        val h = group.getTrackFormat(i).height
                        if (h > 0) add("${h}p")
                    }
                }
            }
        }.distinct().sortedByDescending { it.removeSuffix("p").toIntOrNull() ?: Int.MAX_VALUE }
    }

    fun startStream(address: String) {
        val clean = address.trim()
        if (!clean.startsWith("https://") && !clean.startsWith("http://")) {
            error = "Укажи прямую ссылку на HLS-поток (.m3u8)"
            return
        }
        url = clean
        prefs.edit().putString("url", clean).apply()
        showUrlEditor = false
        error = null
        retry++
    }

    LaunchedEffect(url, retry) {
        if (url.isBlank()) return@LaunchedEffect
        player?.release()
        val ts = DefaultTrackSelector(context)
        val p = ExoPlayer.Builder(context).setTrackSelector(ts).build()
        selector = ts
        player = p
        p.setMediaItem(MediaItem.Builder().setUri(url).setMimeType("application/x-mpegURL").build())
        p.prepare()
        p.playWhenReady = true
    }

    DisposableEffect(player) {
        val p = player
        if (p == null) onDispose { } else {
            val listener = object : Player.Listener {
                override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                override fun onPlaybackStateChanged(state: Int) {
                    buffering = state == Player.STATE_BUFFERING
                }
                override fun onTracksChanged(value: Tracks) { tracks = value }
                override fun onPlayerError(exception: PlaybackException) {
                    error = "Поток временно недоступен. Повторное подключение…"
                }
            }
            p.addListener(listener)
            onDispose { p.removeListener(listener); p.release() }
        }
    }

    LaunchedEffect(error, player) {
        if (error != null && url.isNotBlank()) {
            delay(4_000)
            if (error != null) retry++
        }
    }

    fun chooseQuality(label: String) {
        quality = label
        val ts = selector ?: return
        if (label == "Авто") {
            ts.parameters = ts.buildUponParameters().clearOverridesOfType(C.TRACK_TYPE_VIDEO).build()
        } else {
            val target = label.removeSuffix("p").toIntOrNull() ?: return
            val group = tracks?.groups?.firstOrNull { it.type == C.TRACK_TYPE_VIDEO } ?: return
            val index = (0 until group.length).firstOrNull {
                group.getTrackFormat(it).height == target && group.isTrackSupported(it)
            } ?: return
            ts.parameters = ts.buildUponParameters()
                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(group.mediaTrackGroup, index))
                .build()
        }
        menu = false
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        player?.let { active ->
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { PlayerView(it).apply {
                    player = active
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                } },
                update = { if (it.player !== active) it.player = active }
            )
        }

        if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)

        if (!showUrlEditor && error == null) {
            Surface(
                modifier = Modifier.align(Alignment.Center).size(88.dp)
                    .border(2.dp, Color.White.copy(alpha = .7f), CircleShape),
                shape = CircleShape,
                color = Color(0x88000000),
                onClick = { if (playing) player?.pause() else player?.play() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Пауза или воспроизведение",
                        tint = Color.White, modifier = Modifier.size(42.dp))
                }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(20.dp)) {
                Surface(onClick = { menu = true }, color = Color(0xCC222222),
                    shape = RoundedCornerShape(22.dp)) {
                    Row(Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Tune, null, tint = Color.White)
                        Text(quality, color = Color.White, fontSize = 14.sp)
                    }
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    qualities.forEach { option ->
                        DropdownMenuItem(text = { Text(option) }, onClick = { chooseQuality(option) })
                    }
                }
            }
        }

        if (showUrlEditor || error != null) {
            Column(
                Modifier.align(Alignment.Center).padding(20.dp)
                    .background(Color(0xE8202020), RoundedCornerShape(18.dp))
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Live Player", color = Color.White, fontSize = 22.sp)
                Text(error ?: "Вставь прямую ссылку на разрешённый HLS-поток (.m3u8)",
                    color = Color.LightGray, fontSize = 14.sp)
                OutlinedTextField(value = editUrl, onValueChange = { editUrl = it },
                    label = { Text("URL потока") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { startStream(editUrl) }) { Text("Запустить") }
                    if (url.isNotBlank()) Button(onClick = {
                        error = null
                        showUrlEditor = false
                        retry++
                    }) { Text("Повторить") }
                }
            }
        }
    }
}
