package io.github.mbaliga.fylz.ui.components

import androidx.compose.runtime.compositionLocalOf

/**
 * How a preview tells the card around it what shape its picture is (width / height), so the
 * quick-preview card can take the picture's shape instead of letterboxing it with black bars.
 * The default does nothing, so previews work unchanged outside the card.
 */
val LocalPreviewAspect = compositionLocalOf<(Float) -> Unit> { {} }
