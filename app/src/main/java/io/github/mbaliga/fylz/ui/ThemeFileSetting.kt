package io.github.mbaliga.fylz.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mbaliga.fylz.ui.theme.ThemeColors
import io.github.mbaliga.fylz.ui.theme.ThemeFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What came out of the file the person picked. */
private sealed interface Picked {
    data class Theme(val theme: ThemeFile, val text: String) : Picked
    data class Problem(val reason: String) : Picked
}

/**
 * Settings, Appearance: colours from a theme file.
 *
 * A file is never put on straight away. Its name, both halves and its whole text are shown first,
 * and it is used only after "Use it".
 */
@Composable
internal fun ThemeFileSetting(active: ThemeFile?, onUse: (json: String) -> Unit, onRemove: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var picked by remember { mutableStateOf<Picked?>(null) }
    // Any type: a .json file arrives as application/json, text/plain or octet-stream depending on who serves it.
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { picked = readTheme(context, uri) }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button) { picker.launch(arrayOf("*/*")) }
            .padding(vertical = 12.dp),
    ) {
        Text(if (active == null) "Theme file" else "Theme file: ${active.name}", style = MaterialTheme.typography.bodyLarge)
        Text(
            if (active == null) "Colours from a file. One made for Fotoz or Runout works too."
            else "Tap to choose another.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    if (active != null) {
        Text(
            "Back to Fylz's own colours",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onRemove).padding(vertical = 12.dp),
        )
    }

    when (val p = picked) {
        null -> Unit
        is Picked.Problem -> AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text("Fylz can't use this file") },
            text = { Text(p.reason) },
            confirmButton = { TextButton(onClick = { picked = null }) { Text("Close") } },
        )
        is Picked.Theme -> AlertDialog(
            onDismissRequest = { picked = null },
            title = { Text(p.theme.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Swatches(p.theme.light)
                    Swatches(p.theme.dark)
                    if (p.theme.hardToRead) Text("Some text may be hard to read in these colours.")
                    Text(
                        p.text,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        softWrap = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState()),
                    )
                }
            },
            confirmButton = { TextButton(onClick = { onUse(p.text); picked = null }) { Text("Use it") } },
            dismissButton = { TextButton(onClick = { picked = null }) { Text("Cancel") } },
        )
    }
}

/** One half's eight colours, side by side. The text below lists them, so screen readers skip this. */
@Composable
private fun Swatches(colors: ThemeColors) {
    Row(Modifier.fillMaxWidth().height(28.dp).clearAndSetSemantics {}) {
        listOf(
            colors.background, colors.surface, colors.surfaceVariant, colors.onBackground,
            colors.onSurface, colors.primary, colors.secondary, colors.tertiary,
        ).forEach { Box(Modifier.weight(1f).height(28.dp).background(Color(it))) }
    }
}

private suspend fun readTheme(context: Context, uri: Uri): Picked = withContext(Dispatchers.IO) {
    val text = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            // One byte past the limit is enough to know it is too large.
            val bytes = ByteArray(ThemeFile.MAX_BYTES + 1)
            var size = 0
            while (size < bytes.size) {
                val n = input.read(bytes, size, bytes.size - size)
                if (n < 0) break
                size += n
            }
            String(bytes, 0, size, Charsets.UTF_8).removePrefix("\uFEFF") to size
        }
    }.getOrNull()
    when {
        text == null -> Picked.Problem("The file couldn't be opened.")
        text.second > ThemeFile.MAX_BYTES -> Picked.Problem("It is too large to be a theme file.")
        else -> when (val result = ThemeFile.parse(text.first)) {
            is ThemeFile.Result.Valid -> Picked.Theme(result.theme, text.first)
            is ThemeFile.Result.Invalid -> Picked.Problem(result.reason)
        }
    }
}
