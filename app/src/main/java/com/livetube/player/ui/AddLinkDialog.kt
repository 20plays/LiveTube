package com.livetube.player.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.livetube.player.R
import com.livetube.player.extractor.Link
import com.livetube.player.extractor.Links
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * One box for any link. Its button says what will happen: channels and playlists are saved, videos
 * and audio links are played, and a video copied from inside a playlist offers both.
 *
 * [onOpen] does the work and throws if it can't; the dialog stays open to show why.
 */
@Composable
fun AddLinkDialog(
    initialText: String,
    onOpen: suspend (Link) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initialText) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboard.current
    val focus = remember { FocusRequester() }

    val link = remember(text) { Links.parse(text) }
    val unknownLink = stringResource(R.string.add_link_unknown)

    fun open(target: Link?) {
        if (busy) return
        if (target == null) {
            error = unknownLink
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                onOpen(target)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.userMessage()
            } finally {
                busy = false
            }
        }
    }

    LaunchedEffect(Unit) { if (initialText.isEmpty()) focus.requestFocus() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_link)) },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.add_link_hint)) },
                    supportingText = { Text(error ?: stringResource(R.string.add_link_help)) },
                    isError = error != null,
                    enabled = !busy,
                    singleLine = true,
                    trailingIcon = {
                        AppIconButton(
                            R.drawable.ic_paste,
                            stringResource(R.string.paste),
                            enabled = !busy,
                            onClick = {
                                scope.launch {
                                    val clip = clipboard.getClipEntry()?.clipData
                                    clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.let {
                                        text = it.toString()
                                        error = null
                                    }
                                }
                            },
                        )
                    },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { open(link) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                )
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        },
        confirmButton = {
            val playlistUrl = (link as? Link.Video)?.playlistUrl
            if (playlistUrl != null) {
                TextButton({ open(Link.Playlist(playlistUrl)) }, enabled = !busy) {
                    Text(stringResource(R.string.action_save_playlist))
                }
            }
            TextButton({ open(link) }, enabled = !busy && text.isNotBlank()) {
                Text(
                    stringResource(
                        when {
                            playlistUrl != null -> R.string.action_play_video
                            link is Link.Video || link is Link.Media -> R.string.action_play
                            else -> R.string.action_save
                        },
                    ),
                )
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
