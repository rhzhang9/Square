package dev.lelonio.square.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.lelonio.square.R
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** List the files shipped in this APK and load only the selected text, off the UI thread. */
@Composable
internal fun BundledLicencesDialog(onClose: () -> Unit) {
    val assets = LocalContext.current.assets
    var selected by remember { mutableStateOf<String?>(null) }
    val file = selected
    AlertDialog(
        onDismissRequest = { if (file == null) onClose() else selected = null },
        title = {
            Text(file ?: stringResource(R.string.hw_licence_list), style = MaterialTheme.typography.titleMedium)
        },
        text = {
            key(file) {
                val rows by produceState<List<String>?>(null, assets) {
                    value = withContext(Dispatchers.IO) {
                        try {
                            if (file == null) {
                                assets.list("licenses").orEmpty()
                                    .filter { it.endsWith(".txt", ignoreCase = true) && '/' !in it && '\\' !in it }
                                    .sortedWith(String.CASE_INSENSITIVE_ORDER)
                            } else {
                                // The only source of file names is the filtered list above.
                                assets.open("licenses/$file").bufferedReader().useLines { lines ->
                                    lines.chunked(12).map { it.joinToString("\n") }.toList()
                                }
                            }
                        } catch (_: IOException) {
                            emptyList()
                        }
                    }
                }
                val content = rows
                when {
                    content == null -> CircularProgressIndicator()
                    content.isEmpty() -> Text(stringResource(R.string.hw_licence_unavailable))
                    else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp)) {
                        items(content) { row ->
                            if (file == null) {
                                Text(
                                    row,
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable { selected = row }
                                        .padding(vertical = 14.dp),
                                )
                            } else {
                                Text(row, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (file != null) {
                TextButton(onClick = { selected = null }) { Text(stringResource(R.string.back)) }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.close)) }
        },
    )
}
