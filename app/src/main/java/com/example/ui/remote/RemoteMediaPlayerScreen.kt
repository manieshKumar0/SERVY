package com.example.ui.remote

import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.components.servyTvFocus
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.R
import com.example.network.RemoteFileEntry
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.ServyAmber
import com.example.ui.theme.Steel900
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private data class TrackChoice(
    val group: Tracks.Group,
    val trackIndex: Int,
    val label: String,
    val selected: Boolean,
    val type: Int,
)

@OptIn(UnstableApi::class)
@Composable
fun RemoteMediaPlayerScreen(
    target: RemoteMediaPlayTarget,
    onBack: () -> Unit,
    onPlayNext: (RemoteFileEntry) -> Unit,
    onSaveProgress: (deviceId: String, path: String, size: Long, fileName: String, positionSec: Double, durationSec: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current

    var isBuffering by remember(target.streamUrl) { mutableStateOf(true) }
    var playerError by remember(target.streamUrl) { mutableStateOf<String?>(null) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    var showTracksDialog by remember { mutableStateOf(false) }
    var showResumeHint by remember(target.streamUrl) { mutableStateOf(target.resumePositionSec >= 5.0) }
    var currentTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var upNextDismissed by remember(target.streamUrl) { mutableStateOf(false) }
    var showUpNextCard by remember(target.streamUrl) { mutableStateOf(false) }
    var remainingSecForUpNext by remember(target.streamUrl) { mutableIntStateOf(0) }
    var remoteHudText by remember { mutableStateOf<String?>(null) }
    var remoteHudToken by remember { mutableIntStateOf(0) }

    val nextEpisode = remember(target.file.path, target.queue) {
        val idx = target.queue.indexOfFirst { it.path == target.file.path }
        if (idx >= 0 && idx + 1 < target.queue.size) target.queue[idx + 1] else null
    }

    val exoPlayer = remember(target.streamUrl) {
        val renderersFactory = DefaultRenderersFactory(context).apply {
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
        }
        val dataSourceFactory = OkHttpDataSource.Factory(target.okHttpClient)
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
    }

    fun persistProgressSnapshot() {
        if (target.file.mediaKind != "VIDEO") return
        val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
        val durMs = exoPlayer.duration
        if (durMs != C.TIME_UNSET && durMs > 0L) {
            onSaveProgress(
                target.deviceId,
                target.file.path,
                target.file.size,
                target.file.name,
                posMs / 1000.0,
                durMs / 1000.0,
            )
        }
    }

    BackHandler {
        persistProgressSnapshot()
        onBack()
    }

    DisposableEffect(exoPlayer, target.streamUrl) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
                if (playbackState == Player.STATE_READY) {
                    playerError = null
                }
                if (playbackState == Player.STATE_ENDED) {
                    persistProgressSnapshot()
                    if (nextEpisode != null && !upNextDismissed) {
                        onPlayNext(nextEpisode)
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    persistProgressSnapshot()
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                currentTracks = tracks
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                playerError = error.localizedMessage ?: "Unable to play media stream"
            }
        }
        exoPlayer.addListener(listener)
        exoPlayer.setMediaItem(MediaItem.fromUri(target.streamUrl))
        if (target.resumePositionSec >= 5.0) {
            exoPlayer.seekTo((target.resumePositionSec * 1000.0).toLong())
        }
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true

        onDispose {
            persistProgressSnapshot()
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, target.streamUrl) {
        var tick = 0
        while (isActive) {
            delay(1_000L)
            tick++
            val posMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val durMs = exoPlayer.duration
            if (durMs != C.TIME_UNSET && durMs > 40_000L && nextEpisode != null && !upNextDismissed) {
                val remMs = durMs - posMs
                if (remMs in 1L..30_000L) {
                    remainingSecForUpNext = ((remMs + 999L) / 1000L).toInt()
                    showUpNextCard = true
                } else {
                    showUpNextCard = false
                }
            } else {
                showUpNextCard = false
            }
            if (tick % 10 == 0 && exoPlayer.isPlaying) {
                persistProgressSnapshot()
            }
            if (showResumeHint && tick >= 8) {
                showResumeHint = false
            }
        }
    }

    LaunchedEffect(remoteHudToken) {
        if (remoteHudToken > 0) {
            delay(1_100L)
            remoteHudText = null
        }
    }

    fun showRemoteHud(label: String) {
        remoteHudText = label
        remoteHudToken++
    }

    Surface(
        color = Color(0xFF090A0D),
        contentColor = Color.White,
        modifier = modifier
            .fillMaxSize()
            .onPreviewKeyEvent { keyEvent ->
                if (showTracksDialog || keyEvent.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (keyEvent.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_LEFT,
                    android.view.KeyEvent.KEYCODE_MEDIA_REWIND,
                    -> {
                        val nextPos = (exoPlayer.currentPosition - 10_000L).coerceAtLeast(0L)
                        exoPlayer.seekTo(nextPos)
                        showRemoteHud("−10s")
                        true
                    }
                    android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
                    android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                    -> {
                        val dur = exoPlayer.duration
                        val rawNext = exoPlayer.currentPosition + 10_000L
                        val nextPos = if (dur != C.TIME_UNSET && dur > 0L) rawNext.coerceAtMost(dur) else rawNext
                        exoPlayer.seekTo(nextPos)
                        showRemoteHud("+10s")
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                    android.view.KeyEvent.KEYCODE_SPACE,
                    -> {
                        val willPlay = !exoPlayer.isPlaying
                        exoPlayer.playWhenReady = willPlay
                        showRemoteHud(if (willPlay) "Playing" else "Paused")
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        exoPlayer.playWhenReady = true
                        showRemoteHud("Playing")
                        true
                    }
                    android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        exoPlayer.playWhenReady = false
                        showRemoteHud("Paused")
                        true
                    }
                    else -> false
                }
            }
            .testTag("remote_media_player_screen"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        player = exoPlayer
                        useController = true
                        setShowNextButton(false)
                        setShowPreviousButton(false)
                        this.resizeMode = resizeMode
                        keepScreenOn = true
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    view.resizeMode = resizeMode
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Subtle top cinema gradient header
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xD9090A0D), Color(0x66090A0D), Color.Transparent),
                        ),
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(
                        onClick = {
                            persistProgressSnapshot()
                            onBack()
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .servyTvFocus(shape = CircleShape)
                            .testTag("player_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = Color.White,
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = target.file.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${target.deviceName} · Media3 FFmpeg",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFBDC3CC),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Surface(
                        onClick = {
                            val nextSpeed = when {
                                playbackSpeed < 0.9f -> 1.0f
                                playbackSpeed < 1.15f -> 1.25f
                                playbackSpeed < 1.4f -> 1.5f
                                playbackSpeed < 1.9f -> 2.0f
                                else -> 0.75f
                            }
                            playbackSpeed = nextSpeed
                            exoPlayer.setPlaybackSpeed(nextSpeed)
                        },
                        shape = CircleShape,
                        color = Color(0x661C2026),
                        border = BorderStroke(1.dp, Color(0x44FFFFFF)),
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .servyTvFocus(shape = CircleShape)
                            .testTag("player_speed_button"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Speed,
                                contentDescription = stringResource(R.string.cd_playback_speed),
                                tint = ServyAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = String.format(Locale.US, "%.2gx", playbackSpeed).replace(".00", ""),
                                fontFamily = JetBrainsMonoFamily,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }

                    IconButton(
                        onClick = { showTracksDialog = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .servyTvFocus(shape = CircleShape)
                            .testTag("player_tracks_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Subtitles,
                            contentDescription = stringResource(R.string.cd_tracks_dialog),
                            tint = Color.White,
                        )
                    }

                    IconButton(
                        onClick = {
                            resizeMode = if (resizeMode == AspectRatioFrameLayout.RESIZE_MODE_FIT) {
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                            } else {
                                AspectRatioFrameLayout.RESIZE_MODE_FIT
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .servyTvFocus(shape = CircleShape)
                            .testTag("player_aspect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AspectRatio,
                            contentDescription = stringResource(R.string.cd_aspect_ratio),
                            tint = Color.White,
                        )
                    }
                }
            }

            // TV remote seek / playback feedback HUD pill
            AnimatedVisibility(
                visible = remoteHudText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("player_tv_hud_badge"),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xCC161920),
                    border = BorderStroke(1.dp, ServyAmber.copy(alpha = 0.85f)),
                ) {
                    Text(
                        text = remoteHudText.orEmpty(),
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }
            }

            // Resumed indicator pill
            AnimatedVisibility(
                visible = showResumeHint && target.resumePositionSec >= 5.0,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 20.dp, top = 74.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color(0xCC161920),
                    border = BorderStroke(1.dp, ServyAmber.copy(alpha = 0.7f)),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Resumed ${formatDurationSec(target.resumePositionSec)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                        )
                        TextButton(
                            onClick = {
                                exoPlayer.seekTo(0L)
                                showResumeHint = false
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Replay,
                                contentDescription = null,
                                tint = ServyAmber,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("From 0:00", color = ServyAmber)
                        }
                    }
                }
            }

            if (isBuffering && playerError == null) {
                CircularProgressIndicator(
                    color = ServyAmber,
                    modifier = Modifier.align(Alignment.Center),
                )
            }

            playerError?.let { err ->
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = Steel900.copy(alpha = 0.94f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = "Playback Error",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFD5D9E0),
                        )
                        Button(
                            onClick = {
                                playerError = null
                                isBuffering = true
                                exoPlayer.prepare()
                                exoPlayer.playWhenReady = true
                            },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }

            // Last-30s Next Episode Card
            AnimatedVisibility(
                visible = showUpNextCard && nextEpisode != null && playerError == null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 20.dp, bottom = 84.dp),
            ) {
                nextEpisode?.let { nextEp ->
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = Color(0xEB15181E),
                        border = BorderStroke(1.dp, ServyAmber.copy(alpha = 0.8f)),
                        modifier = Modifier.testTag("player_up_next_card"),
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(16.dp)
                                .fillMaxWidth(0.75f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "UP NEXT IN ${remainingSecForUpNext}s",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = ServyAmber,
                                )
                                IconButton(
                                    onClick = { upNextDismissed = true },
                                    modifier = Modifier.minimumInteractiveComponentSize(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.action_cancel),
                                        tint = Color(0xFFBDC3CC),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Text(
                                text = nextEp.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { upNextDismissed = true },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("Cancel", color = Color.White)
                                }
                                Button(
                                    onClick = {
                                        persistProgressSnapshot()
                                        onPlayNext(nextEp)
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = ServyAmber,
                                        contentColor = Color.Black,
                                    ),
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Icon(Icons.Filled.SkipNext, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Play Now")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showTracksDialog) {
        val choices = remember(currentTracks) {
            buildList {
                for (group in currentTracks.groups) {
                    val type = group.type
                    if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) continue
                    val mg = group.mediaTrackGroup
                    for (i in 0 until mg.length) {
                        val fmt = mg.getFormat(i)
                        val lang = fmt.language?.uppercase(Locale.US)?.takeIf { it != "UND" }
                        val labelPart = fmt.label?.takeIf { it.isNotBlank() }
                        val codec = fmt.sampleMimeType?.substringAfter('/')?.uppercase(Locale.US)
                        val label = listOfNotNull(
                            if (type == C.TRACK_TYPE_AUDIO) "Audio" else "Subtitle",
                            labelPart,
                            lang,
                            codec,
                        ).joinToString(" · ")
                        add(
                            TrackChoice(
                                group = group,
                                trackIndex = i,
                                label = label,
                                selected = group.isTrackSelected(i),
                                type = type,
                            )
                        )
                    }
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showTracksDialog = false },
            title = { Text("Audio & Subtitles") },
            text = {
                if (choices.isEmpty()) {
                    Text("No alternate audio or subtitle tracks found in this stream.")
                } else {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(choices) { choice ->
                            Surface(
                                shape = MaterialTheme.shapes.medium,
                                color = if (choice.selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clickable {
                                        val params = exoPlayer.trackSelectionParameters.buildUpon()
                                            .setOverrideForType(
                                                TrackSelectionOverride(choice.group.mediaTrackGroup, choice.trackIndex)
                                            )
                                            .build()
                                        exoPlayer.trackSelectionParameters = params
                                        showTracksDialog = false
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (choice.type == C.TRACK_TYPE_AUDIO) Icons.Outlined.Audiotrack else Icons.Filled.Subtitles,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Text(
                                        text = choice.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (choice.selected) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showTracksDialog = false },
                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                ) {
                    Text("Close")
                }
            },
        )
    }
}

internal fun formatDurationSec(seconds: Double): String {
    val total = seconds.toLong().coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%d:%02d", m, s)
    }
}
