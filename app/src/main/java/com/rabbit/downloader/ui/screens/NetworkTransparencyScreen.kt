package com.rabbit.downloader.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.navigation.NavController
import com.rabbit.downloader.ui.theme.AppSpacing
import com.rabbit.downloader.ui.theme.SettingsUiTokens

private data class PermissionAuditItem(
    val label: String,
    val permission: String?,
    val purpose: String
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkTransparencyScreen(navController: NavController) {
    val context = LocalContext.current
    val items = listOf(
        PermissionAuditItem(
            label = "Internet Access",
            permission = Manifest.permission.INTERNET,
            purpose = "Required for downloads, metadata fetch, tracker communication, and remote control."
        ),
        PermissionAuditItem(
            label = "Network State",
            permission = Manifest.permission.ACCESS_NETWORK_STATE,
            purpose = "Used to pause/resume intelligently on Wi-Fi/mobile and detect offline state."
        ),
        PermissionAuditItem(
            label = "Notifications",
            permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) Manifest.permission.POST_NOTIFICATIONS else null,
            purpose = "Shows progress, pause/resume actions, completion, and failure alerts."
        ),
        PermissionAuditItem(
            label = "Media Access (Optional)",
            permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED else Manifest.permission.READ_EXTERNAL_STORAGE,
            purpose = "Optional on Android 14+: lets you grant selected media access from system picker flows."
        )
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Network Transparency") },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = { navController.popBackStack() }) {
                        androidx.compose.material3.Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = SettingsUiTokens.listHorizontalPadding),
            contentPadding = PaddingValues(top = AppSpacing.md, bottom = AppSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md)
        ) {
            item {
                Text(
                    text = "This screen shows what permissions are used and why. You can review or revoke them in system settings at any time.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            items.forEach { item ->
                item {
                    val granted = item.permission == null || ContextCompat.checkSelfPermission(
                        context,
                        item.permission
                    ) == PackageManager.PERMISSION_GRANTED

                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AppSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(item.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    if (granted) "Granted" else "Not Granted",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                                )
                            }
                            Text(
                                item.purpose,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                data = "package:${context.packageName}".toUri()
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Open App Permission Settings")
                }
            }
        }
    }
}
