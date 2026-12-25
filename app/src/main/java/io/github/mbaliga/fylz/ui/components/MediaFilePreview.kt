package io.github.mbaliga.fylz.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.height
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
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
    /** Skip to the neighbouring video or track in the folder; null where there is none. */
    onPrevious: (() -> Unit)? = null,
    onNext: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val reportAspect = LocalPreviewAspect.current
    var error by remember(entry.uri) { mutableStateOf<String?>(null) }
    var ready by remember(entry.uri) { mutableStateOf(false) }
    val player = remember(entry.uri) {
        ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(MediaItem.Builder().setUri(entry.uri).setMimeType(entry.mimeType).build())
            // In the preview card a video or track starts at once, as in any player.
            playWhenReady = embedded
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
        if (embedded) MediaControls(player, onPrevious, onNext, Modifier.align(Alignment.BottomCenter))
        if (entry.sizeBytes == 0L) {
            Text(
                "Empty media file",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * The controls from the quick-preview mockup: a thin scrubber with a large white thumb on the
 * left and, on the right, a dark rounded pill with skip-previous, play/pause and skip-next. A
 * gradient fades up from the bottom edge only, so the picture itself is never dimmed.
 *
 * Skip moves to the neighbouring video or track in the folder; with none before it, skip-previous
 * restarts the current one.
 */
@Composable
private fun MediaControls(player: Player, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?, modifier: Modifier = Modifier) {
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
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.5f))))
            .padding(start = 18.dp, end = 14.dp, top = 56.dp, bottom = 16.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ScrubBar(
                fraction = if (scrubbing) scrubTo else if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f,
                onScrub = { scrubbing = true; scrubTo = it },
                onScrubEnd = {
                    if (duration > 0) player.seekTo((it * duration).toLong())
                    scrubbing = false
                },
                modifier = Modifier.weight(1f).semantics { contentDescription = "Seek" },
            )
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(Color(0xF23A2A2C)).padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(onClick = { if (onPrevious != null) onPrevious() else player.seekTo(0L) }) {
                    Icon(Icons.Filled.SkipPrevious, contentDescription = if (onPrevious != null) "Previous" else "Restart", tint = Color.White)
                }
                IconButton(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
                    Icon(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = Color.White,
                    )
                }
                IconButton(onClick = { onNext?.invoke() }, enabled = onNext != null) {
                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White.copy(alpha = if (onNext != null) 1f else 0.35f))
                }
            }
        }
    }
}

/** A hairline track with a large white round thumb, tap or drag to seek (the mockup's slider). */
@Composable
private fun ScrubBar(fraction: Float, onScrub: (Float) -> Unit, onScrubEnd: (Float) -> Unit, modifier: Modifier = Modifier) {
    var widthPx by remember { mutableIntStateOf(1) }
    val onScrubNow by rememberUpdatedState(onScrub)
    val onEndNow by rememberUpdatedState(onScrubEnd)
    Box(
        modifier
            .height(40.dp)
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val f = (offset.x / widthPx).coerceIn(0f, 1f)
                    onScrubNow(f); onEndNow(f)
                }
            }
            .pointerInput(Unit) {
                var current = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset -> current = (offset.x / widthPx).coerceIn(0f, 1f); onScrubNow(current) },
                    onDragEnd = { onEndNow(current) },
                    onDragCancel = { onEndNow(current) },
                ) { change, _ ->
                    change.consume()
                    current = (change.position.x / widthPx).coerceIn(0f, 1f)
                    onScrubNow(current)
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = 13.dp.toPx()
            val centre = size.height / 2f
            val x = radius + fraction.coerceIn(0f, 1f) * (size.width - 2f * radius)
            val track = 2.dp.toPx()
            drawLine(Color.White.copy(alpha = 0.38f), Offset(0f, centre), Offset(size.width, centre), strokeWidth = track, cap = StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.75f), Offset(0f, centre), Offset(x, centre), strokeWidth = track, cap = StrokeCap.Round)
            drawCircle(Color.White, radius, Offset(x, centre))
        }
    }
}
