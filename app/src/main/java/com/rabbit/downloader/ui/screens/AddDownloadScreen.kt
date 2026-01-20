@file:Suppress("SpellCheckingInspection")
package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import coil.compose.AsyncImage
import com.rabbit.downloader.ui.viewmodels.AddDownloadViewModel
import com.rabbit.downloader.R
import com.rabbit.downloader.util.PolicyValidator

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddDownloadScreen(navController: NavController, initialUrl: String? = null) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val viewModel: AddDownloadViewModel = viewModel(
        factory = AddDownloadViewModel.Factory(application)
    )

    var text by remember { mutableStateOf(initialUrl ?: "") }
    val isFetching by viewModel.isFetching.collectAsState()
    val metadata by viewModel.metadata.collectAsState()
    val extractedName by viewModel.extractedName.collectAsState()
    val isSequential by viewModel.isSequential.collectAsState()
    val selectedFormatType by viewModel.selectedFormatType.collectAsState()
    
    var selectedQuality by remember { mutableStateOf("Best") }
    var showAdvancedFormats by remember { mutableStateOf(false) }
    val error by viewModel.error.collectAsState()

    // Auto-detect video sites to trigger metadata fetch
    LaunchedEffect(text) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@LaunchedEffect
        
        viewModel.onUrlChanged(trimmed)

        // Block restricted domains first
        if (PolicyValidator.isRestricted(trimmed)) {
            // Error is handled inside ViewModel's fetchMetadata/onUrlChanged if needed, 
            // but let's make it consistent.
            return@LaunchedEffect
        }
        
        val isPotentialVideo = trimmed.startsWith("http") && 
            !trimmed.contains(".torrent", ignoreCase = true) && 
            !trimmed.contains(".magnet", ignoreCase = true) && 
            !trimmed.startsWith("magnet:") &&
            !trimmed.endsWith(".zip", ignoreCase = true) &&
            !trimmed.endsWith(".rar", ignoreCase = true) &&
            !trimmed.endsWith(".7z", ignoreCase = true) &&
            !trimmed.endsWith(".iso", ignoreCase = true) &&
            !trimmed.endsWith(".apk", ignoreCase = true) &&
            !trimmed.endsWith(".exe", ignoreCase = true)
            
        if (isPotentialVideo) {
            viewModel.fetchMetadata(trimmed)
        }
    }

    // Default selection when metadata arrives
    LaunchedEffect(metadata) {
        metadata?.let {
            selectedQuality = "Best"
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp)
                .wrapContentHeight(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(6.dp)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 16.dp)
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.Start
            ) {
                Text(
                    text = "New Download",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                Spacer(modifier = Modifier.height(24.dp))

                // Paste Field Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { 
                            text = it 
                            viewModel.onUrlChanged(it)
                        },
                        placeholder = { Text("Paste Link Here", color = MaterialTheme.colorScheme.outline) },
                        modifier = Modifier.weight(1f),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = MaterialTheme.colorScheme.onSurface,
                            unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant
                        ),
                        shape = RoundedCornerShape(8.dp),
                        singleLine = true
                    )
                    
                    Spacer(modifier = Modifier.width(12.dp))
                    

                    IconButton(
                        onClick = {
                            val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            clipboard.primaryClip?.getItemAt(0)?.text?.let { 
                                text = it.toString()
                                viewModel.onUrlChanged(it.toString())
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPaste,
                            contentDescription = "Paste",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Sequential Checkbox
                if (!PolicyValidator.isRestricted(text.trim())) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { viewModel.updateSequential(!isSequential) }
                    ) {
                        Checkbox(
                            checked = isSequential,
                            onCheckedChange = { viewModel.updateSequential(it) },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary,
                                uncheckedColor = MaterialTheme.colorScheme.outline
                            )
                        )
                        Text(
                            text = "Sequential Download",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }

                // Video Metadata / Options
                if (isFetching) {
                    Spacer(modifier = Modifier.height(16.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (error != null && !isFetching) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = error!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                if ((metadata != null || (extractedName != null && !isFetching)) && !PolicyValidator.isRestricted(text.trim())) {
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    // Thumbnail and Title Preview
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        metadata?.thumbnail?.let { url ->
                            AsyncImage(
                                model = url,
                                contentDescription = "Thumbnail",
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(180.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                        
                        Text(
                            text = metadata?.title ?: extractedName ?: "Unknown Title",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                    
                    // Format & Quality Selection (Only for media)
                    val isMedia = metadata?.duration != null || 
                                 metadata?.formats?.any { it.resolution != null || it.abr != null } == true
                    
                    if (isMedia) {
                        Text("Media Type", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Video", "Audio").forEach { type ->
                                FilterChip(
                                    selected = selectedFormatType == type,
                                    onClick = { viewModel.updateFormatType(type) },
                                    label = { Text(type) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        borderColor = MaterialTheme.colorScheme.outline,
                                        selectedBorderColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Quality Selection
                        Text("Preferred Quality", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        val qualities = if (selectedFormatType == "Video") {
                            listOf("Best", "1080p", "720p", "480p", "360p")
                        } else {
                            listOf("Best", "320k", "256k", "192k", "128k")
                        }
                        
                        FlowRow(
                            mainAxisSpacing = 8.dp,
                            crossAxisSpacing = 4.dp
                        ) {
                            qualities.forEach { quality ->
                                FilterChip(
                                    selected = selectedQuality == quality,
                                    onClick = { selectedQuality = quality },
                                    label = { Text(quality) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        borderColor = MaterialTheme.colorScheme.outline,
                                        selectedBorderColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }
                        
                        
                        // Filter formats based on selected type
                        val formats = metadata?.formats ?: emptyList()
                        val filteredFormats = if (selectedFormatType == "Video") {
                            formats.filter { it.resolution != null && it.abr == null }
                                .distinctBy { it.resolution }
                                .sortedByDescending { 
                                    it.resolution?.substringBefore("x")?.toIntOrNull() ?: 0 
                                }
                        } else {
                            formats.filter { it.abr != null }
                                .distinctBy { it.abr }
                                .sortedByDescending { it.abr ?: 0f }
                        }

                        if (filteredFormats.isNotEmpty()) {
                            // Advanced Formats Toggle
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showAdvancedFormats = !showAdvancedFormats }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = if (showAdvancedFormats) "Hide specific formats" else "Show specific formats (Advanced)",
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }

                        // Available Formats Section
                        if (showAdvancedFormats && filteredFormats.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(16.dp))
                            
                            Text(
                                "Available Formats",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            
                            Spacer(modifier = Modifier.height(8.dp))
                                
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp))
                                    .padding(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                filteredFormats.take(10).forEach { format ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(6.dp))
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = if (selectedFormatType == "Video") {
                                                    format.resolution ?: "Unknown"
                                                } else {
                                                    "${format.abr?.toInt() ?: 0}kbps"
                                                },
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            
                                            val sizeText = format.filesize?.let { size ->
                                                when {
                                                    size > 1_000_000_000 -> "%.2f GB".format(java.util.Locale.US, size / 1_000_000_000.0)
                                                    size > 1_000_000 -> "%.2f MB".format(java.util.Locale.US, size / 1_000_000.0)
                                                    else -> "%.2f KB".format(java.util.Locale.US, size / 1_000.0)
                                                }
                                            } ?: "Size unknown"
                                            
                                            Text(
                                                text = "${format.ext.uppercase()} • $sizeText",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        
                                        Button(
                                            onClick = {
                                                viewModel.addDownload(
                                                    url = text.trim(),
                                                    isVideo = true,
                                                    selectedFormat = format.formatId,
                                                    selectedQuality = null,
                                                    isSequential = isSequential
                                                )
                                                navController.popBackStack()
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                            ),
                                            shape = RoundedCornerShape(8.dp),
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                                        ) {
                                            Text("Download", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                
                                if (filteredFormats.size > 10) {
                                    Text(
                                        text = "+ ${filteredFormats.size - 10} more formats",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))

                // Action Buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { navController.popBackStack() }) {
                        Text("CANCEL", color = MaterialTheme.colorScheme.primary)
                    }
                    
                    Spacer(modifier = Modifier.width(16.dp))
                    
                    Button(
                        onClick = {
                            val trimmed = text.trim()
                            if (trimmed.isNotBlank()) {
                                if (PolicyValidator.isRestricted(trimmed)) {
                                    // Let validation happen in VM to show error
                                    viewModel.addDownload(trimmed)
                                    return@Button
                                }
                                val isVideo = metadata != null
                                viewModel.addDownload(
                                    url = trimmed,
                                    isVideo = isVideo,
                                    selectedFormat = if (selectedFormatType == "Audio") "bestaudio" else null,
                                    selectedQuality = selectedQuality,
                                    isSequential = isSequential
                                )
                                navController.popBackStack()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.height(48.dp).width(100.dp)
                    ) {
                        Text("START", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
fun FlowRow(
    mainAxisSpacing: androidx.compose.ui.unit.Dp,
    crossAxisSpacing: androidx.compose.ui.unit.Dp,
    content: @Composable () -> Unit
) {
    androidx.compose.ui.layout.Layout(content) { measurables, constraints ->
        val xPositions = mutableListOf<Int>()
        val yPositions = mutableListOf<Int>()
        val widths = mutableListOf<Int>()
        val heights = mutableListOf<Int>()
        
        var currentX = 0
        var currentY = 0
        var maxRowHeight = 0
        
        val placeables = measurables.map { measurable ->
            val placeable = measurable.measure(constraints)
            
            if (currentX + placeable.width > constraints.maxWidth) {
                currentX = 0
                currentY += maxRowHeight + crossAxisSpacing.roundToPx()
                maxRowHeight = 0
            }
            
            xPositions.add(currentX)
            yPositions.add(currentY)
            widths.add(placeable.width)
            heights.add(placeable.height)
            
            currentX += placeable.width + mainAxisSpacing.roundToPx()
            maxRowHeight = maxOf(maxRowHeight, placeable.height)
            
            placeable
        }
        
        layout(constraints.maxWidth, currentY + maxRowHeight) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative(xPositions[index], yPositions[index])
            }
        }
    }
}
