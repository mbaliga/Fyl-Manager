package io.github.mbaliga.fylz.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mbaliga.fylz.model.EntryKind
import io.github.mbaliga.fylz.model.FileEntry

/** The card's shape limits: the picture's own shape is used within these. */
private const val MIN_ASPECT = 0.55f
private const val MAX_ASPECT = 1.7f
private const val DEFAULT_ASPECT = 0.78f

/**
 * The quick preview, as a popup card (after the mockup): the file fills the card edge to edge, a
 * grabber and the name sit at the top-left with round icon buttons at the top-right, and nothing
 * else covers the picture. Over a picture or video the top strip is a soft gradient and the media
 * controls (see `MediaFilePreview`) sit on a gradient at the bottom edge only; over anything else the
 * strip is a plain bar. The card takes the shape of the picture it holds, so there are no black bars.
 *
 * It is dismissed by the close button, Back, a tap on the dimmed area outside it, or a swipe down on
 * its top strip.
 */
@Composable
fun QuickPreviewCard(
    entry: FileEntry,
    selected: Boolean,
    editable: Boolean,
    editing: Boolean,
    onToggleEdit: () -> Unit,
    onSave: () -> Unit,
    onOpen: () -> Unit,
    onToggleSelect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    /** A folder: the open button goes into it instead of handing it to another app. */
    isFolder: Boolean = false,
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onClose)
    val overMedia = entry.kind == EntryKind.IMAGE || entry.kind == EntryKind.VIDEO || entry.kind == EntryKind.AUDIO
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)) }

    Box(
        modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f * appear.value))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            var aspect by remember(entry.uri) { mutableFloatStateOf(DEFAULT_ASPECT) }
            val maxW = minOf(maxWidth, 560.dp)
            val maxH = maxHeight * 0.9f
            var w = maxW
            var h = w / aspect
            if (h > maxH) { h = maxH; w = h * aspect }
            val shape = RoundedCornerShape(28.dp)
            val scheme = MaterialTheme.colorScheme

            Box(
                Modifier
                    .size(w, h)
                    .graphicsLayer {
                        val s = 0.9f + 0.1f * appear.value
                        scaleX = s; scaleY = s; alpha = appear.value
                    }
                    .shadow(16.dp, shape)
                    .clip(shape)
                    .background(if (overMedia) Color.Black else scheme.surface)
                    // A tap on the card must not fall through to the dimmed area and close it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
            ) {
                CompositionLocalProvider(LocalPreviewAspect provides { a -> aspect = a.coerceIn(MIN_ASPECT, MAX_ASPECT) }) {
                    content()
                }

                // ---- top strip: grabber, name, round action buttons
                var drag by remember { mutableFloatStateOf(0f) }
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(
                            if (overMedia) Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent))
                            else Brush.verticalGradient(listOf(scheme.surfaceContainerHigh, scheme.surfaceContainerHigh)),
                        )
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = { drag = 0f },
                                onDragCancel = { drag = 0f },
                            ) { _, dy ->
                                drag += dy
                                if (drag > 90.dp.toPx()) { drag = 0f; onClose() }
                            }
                        }
                        .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = if (overMedia) 18.dp else 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(width = 40.dp, height = 4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(if (overMedia) Color.White.copy(alpha = 0.7f) else scheme.outlineVariant),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            entry.name,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (overMedia) Color.White else scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (editable) {
                                RoundAction(
                                    if (editing) Icons.Outlined.Visibility else Icons.Outlined.Edit,
                                    if (editing) "Back to preview" else "Edit", overMedia, onToggleEdit,
                                )
                                if (editing) RoundAction(Icons.Outlined.Save, "Save", overMedia, onSave)
                            }
                            RoundAction(
                                if (isFolder) Icons.Outlined.FolderOpen else Icons.Outlined.OpenInNew,
                                if (isFolder) "Open folder" else "Open with another app", overMedia, onOpen,
                            )
                            RoundAction(
                                if (selected) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
                                if (selected) "Remove from selection" else "Add to selection",
                                overMedia, onToggleSelect, highlighted = selected,
                            )
                            RoundAction(Icons.Outlined.Close, "Close preview", overMedia, onClose)
                        }
                    }
                }
            }
        }
    }
}

/** A round icon button: pale over a picture, tonal over a plain bar. Always an icon, never a word. */
@Composable
private fun RoundAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    overMedia: Boolean,
    onClick: () -> Unit,
    highlighted: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val container = when {
        highlighted -> scheme.primaryContainer
        overMedia -> Color.White.copy(alpha = 0.88f)
        else -> scheme.surfaceVariant
    }
    val tint = when {
        highlighted -> scheme.onPrimaryContainer
        overMedia -> Color(0xFF211517)
        else -> scheme.onSurfaceVariant
    }
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(container)
            .clickable(onClick = onClick)
            .semantics { contentDescription = label; role = Role.Button },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
    }
}
