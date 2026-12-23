package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.device.WakeWordServiceState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WakeWordCard(
    wakeState: WakeWordServiceState,
    flexibleMatch: Boolean,
    onToggleService: (Boolean) -> Unit,
    onSavePhrase: (String) -> Unit,
    onFlexibleMatchChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var phraseInput by rememberSaveable { mutableStateOf(wakeState.wakePhrase) }
    var pendingEnableAfterPermission by remember { mutableStateOf(false) }

    LaunchedEffect(wakeState.wakePhrase) {
        if (phraseInput.isBlank()) {
            phraseInput = wakeState.wakePhrase
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        if (pendingEnableAfterPermission) {
            pendingEnableAfterPermission = false
            onToggleService(true)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            if (needsNotif) {
                pendingEnableAfterPermission = true
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                onToggleService(true)
            }
        } else {
            pendingEnableAfterPermission = false
        }
    }

    val handleToggle: (Boolean) -> Unit = { enable ->
        if (!enable) {
            onToggleService(false)
        } else {
            val hasMic = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                val needsNotif = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != PackageManager.PERMISSION_GRANTED
                if (needsNotif) {
                    pendingEnableAfterPermission = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    onToggleService(true)
                }
            }
        }
    }

    val badgeText = when {
        wakeState.isRunning && wakeState.isPaused -> stringResource(id = R.string.wake_word_paused_label)
        wakeState.isRunning -> stringResource(id = R.string.wake_word_active_label)
        else -> stringResource(id = R.string.wake_word_off_label)
    }

    val badgeContainer = when {
        wakeState.isRunning && !wakeState.isPaused -> MaterialTheme.colorScheme.primaryContainer
        wakeState.isRunning && wakeState.isPaused -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }

    val badgeContent = when {
        wakeState.isRunning && !wakeState.isPaused -> MaterialTheme.colorScheme.onPrimaryContainer
        wakeState.isRunning && wakeState.isPaused -> MaterialTheme.colorScheme.onTertiaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            width = if (wakeState.isRunning) 1.5.dp else 1.dp,
            color = if (wakeState.isRunning) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("wake_word_card")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (wakeState.isRunning) Icons.Rounded.GraphicEq else Icons.Rounded.Hearing,
                    contentDescription = null,
                    tint = if (wakeState.isRunning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.wake_word_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            color = badgeContainer,
                            shape = RoundedCornerShape(50.dp)
                        ) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = badgeContent,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = wakeState.statusText.ifBlank {
                            stringResource(id = R.string.wake_word_subtitle)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = wakeState.isRunning,
                    onCheckedChange = handleToggle,
                    modifier = Modifier.testTag("wake_word_toggle_switch")
                )
            }

            if (wakeState.isRunning && wakeState.lastHeard.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Last heard: \"${wakeState.lastHeard}\"",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = phraseInput,
                onValueChange = { phraseInput = it.take(40) },
                label = { Text(stringResource(id = R.string.wake_word_phrase_label)) },
                placeholder = { Text(stringResource(id = R.string.wake_word_phrase_placeholder)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (phraseInput.isNotBlank()) {
                            onSavePhrase(phraseInput.trim())
                        }
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("wake_phrase_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            val presets = listOf("Hey RJ", "Suno RJ", "Hello RJ", "RJ")
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                presets.forEach { preset ->
                    SuggestionChip(
                        onClick = {
                            phraseInput = preset
                            onSavePhrase(preset)
                        },
                        label = { Text(preset, style = MaterialTheme.typography.labelSmall) },
                        modifier = Modifier.testTag("wake_preset_${preset.lowercase().replace(' ', '_')}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = {
                    if (phraseInput.isNotBlank()) {
                        onSavePhrase(phraseInput.trim())
                    }
                },
                enabled = phraseInput.isNotBlank() && phraseInput.trim() != wakeState.wakePhrase,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("save_wake_phrase_button")
            ) {
                Text(stringResource(id = R.string.wake_word_save))
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(id = R.string.wake_word_flexible_title),
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        text = stringResource(id = R.string.wake_word_flexible_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = flexibleMatch,
                    onCheckedChange = onFlexibleMatchChange,
                    modifier = Modifier.testTag("wake_flexible_switch")
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(15.dp)
                )
                Text(
                    text = "Chalte waqt ek ongoing notification dikhta rahega. Jab aap RJ se baat kar rahe ho, background listener apne aap pause ho jata hai.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
