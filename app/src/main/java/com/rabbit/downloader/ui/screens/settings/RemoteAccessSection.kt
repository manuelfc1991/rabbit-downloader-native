package com.rabbit.downloader.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens
import com.rabbit.downloader.ui.viewmodels.SettingsSection
import com.rabbit.downloader.ui.viewmodels.SettingsUiState
import com.rabbit.downloader.ui.viewmodels.SettingsViewModel

@Composable
fun RemoteAccessSection(
    context: Context,
    uiState: SettingsUiState,
    viewModel: SettingsViewModel,
    showAdvanced: Boolean
) {
    SettingsCategory(
        title = "Remote Access",
        headingColor = MaterialTheme.colorScheme.primary,
        onReset = { viewModel.resetSection(SettingsSection.REMOTE_ACCESS) },
        showReset = viewModel.isSectionModified(SettingsSection.REMOTE_ACCESS, uiState)
    ) {
        Column(modifier = Modifier.padding(SettingsUiTokens.rowPaddingHorizontal)) {
            if (showAdvanced) {
                SettingSwitchItem(
                    title = "Console",
                    description = "Enable the experimental web console for advanced monitoring.",
                    checked = uiState.advancedDashboardEnabled,
                    onCheckedChange = { viewModel.updateAdvancedDashboardEnabled(it) }
                )
            }
            SettingSwitchItem(
                title = "Enable Remote Access",
                description = "Allow control via Web UI using the RPC secret provided below. Works best with Aria2 browser extensions.",
                checked = uiState.remoteEnabled,
                onCheckedChange = { viewModel.updateRemoteEnabled(it) }
            )
            if (uiState.remoteEnabled) {
                var revealSecret by rememberSaveable { mutableStateOf(false) }
                Spacer(modifier = Modifier.height(AppSpacing.lg))
                OutlinedTextField(
                    value = uiState.rpcToken,
                    onValueChange = { viewModel.updateRpcToken(it) },
                    label = { Text("RPC Secret/Token") },
                    supportingText = { Text("Used for Web UI authentication. Keep this private.") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    visualTransformation = if (revealSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { revealSecret = !revealSecret }) {
                            Icon(
                                imageVector = if (revealSecret) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (revealSecret) "Hide secret" else "Reveal secret"
                            )
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                Spacer(modifier = Modifier.height(AppSpacing.lg))
                val secret = uiState.rpcToken
                val encodedSecret = android.util.Base64.encodeToString(secret.toByteArray(), android.util.Base64.NO_WRAP)
                @Suppress("SpellCheckingInspection")
                val ariaNgUrl = "http://ariang.mayswind.net/latest/#!/settings/rpc/set/http/${uiState.localIp}/6800/jsonrpc/$encodedSecret"

                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    OutlinedCard(colors = CardDefaults.outlinedCardColors(containerColor = Color.Transparent)) {
                        Column(modifier = Modifier.padding(AppSpacing.md)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Connection Details", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                IconButton(onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val details = "Host IP: ${uiState.localIp}\nPort: 6800\nSecret: $secret"
                                    val clip = ClipData.newPlainText("Connection Details", details)
                                    clipboard.setPrimaryClip(clip)
                                    Toast.makeText(context, "Details Copied", Toast.LENGTH_SHORT).show()
                                }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy All", modifier = Modifier.size(16.dp))
                                }
                            }
                            Spacer(modifier = Modifier.height(AppSpacing.xs))
                            Text("Host IP: ${uiState.localIp}", style = MaterialTheme.typography.bodySmall)
                            Text("Port: 6800", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                        Button(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("AriaNg Web UI", ariaNgUrl)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Link Copied! Open in Browser", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Copy Web UI Link", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }

                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("RPC Secret", secret)
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "Secret Copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Copy Secret")
                        }
                    }

                    Text(
                        text = "Note: Web UI requires both devices to be on the same Wi-Fi.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
