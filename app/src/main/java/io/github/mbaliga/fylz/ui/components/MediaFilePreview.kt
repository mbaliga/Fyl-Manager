package io.github.mbaliga.fylz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import io.github.mbaliga.fylz.model.FileEntry
import androidx.annotation.OptIn as AndroidOptIn
import androidx.media3.common.util.UnstableApi
import io.github.mbaliga.fylz.preview.FileFormatDescriptor

// AspectRatioFrameLayout.RESIZE_MODE_FIT is one of Media3's UnstableApi-annotated surfaces --
// stable in practice (it's been part of ExoPlayer/Media3's UI module for years) but formally
// opt-in, so its usage must be explicitly acknowledged rather than silently allowed.
@AndroidOptIn(UnstableApi::class)
@Composable
fun MediaFilePreview(
    entry: FileEntry,
    descriptor: FileFormatDescriptor,
    modifier: Modifier = Modifier,
    /** In the quick-preview card: edge-to-edge video, no letterbox bars, and our own slim controls. */
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    val reportAspect = LocalPreviewAspect.current
    var error by remember(entry.uri) { mutableStateOf<String?>(null) }
    var ready by remember(entry.uri) { mutableStateOf(false) }
    val player = remember(entry.uri) {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(MediaItem.Builder().setUri(entry.uri).setMimeType(entry.mimeType).build())
            playWhenReady = false
            prepare()
        }
    }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                ready = playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    reportAspect(videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height)
                }
            }

            override fun onPlayerError(playbackError: PlaybackException) {
                error = playbackError.message ?: "The device cannot decode this media file."
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    val failure = error
    if (failure != null) {
        UniversalInspectorPreview(
            entry = entry,
            descriptor = descriptor,
            modifier = modifier,
            warning = failure,
        )
        return
    }

    Box(modifier, contentAlignment = Alignment.Center) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    this.player = player
                    useController = !embedded
                    // Embedded: fill the card (it takes the video's own shape, so nothing is cropped
                    // in practice); otherwise fit with bars as before.
                    resizeMode = if (embedded) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    contentDescription = "Media preview for ${entry.name}"
                }
            },
            update = { it.player = player },
        )
        if (embedded && entry.mimeType.startsWith("audio/")) {
            Box(Modifier.fillMaxSize().background(Color(0xFF1B1517)), contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.AudioFile, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(72.dp))
            }
        }
        if (!ready) CircularProgressIndicator()
        if (embedded) MediaControls(player, Modifier.align(Alignment.BottomCenter))
        if (entry.sizeBytes == 0L) {
            Text(
                "Empty media file",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The slim controls from the quick-preview mockup: a scrubber on the left and, on the right, a
 * dark pill with back, play/pause and forward. Over a gradient that fades up from the bottom
 * edge only, so the picture itself is never dimmed.
 */
@Composable
private fun MediaControls(player: Player, modifier: Modifier = Modifier) {
    var playing by remember(player) { mutableStateOf(player.isPlaying) }
    var position by remember(player) { mutableLongStateOf(player.currentPosition) }
    var duration by remember(player) { mutableLongStateOf(player.duration.coerceAtLeast(0L)) }
    var scrubbing by remember(player) { mutableStateOf(false) }
    var scrubTo by remember(player) { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            if (!scrubbing) {
                position = player.currentPosition
                duration = player.duration.coerceAtLeast(0L)
            }
            delay(250)
        }
    }

    Box(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f))))
            .padding(start = 16.dp, end = 12.dp, top = 40.dp, bottom = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Slider(
                value = if (scrubbing) scrubTo else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onValueChange = { scrubbing = true; scrubTo = it },
                onValueChangeFinished = {
                    if (duration > 0) player.seekTo((scrubTo * duration).toLong())
                    scrubbing = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.35f),
                ),
                modifier = Modifier.weight(1f).semantics { contentDescription = "Seek" },
            )
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xB3211517)).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { player.seekTo((player.currentPosition - 10_000L).coerceAtLeast(0L)) }) {
                    Icon(Icons.Filled.Replay10, contentDescription = "Back 10 seconds", tint = Color.White)
                }
                IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = Color.White,
                    )
                }
                IconButton(onClick = { player.seekTo((player.currentPosition + 10_000L).coerceAtMost(player.duration.coerceAtLeast(0L))) }) {
                    Icon(Icons.Filled.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White)
                }
            }
        }
    }
}
