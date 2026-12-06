package com.manihq.docmind.feature.common

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.manihq.docmind.domain.model.AiProviderType

/** Asked before any document content is sent to a remote AI provider. */
@Composable
fun ConsentDialog(provider: AiProviderType, onAllow: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Outlined.CloudUpload, contentDescription = null) },
        title = { Text("Send excerpts to ${provider.label}?") },
        text = {
            Text(
                "To generate this, DocMind sends your request and relevant excerpts of the document (not the original file) to ${provider.label}. " +
                    "You can turn this off in Settings at any time, or switch to the offline demo.",
            )
        },
        confirmButton = { TextButton(onClick = onAllow) { Text("Allow") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
    )
}
