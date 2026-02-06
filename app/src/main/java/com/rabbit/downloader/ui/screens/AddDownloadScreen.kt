@file:Suppress("SpellCheckingInspection")
package com.rabbit.downloader.ui.screens

import android.app.Application
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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
import com.rabbit.downloader.util.PolicyValidator
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.*
import androidx.compose.animation.core.*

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
    val startImmediately by viewModel.startImmediately.collectAsState()
    val selectedFormatType by viewModel.selectedFormatType.collectAsState()
    
    var selectedQuality by remember { mutableStateOf("Best") }
    val error by viewModel.error.collectAsState()

    val premiumGradient = Brush.verticalGradient(
        colors = listOf(
            MaterialTheme.colorScheme.surface,
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            MaterialTheme.colorScheme.background
        )
    )

    LaunchedEffect(text) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@LaunchedEffect
        viewModel.onUrlChanged(trimmed)
        
        if (PolicyValidator.isRestricted(trimmed)) return@LaunchedEffect

        val isPotentialVideo = trimmed.startsWith("http") && 
            !trimmed.contains(".torrent", ignoreCase = true) && 
            !trimmed.startsWith("magnet:")
            
        if (isPotentialVideo) {
            viewModel.fetchMetadata(trimmed)
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { 
                    Text(
                        "Add Download", 
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                    ) 
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(premiumGradient)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Link Input Section
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(8.dp, RoundedCornerShape(24.dp)),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Resource URL",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
                        )
                        
                        OutlinedTextField(
                            value = text,
                            onValueChange = { 
                                text = it 
                                viewModel.onUrlChanged(it)
                            },
                            placeholder = { Text("Paste link here...", color = MaterialTheme.colorScheme.outline) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            trailingIcon = {
                                IconButton(
                                    onClick = {
                                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.primaryClip?.getItemAt(0)?.text?.let { 
                                            text = it.toString()
                                            viewModel.onUrlChanged(it.toString())
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.ContentPaste, contentDescription = "Paste", tint = MaterialTheme.colorScheme.primary)
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
                            )
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Metadata Preview (Animated)
                AnimatedVisibility(
                    visible = metadata != null || extractedName != null || isFetching,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    PreviewSection(
                        isFetching = isFetching,
                        metadata = metadata,
                        extractedName = extractedName,
                        error = error
                    )
                }

                Spacer(modifier = Modifier.height(32.dp))

                // Strategy Section
                Text(
                    "Download Settings",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.align(Alignment.Start).padding(start = 4.dp, bottom = 12.dp)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    OptionCard(
                        modifier = Modifier.weight(1f),
                        title = "Execution",
                        subtitle = if (startImmediately) "Instant magic" else "On hold",
                        icon = if (startImmediately) Icons.Default.Bolt else Icons.Default.Timer,
                        isSelected = startImmediately,
                        activeColor = MaterialTheme.colorScheme.primary,
                        onClick = { viewModel.updateStartImmediately(!startImmediately) }
                    )

                    OptionCard(
                        modifier = Modifier.weight(1f),
                        title = "Order",
                        subtitle = if (isSequential) "Smart sequence" else "Parallel burst",
                        icon = Icons.Default.Layers,
                        isSelected = isSequential,
                        activeColor = MaterialTheme.colorScheme.secondary,
                        onClick = { viewModel.updateSequential(!isSequential) }
                    )
                }

                Spacer(modifier = Modifier.height(40.dp))

                // Footer Actions
                Button(
                    onClick = {
                        val trimmed = text.trim()
                        if (trimmed.isNotBlank()) {
                            val isVideo = metadata != null
                            viewModel.addDownload(
                                url = trimmed,
                                isVideo = isVideo,
                                selectedFormat = if (selectedFormatType == "Audio") "bestaudio" else null,
                                selectedQuality = selectedQuality,
                                isSequential = isSequential,
                                startImmediately = startImmediately
                            )
                            navController.popBackStack()
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .shadow(12.dp, RoundedCornerShape(32.dp)),
                    shape = RoundedCornerShape(32.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        if (startImmediately) "START DOWNLOAD" else "ADD TO QUEUE",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.2.sp
                        )
                    )
                }
                
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun PreviewSection(
    isFetching: Boolean,
    metadata: com.rabbit.downloader.VideoMetadata?,
    extractedName: String?,
    error: String?
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (isFetching) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Text("Fetching resource details...", style = MaterialTheme.typography.bodyMedium)
                }
            } else if (error != null) {
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            } else {
                Column {
                    metadata?.thumbnail?.let { url ->
                        AsyncImage(
                            model = url,
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(200.dp)
                                .clip(RoundedCornerShape(16.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                    
                    Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            metadata?.title ?: extractedName ?: "Unknown Resource",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            metadata?.duration?.let { 
                                val mins = it / 60
                                val secs = it % 60
                                "Duration: ${mins}m ${secs}s"
                            } ?: "Generic Resource",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun OptionCard(
    modifier: Modifier = Modifier,
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isSelected: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(if (isSelected) 1.05f else 1f)
    
    Surface(
        modifier = modifier
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = if (isSelected) activeColor.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            1.dp, 
            if (isSelected) activeColor.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f)
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) activeColor else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                title, 
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (isSelected) activeColor else MaterialTheme.colorScheme.onSurface
            )
            Text(
                subtitle, 
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
