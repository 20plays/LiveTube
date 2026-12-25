package com.livetube.player.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.livetube.player.R
import com.livetube.player.util.Settings

private val VIDEO_HEIGHTS = listOf(360, 480, 720, 1080)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: Settings,
    onAudioOnly: (Boolean) -> Unit,
    onAutoNext: (Boolean) -> Unit,
    onMaxVideoHeight: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        SettingsContent(settings, onAudioOnly, onAutoNext, onMaxVideoHeight)
    }
}

@Composable
fun SettingsContent(
    settings: Settings,
    onAudioOnly: (Boolean) -> Unit,
    onAutoNext: (Boolean) -> Unit,
    onMaxVideoHeight: (Int) -> Unit,
) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 16.dp),
    ) {
        Text(
            stringResource(R.string.settings),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        SwitchRow(
            stringResource(R.string.audio_only),
            stringResource(R.string.audio_only_summary),
            settings.audioOnly,
            onAudioOnly,
        )
        SwitchRow(
            stringResource(R.string.auto_next),
            stringResource(R.string.auto_next_summary),
            settings.autoNext,
            onAutoNext,
        )
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text(
                    stringResource(R.string.video_quality),
                    style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                    stringResource(R.string.video_quality_summary),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                VIDEO_HEIGHTS.forEachIndexed { index, height ->
                    SegmentedButton(
                        selected = settings.maxVideoHeight == height,
                        onClick = { onMaxVideoHeight(height) },
                        shape = SegmentedButtonDefaults.itemShape(index, VIDEO_HEIGHTS.size),
                        icon = {},
                    ) { Text(stringResource(R.string.video_quality_value, height)) }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    ListItem(
        checked = checked,
        onCheckedChange = onChange,
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked, onCheckedChange = null) },
        // The switch already shows the state; the row doesn't need to light up as well.
        colors = ListItemDefaults.colors(
            containerColor = Color.Transparent,
            selectedContainerColor = Color.Transparent,
            selectedContentColor = MaterialTheme.colorScheme.onSurface,
            selectedSupportingContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
    ) { Text(title) }
}
