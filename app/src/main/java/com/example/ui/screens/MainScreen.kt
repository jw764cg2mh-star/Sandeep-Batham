package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.ui.text.TextStyle
import com.example.network.LocalHttpServer
import com.example.data.HistoryEntity
import com.example.data.ShareableFile
import com.example.network.NsdHelper
import com.example.ui.theme.*
import com.example.viewmodel.AirBridgeViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(viewModel: AirBridgeViewModel) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    // Observe StateFlows from ViewModel
    val selectedFiles by viewModel.selectedFiles.collectAsStateWithLifecycle()
    val sharedText by viewModel.sharedText.collectAsStateWithLifecycle()
    val nickname by viewModel.nickname.collectAsStateWithLifecycle()
    val isServerRunning by viewModel.isServerRunning.collectAsStateWithLifecycle()
    val serverUrl by viewModel.serverUrl.collectAsStateWithLifecycle()
    val qrCodeBitmap by viewModel.qrCodeBitmap.collectAsStateWithLifecycle()
    val transferProgress by viewModel.transferProgress.collectAsStateWithLifecycle()
    val clientConnected by viewModel.clientConnected.collectAsStateWithLifecycle()
    val discoveredDevices by viewModel.discoveredDevices.collectAsStateWithLifecycle()
    val isDiscovering by viewModel.isDiscovering.collectAsStateWithLifecycle()
    val historyList by viewModel.historyList.collectAsStateWithLifecycle()
    val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
    val deviceNicknames by viewModel.deviceNicknames.collectAsStateWithLifecycle()

    var activeTab by remember { mutableIntStateOf(0) } // 0 = Share, 1 = Discover, 2 = History
    var isEditingNickname by remember { mutableStateOf(false) }
    var tempNickname by remember(nickname) { mutableStateOf(nickname) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addFiles(uris)
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addFiles(uris)
        }
    }

    Scaffold(
        containerColor = BentoBg,
        bottomBar = {
            Card(
                colors = CardDefaults.cardColors(containerColor = BentoLightPurple),
                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                border = BorderStroke(1.dp, BentoBorderLight),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().navigationBarsPadding(),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BentoNavigationBarItem(
                        selected = activeTab == 0,
                        onClick = { activeTab = 0 },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Home,
                                contentDescription = "Home",
                                tint = if (activeTab == 0) BentoDeepPurple else BentoTextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = "Home"
                    )
                    BentoNavigationBarItem(
                        selected = activeTab == 1,
                        onClick = {
                            activeTab = 1
                            viewModel.startNetworkScanning()
                        },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "Scan",
                                tint = if (activeTab == 1) BentoDeepPurple else BentoTextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = "Scan"
                    )
                    BentoNavigationBarItem(
                        selected = activeTab == 2,
                        onClick = { activeTab = 2 },
                        icon = {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "History",
                                tint = if (activeTab == 2) BentoDeepPurple else BentoTextSecondary,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = "History"
                    )
                }
            }
        },
        modifier = Modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // Header Action Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Brand Title Block
                Column {
                    Text(
                        text = viewModel.getStringResource("app_title"),
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = BentoPrimary,
                        letterSpacing = (-0.5).sp
                    )
                    Text(
                        text = viewModel.getStringResource("app_tagline"),
                        fontSize = 12.sp,
                        color = BentoTextSecondary,
                        fontWeight = FontWeight.Medium
                    )
                }
 
                // Top Actions (Language Toggle & Status Icons)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Quick language toggle custom layout
                    Card(
                        colors = CardDefaults.cardColors(containerColor = BentoLightPurple),
                        border = BorderStroke(1.dp, BentoBorderLight),
                        shape = RoundedCornerShape(12.dp),
                        onClick = {
                            viewModel.switchLanguage(if (appLanguage == "en") "hi" else "en")
                        },
                        modifier = Modifier.testTag("language_toggle")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (appLanguage == "en") "🇬🇧 EN" else "🇮🇳 HI",
                                fontSize = 12.sp,
                                color = BentoDeepPurple,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
 
            // Nickname Customization Banner
            Card(
                colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                border = BorderStroke(1.dp, BentoBorder),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = viewModel.getStringResource("device_nickname"),
                            color = BentoTextSecondary,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (isEditingNickname) {
                            OutlinedTextField(
                                value = tempNickname,
                                onValueChange = { tempNickname = it },
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = BentoText),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = BentoPrimary,
                                    unfocusedBorderColor = BentoBorder
                                ),
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        viewModel.updateNickname(tempNickname)
                                        isEditingNickname = false
                                        keyboardController?.hide()
                                    }
                                ),
                                modifier = Modifier
                                    .padding(top = 4.dp)
                                    .fillMaxWidth()
                                    .testTag("nickname_edit_field")
                            )
                        } else {
                            Text(
                                text = nickname,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = BentoText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
 
                    IconButton(
                        onClick = {
                            if (isEditingNickname) {
                                viewModel.updateNickname(tempNickname)
                                isEditingNickname = false
                                keyboardController?.hide()
                            } else {
                                tempNickname = nickname
                                isEditingNickname = true
                            }
                        },
                        modifier = Modifier.testTag("edit_nickname_btn")
                    ) {
                        Icon(
                            imageVector = if (isEditingNickname) Icons.Default.Check else Icons.Default.Edit,
                            contentDescription = "Edit Name",
                            tint = if (isEditingNickname) AirDropGreen else BentoPrimary
                        )
                    }
                }
            }
 
            // Display Tab content with animations
            Box(modifier = Modifier.weight(1f)) {
                when (activeTab) {
                    0 -> ShareTabContent(
                        selectedFiles = selectedFiles,
                        sharedText = sharedText,
                        isServerRunning = isServerRunning,
                        serverUrl = serverUrl,
                        qrCodeBitmap = qrCodeBitmap,
                        transferProgress = transferProgress,
                        clientConnected = clientConnected,
                        filePickerLauncher = { filePickerLauncher.launch("*/*") },
                        photoPickerLauncher = {
                            photoPickerLauncher.launch(
                                androidx.activity.result.PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageAndVideo
                                )
                            )
                        },
                        onRemoveFile = { idx -> viewModel.removeFileAt(idx) },
                        onClearFiles = { viewModel.clearSelectedFiles() },
                        onTextChanged = { viewModel.setSharedText(it) },
                        onStartServer = { viewModel.startTransfer() },
                        onStopServer = { viewModel.stopTransfer() },
                        viewModel = viewModel
                    )
                    1 -> DiscoveryTabContent(
                        discoveredDevices = discoveredDevices,
                        isDiscovering = isDiscovering,
                        onScanStart = { viewModel.startNetworkScanning() },
                        onScanStop = { viewModel.stopNetworkScanning() },
                        viewModel = viewModel,
                        deviceNicknames = deviceNicknames,
                        onAssignNickname = { deviceName, nick -> viewModel.setDeviceNickname(deviceName, nick) }
                    )
                    2 -> HistoryTabContent(
                        historyList = historyList,
                        onClearAll = { viewModel.clearHistory() },
                        onDelete = { id -> viewModel.deleteHistoryItem(id) },
                        viewModel = viewModel
                    )
                }
            }
        }
    }
}

// ----------------------------------------------------
// TABS CONTENT COMPOSABLES
// ----------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShareTabContent(
    selectedFiles: List<ShareableFile>,
    sharedText: String,
    isServerRunning: Boolean,
    serverUrl: String,
    qrCodeBitmap: Bitmap?,
    transferProgress: LocalHttpServer.TransferProgress?,
    clientConnected: Boolean,
    filePickerLauncher: () -> Unit,
    photoPickerLauncher: () -> Unit,
    onRemoveFile: (Int) -> Unit,
    onClearFiles: () -> Unit,
    onTextChanged: (String) -> Unit,
    onStartServer: () -> Unit,
    onStopServer: () -> Unit,
    viewModel: AirBridgeViewModel
) {
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    var showSourceSelector by remember { mutableStateOf(false) }

    if (showSourceSelector) {
        MediaSourceSelectionDialog(
            onDismissRequest = { showSourceSelector = false },
            onPhotosSelected = { photoPickerLauncher() },
            onDocsSelected = { filePickerLauncher() },
            viewModel = viewModel
        )
    }

    if (!isServerRunning) {
        // Preparation Screen (Bento styled File select & Text share)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Bento Discovery Radar (Bento Top)
            Card(
                colors = CardDefaults.cardColors(containerColor = BentoLightPurple),
                shape = RoundedCornerShape(32.dp),
                border = BorderStroke(1.dp, BentoBorderLight),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .padding(vertical = 8.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    RadarPulseCircles()

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .background(BentoAccent, CircleShape)
                                .border(BorderStroke(2.dp, BentoDeepPurple), CircleShape)
                                .clickable { showSourceSelector = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .background(BentoDeepPurple, CircleShape)
                            )
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = viewModel.getStringResource("send_header"),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = BentoDeepPurple,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 16.dp)
                        )
                    }
                }
            }

            // Bento Card: Selected Files Queue (Col-Span 2 in Bento spec)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (selectedFiles.isNotEmpty()) BentoContainer else BentoCardBg
                ),
                border = BorderStroke(1.dp, if (selectedFiles.isNotEmpty()) BentoAccent else BentoBorder),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "QUEUE",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedFiles.isNotEmpty()) BentoDeepPurple.copy(alpha = 0.6f) else BentoTextSecondary,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = if (selectedFiles.isNotEmpty()) {
                                    "${selectedFiles.size} ${if (selectedFiles.size == 1) "file" else "files"} selected"
                                } else {
                                    "No files selected"
                                },
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedFiles.isNotEmpty()) BentoDeepPurple else BentoText
                            )
                        }
                        if (selectedFiles.isNotEmpty()) {
                            TextButton(
                                onClick = onClearFiles,
                                modifier = Modifier.testTag("clear_files_btn")
                            ) {
                                Text(
                                    text = viewModel.getStringResource("clear_all"),
                                    color = Color(0xFFBA1A1A),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    if (selectedFiles.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(90.dp)
                                .background(BentoLightPurple.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                .border(BorderStroke(1.dp, BentoBorderLight), RoundedCornerShape(16.dp))
                                .clickable { showSourceSelector = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Default.Add, contentDescription = "Select", tint = BentoPrimary)
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = viewModel.getStringResource("add_files"),
                                    fontSize = 13.sp,
                                    color = BentoTextSecondary
                                )
                            }
                        }
                    } else {
                        // Display selected files as mini bento nested blocks
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            selectedFiles.forEachIndexed { index, file ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                                    border = BorderStroke(1.dp, BentoBorderLight),
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .background(BentoLightPurple, CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = getFileInitials(file.mimeType),
                                                color = BentoPrimary,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 10.sp
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1.0f)) {
                                            Text(
                                                text = file.name,
                                                fontSize = 13.sp,
                                                color = BentoText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            val megaBytes = String.format("%.2f", file.size.toFloat() / (1024 * 1024))
                                            Text(
                                                text = "$megaBytes MB",
                                                fontSize = 11.sp,
                                                color = BentoTextSecondary
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRemoveFile(index) },
                                            modifier = Modifier
                                                .size(28.dp)
                                                .testTag("remove_file_$index")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Close,
                                                contentDescription = "Remove File",
                                                tint = Color(0xFFBA1A1A),
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(4.dp))

                            OutlinedButton(
                                onClick = { showSourceSelector = true },
                                border = BorderStroke(1.dp, BentoPrimary.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .testTag("add_more_files_btn")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Add", tint = BentoPrimary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = viewModel.getStringResource("add_files"),
                                    color = BentoPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Dual Column Bento Layout (QR and Clipboard side by side)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Left Bento element: Direct QR Info / Quick Action
                Card(
                    colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                    border = BorderStroke(1.dp, BentoBorder),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(180.dp)
                        .clickable { showSourceSelector = true }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(BentoLightPurple, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Share,
                                contentDescription = "Direct QR",
                                tint = BentoPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Direct QR",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = BentoText
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Sharing generates local pairing QR scan",
                                fontSize = 10.sp,
                                color = BentoTextSecondary,
                                lineHeight = 12.sp
                            )
                        }
                    }
                }

                // Right Bento element: Clipboard editor
                Card(
                    colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                    border = BorderStroke(1.dp, BentoBorder),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(180.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .background(BentoLightPurple, RoundedCornerShape(10.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "Clipboard",
                                tint = BentoPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        
                        OutlinedTextField(
                            value = sharedText,
                            onValueChange = onTextChanged,
                            placeholder = {
                                Text(
                                    text = viewModel.getStringResource("text_placeholder"),
                                    fontSize = 11.sp,
                                    color = BentoTextSecondary
                                )
                            },
                            textStyle = TextStyle(color = BentoText, fontSize = 11.sp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = BentoPrimary,
                                unfocusedBorderColor = Color.Transparent,
                                focusedContainerColor = BentoLightPurple,
                                unfocusedContainerColor = BentoBg
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
                                .testTag("shared_text_input")
                        )

                        Text(
                            text = viewModel.getStringResource("share_text"),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = BentoText
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Action: Ignite Transfer local server
            Button(
                onClick = onStartServer,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BentoPrimary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(28.dp),
                enabled = selectedFiles.isNotEmpty() || sharedText.trim().isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .testTag("start_bridge_btn")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = "Start")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = viewModel.getStringResource("start_sharing"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    } else {
        // Server Running - QR Pairing & Active Transfer monitor Screen
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Pulsing Server State Banner (Bento-fied)
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (clientConnected) AirDropGreen.copy(alpha = 0.12f) else BentoContainer
                ),
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, if (clientConnected) AirDropGreen.copy(alpha = 0.4f) else BentoPrimary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .background(if (clientConnected) AirDropGreen else BentoPrimary, CircleShape)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (clientConnected) {
                            viewModel.getStringResource("client_connected")
                        } else {
                            viewModel.getStringResource("client_waiting")
                        },
                        color = BentoDeepPurple,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // QR Code Rendering Block
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, BentoBorder),
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .size(240.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qrCodeBitmap != null) {
                        Image(
                            bitmap = qrCodeBitmap.asImageBitmap(),
                            contentDescription = "QR Code Bridge URL",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        CircularProgressIndicator(color = BentoPrimary)
                    }
                }
            }

            Text(
                text = viewModel.getStringResource("instructions"),
                fontSize = 13.sp,
                color = BentoTextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp)
            )

            // Connection Link box with single tap selection copy
            Card(
                colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, BentoBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
                    .clickable {
                        clipboardManager.setText(AnnotatedString(serverUrl))
                    },
                onClick = {
                    clipboardManager.setText(AnnotatedString(serverUrl))
                }
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Share, contentDescription = "Link", tint = BentoPrimary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = serverUrl,
                        fontSize = 14.sp,
                        color = BentoPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1.0f)
                    )
                    Icon(Icons.Default.Check, contentDescription = "Copy", tint = AirDropGreen, modifier = Modifier.size(16.dp))
                }
            }

            // Client Active Transfer Progress reporting panel (if active)
            AnimatedVisibility(
                visible = transferProgress != null,
                enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                transferProgress?.let { prog ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                        shape = RoundedCornerShape(24.dp),
                        border = BorderStroke(1.dp, BentoBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = prog.fileName,
                                    fontSize = 14.sp,
                                    color = BentoText,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1.0f)
                                )
                                Text(
                                    text = String.format("%.1f%%", prog.progressPercentage),
                                    fontSize = 14.sp,
                                    color = AirDropGreen,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            LinearProgressIndicator(
                                progress = { prog.progressPercentage / 100f },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = BentoPrimary,
                                trackColor = BentoLightPurple,
                            )

                            Spacer(modifier = Modifier.height(12.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val speedMbps = String.format("%.2f", prog.speedBytesPerSec.toFloat() / (1024 * 1024))
                                Text(
                                    text = "${viewModel.getStringResource("transfer_speed")}: $speedMbps MB/s",
                                    fontSize = 12.sp,
                                    color = BentoTextSecondary
                                )

                                if (prog.estimatedSecondsRemaining > 0) {
                                    Text(
                                        text = "${viewModel.getStringResource("transfer_eta")}: ${prog.estimatedSecondsRemaining}s",
                                        fontSize = 12.sp,
                                        color = BentoTextSecondary
                                    )
                                } else {
                                    Text(
                                        text = "${viewModel.getStringResource("transferring")}",
                                        fontSize = 12.sp,
                                        color = BentoTextSecondary,
                                        fontWeight = FontWeight.Light
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Disconnect Server button
            Button(
                onClick = onStopServer,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFBA1A1A),
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("stop_bridge_btn")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Stop")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = viewModel.getStringResource("stop_sharing"),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(40.dp))
        }
    }
}

// ----------------------------------------------------
// NEAREST SCANNING / RECEIVED TAB COMPOSABLE
// ----------------------------------------------------

@Composable
fun DiscoveryTabContent(
    discoveredDevices: List<NsdHelper.DiscoveredDevice>,
    isDiscovering: Boolean,
    onScanStart: () -> Unit,
    onScanStop: () -> Unit,
    viewModel: AirBridgeViewModel,
    deviceNicknames: Map<String, String>,
    onAssignNickname: (String, String) -> Unit
) {
    val context = LocalContext.current
    var deviceToNickname by remember { mutableStateOf<NsdHelper.DiscoveredDevice?>(null) }
    var enteredNickname by remember { mutableStateOf("") }

    if (deviceToNickname != null) {
        AlertDialog(
            onDismissRequest = { deviceToNickname = null },
            title = {
                Text(
                    text = viewModel.getStringResource("assign_nickname"),
                    color = BentoPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = deviceToNickname?.name ?: "",
                        fontSize = 12.sp,
                        color = BentoTextSecondary
                    )
                    OutlinedTextField(
                        value = enteredNickname,
                        onValueChange = { enteredNickname = it },
                        placeholder = { Text(viewModel.getStringResource("enter_nickname")) },
                        singleLine = true,
                        textStyle = TextStyle(color = BentoText),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = BentoPrimary,
                            unfocusedBorderColor = BentoBorder,
                            focusedLabelColor = BentoPrimary,
                            cursorColor = BentoPrimary
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("assign_nickname_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAssignNickname(deviceToNickname!!.name, enteredNickname)
                        deviceToNickname = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = BentoPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(viewModel.getStringResource("save"))
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToNickname = null }) {
                    Text(
                        text = if (viewModel.appLanguage.value == "hi") "रद्द करें" else "Cancel",
                        color = BentoTextSecondary
                    )
                }
            },
            containerColor = BentoCardBg,
            shape = RoundedCornerShape(24.dp)
        )
    }

    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Discovery Radar Section (Bento Top)
        Card(
            colors = CardDefaults.cardColors(containerColor = BentoLightPurple),
            shape = RoundedCornerShape(32.dp),
            border = BorderStroke(1.dp, BentoBorderLight),
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp)
                .padding(vertical = 8.dp)
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                if (isDiscovering) {
                    RadarPulseCircles()
                }
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .background(BentoAccent, CircleShape)
                        .border(BorderStroke(2.dp, BentoDeepPurple), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = BentoDeepPurple,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp, top = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${viewModel.getStringResource("discovered_devices")} (${discoveredDevices.size})",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = BentoText
            )

            Button(
                onClick = { if (isDiscovering) onScanStop() else onScanStart() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isDiscovering) Color(0xFFBA1A1A) else BentoPrimary,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(20.dp),
                modifier = Modifier.testTag("toggle_scanning_btn")
            ) {
                Text(
                    text = if (isDiscovering) {
                        viewModel.getStringResource("stop_scanning")
                    } else {
                        viewModel.getStringResource("scan_network")
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (discoveredDevices.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1.0f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Wifi",
                        tint = BentoAccent.copy(alpha = 0.5f),
                        modifier = Modifier.size(48.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Searching local network...",
                        fontSize = 14.sp,
                        color = BentoTextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1.0f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(discoveredDevices) { device ->
                    val customNick = deviceNicknames[device.name]
                    Card(
                        colors = CardDefaults.cardColors(containerColor = BentoCardBg),
                        border = BorderStroke(1.dp, BentoBorder),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val openUrlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(device.fullUrl))
                                context.startActivity(openUrlIntent)
                            },
                        onClick = {
                            val openUrlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(device.fullUrl))
                            context.startActivity(openUrlIntent)
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .background(BentoLightPurple, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Person,
                                    contentDescription = "Device",
                                    tint = BentoPrimary
                                )
                            }

                            Spacer(modifier = Modifier.width(14.dp))

                            Column(modifier = Modifier.weight(1.0f)) {
                                Text(
                                    text = customNick ?: device.name,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = BentoText
                                )
                                Text(
                                    text = if (customNick != null) "${device.name} • ${device.fullUrl}" else device.fullUrl,
                                    fontSize = 12.sp,
                                    color = BentoTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            IconButton(
                                onClick = {
                                    deviceToNickname = device
                                    enteredNickname = customNick ?: ""
                                },
                                modifier = Modifier.testTag("edit_device_nickname_${device.name}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Assign Nickname",
                                    tint = BentoAccent
                                )
                            }

                            IconButton(
                                onClick = {
                                    val openUrlIntent = Intent(Intent.ACTION_VIEW, Uri.parse(device.fullUrl))
                                    context.startActivity(openUrlIntent)
                                },
                                modifier = Modifier.testTag("open_device_link")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = "Open Link", tint = BentoPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------
// DATABASE HISTORY COMPOSABLE
// ----------------------------------------------------

@Composable
fun HistoryTabContent(
    historyList: List<HistoryEntity>,
    onClearAll: () -> Unit,
    onDelete: (Int) -> Unit,
    viewModel: AirBridgeViewModel
) {
    val formatter = remember { SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()) }
    var searchQuery by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf("latest") } // "latest", "name", "size", "status"
    var sortDescending by remember { mutableStateOf(true) }
    var showSortMenu by remember { mutableStateOf(false) }

    val deviceNicknames by viewModel.deviceNicknames.collectAsStateWithLifecycle()

    val filteredAndSortedList by remember(historyList, searchQuery, sortBy, sortDescending, deviceNicknames) {
        derivedStateOf {
            historyList
                .filter { item ->
                    val customNick = deviceNicknames[item.deviceName] ?: ""
                    item.fileNames.contains(searchQuery, ignoreCase = true) ||
                    item.deviceName.contains(searchQuery, ignoreCase = true) ||
                    customNick.contains(searchQuery, ignoreCase = true)
                }
                .sortedWith { a, b ->
                    val cmp = when (sortBy) {
                        "name" -> a.fileNames.compareTo(b.fileNames, ignoreCase = true)
                        "size" -> a.totalSizeBytes.compareTo(b.totalSizeBytes)
                        "status" -> a.status.compareTo(b.status)
                        else -> a.timestamp.compareTo(b.timestamp) // "latest"
                    }
                    if (sortDescending) -cmp else cmp
                }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${viewModel.getStringResource("history")} (${historyList.size})",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = BentoText
            )

            if (historyList.isNotEmpty()) {
                TextButton(
                    onClick = onClearAll,
                    modifier = Modifier.testTag("clear_all_history_btn")
                ) {
                    Text(
                        text = viewModel.getStringResource("clear_all"),
                        color = Color(0xFFBA1A1A),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Search & Sort bar Row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = viewModel.getStringResource("search_history"),
                        fontSize = 13.sp,
                        color = BentoTextSecondary
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = BentoTextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.size(18.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = BentoTextSecondary
                            )
                        }
                    }
                },
                singleLine = true,
                textStyle = TextStyle(color = BentoText, fontSize = 13.sp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = BentoPrimary,
                    unfocusedBorderColor = BentoBorder,
                    focusedLabelColor = BentoPrimary,
                    cursorColor = BentoPrimary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("history_search_input")
            )

            Box {
                Card(
                    colors = CardDefaults.cardColors(containerColor = BentoLightPurple),
                    border = BorderStroke(1.dp, BentoBorderLight),
                    shape = RoundedCornerShape(16.dp),
                    onClick = { showSortMenu = true },
                    modifier = Modifier
                        .size(52.dp)
                        .testTag("history_sort_menu_btn")
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.List,
                            contentDescription = "Sort Options",
                            tint = BentoPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showSortMenu,
                    onDismissRequest = { showSortMenu = false },
                    modifier = Modifier.background(BentoCardBg).border(BorderStroke(1.dp, BentoBorder), RoundedCornerShape(12.dp))
                ) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "📅 ${viewModel.getStringResource("sort_latest")}",
                                color = if (sortBy == "latest") BentoPrimary else BentoText,
                                fontWeight = if (sortBy == "latest") FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            sortBy = "latest"
                            sortDescending = true
                            showSortMenu = false
                        },
                        modifier = Modifier.testTag("sort_latest_item")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "🔤 ${viewModel.getStringResource("sort_name")}",
                                color = if (sortBy == "name") BentoPrimary else BentoText,
                                fontWeight = if (sortBy == "name") FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            sortBy = "name"
                            sortDescending = false
                            showSortMenu = false
                        },
                        modifier = Modifier.testTag("sort_name_item")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "💾 ${viewModel.getStringResource("sort_size")}",
                                color = if (sortBy == "size") BentoPrimary else BentoText,
                                fontWeight = if (sortBy == "size") FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            sortBy = "size"
                            sortDescending = true
                            showSortMenu = false
                        },
                        modifier = Modifier.testTag("sort_size_item")
                    )
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "✔️ ${viewModel.getStringResource("sort_status")}",
                                color = if (sortBy == "status") BentoPrimary else BentoText,
                                fontWeight = if (sortBy == "status") FontWeight.Bold else FontWeight.Normal
                            )
                        },
                        onClick = {
                            sortBy = "status"
                            sortDescending = false
                            showSortMenu = false
                        },
                        modifier = Modifier.testTag("sort_status_item")
                    )
                }
            }
        }

        if (filteredAndSortedList.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1.0f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "No History",
                        tint = BentoAccent.copy(alpha = 0.4f),
                        modifier = Modifier.size(54.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = viewModel.getStringResource("no_history"),
                        fontSize = 14.sp,
                        color = BentoTextSecondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1.0f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(filteredAndSortedList, key = { it.id }) { item ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = BentoHistoryBg),
                        border = BorderStroke(1.dp, BentoBorderLight),
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Status indicators
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .background(
                                        when (item.status) {
                                            "SUCCESS" -> AirDropGreen.copy(alpha = 0.15f)
                                            "TRANSFERRING" -> BentoPrimary.copy(alpha = 0.15f)
                                            else -> Color(0xFFBA1A1A).copy(alpha = 0.15f)
                                        },
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (item.status == "SUCCESS") Icons.Default.Check else Icons.Default.Refresh,
                                    contentDescription = "Status",
                                    tint = when (item.status) {
                                        "SUCCESS" -> AirDropGreen
                                        "TRANSFERRING" -> BentoPrimary
                                        else -> Color(0xFFBA1A1A)
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1.0f)) {
                                Text(
                                    text = item.fileNames,
                                    fontSize = 14.sp,
                                    color = BentoText,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                val customNick = deviceNicknames[item.deviceName]
                                Text(
                                    text = if (customNick != null) "${viewModel.getStringResource("recipient")}: $customNick (${item.deviceName})" else "${viewModel.getStringResource("recipient")}: ${item.deviceName}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = BentoPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    val totalMb = String.format("%.2f", item.totalSizeBytes.toFloat() / (1024 * 1024))
                                    Text(
                                        text = "$totalMb MB",
                                        fontSize = 12.sp,
                                        color = BentoTextSecondary
                                    )
                                    Text(text = "•", color = BentoBorder, fontSize = 10.sp)
                                    Text(
                                        text = when (item.status) {
                                            "SUCCESS" -> viewModel.getStringResource("success")
                                            "TRANSFERRING" -> viewModel.getStringResource("transferring")
                                            else -> if (viewModel.appLanguage.value == "hi") "विफल" else "Failed"
                                        },
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = when (item.status) {
                                            "SUCCESS" -> AirDropGreen
                                            "TRANSFERRING" -> BentoPrimary
                                            else -> Color(0xFFBA1A1A)
                                        }
                                    )
                                    Text(text = "•", color = BentoBorder, fontSize = 10.sp)
                                    Text(
                                        text = formatter.format(Date(item.timestamp)),
                                        fontSize = 11.sp,
                                        color = BentoTextSecondary
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onDelete(item.id) },
                                modifier = Modifier
                                    .size(36.dp)
                                    .testTag("delete_history_${item.id}")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Delete record",
                                    tint = Color(0xFFBA1A1A).copy(alpha = 0.7f),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ----------------------------------------------------
// ATOMIC INTERACTION WAVE DESIGN COMPOSABLES
// ----------------------------------------------------

@Composable
fun RadarPulseCircles() {
    val infiniteTransition = rememberInfiniteTransition(label = "RadarRings")
    val scale1 by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(2500, easing = LinearEasing), RepeatMode.Restart), label = "s1"
    )
    val alpha1 by infiniteTransition.animateFloat(
        initialValue = 0.8f, targetValue = 0.0f,
        animationSpec = infiniteRepeatable(tween(2500, easing = LinearEasing), RepeatMode.Restart), label = "a1"
    )

    val scale2 by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(2500, delayMillis = 800, easing = LinearEasing), RepeatMode.Restart), label = "s2"
    )
    val alpha2 by infiniteTransition.animateFloat(
        initialValue = 0.8f, targetValue = 0.0f,
        animationSpec = infiniteRepeatable(tween(2500, delayMillis = 800, easing = LinearEasing), RepeatMode.Restart), label = "a2"
    )

    val scale3 by infiniteTransition.animateFloat(
        initialValue = 0.2f, targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(2500, delayMillis = 1600, easing = LinearEasing), RepeatMode.Restart), label = "s3"
    )
    val alpha3 by infiniteTransition.animateFloat(
        initialValue = 0.8f, targetValue = 0.0f,
        animationSpec = infiniteRepeatable(tween(2500, delayMillis = 1600, easing = LinearEasing), RepeatMode.Restart), label = "a3"
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxSize(scale1)
                .alpha(alpha1)
                .background(BentoPrimary.copy(alpha = 0.12f), CircleShape)
                .border(BorderStroke(1.5.dp, BentoPrimary.copy(alpha = 0.35f)), CircleShape)
        )
        Box(
            modifier = Modifier
                .fillMaxSize(scale2)
                .alpha(alpha2)
                .background(BentoPrimary.copy(alpha = 0.12f), CircleShape)
                .border(BorderStroke(1.5.dp, BentoPrimary.copy(alpha = 0.35f)), CircleShape)
        )
        Box(
            modifier = Modifier
                .fillMaxSize(scale3)
                .alpha(alpha3)
                .background(BentoPrimary.copy(alpha = 0.12f), CircleShape)
                .border(BorderStroke(1.5.dp, BentoPrimary.copy(alpha = 0.35f)), CircleShape)
        )
    }
}

private fun getFileInitials(mime: String): String {
    return when {
        mime.startsWith("image/") -> "IMG"
        mime.startsWith("video/") -> "VID"
        mime.startsWith("audio/") -> "AUD"
        mime.contains("pdf") -> "PDF"
        mime.contains("zip") -> "ZIP"
        mime.startsWith("text/") -> "TXT"
        else -> "FILE"
    }
}

@Composable
private fun BentoNavigationBarItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
    label: String
) {
    Column(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 64.dp, height = 32.dp)
                .background(
                    if (selected) BentoContainer else Color.Transparent,
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            icon()
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) BentoText else BentoTextSecondary
        )
    }
}

@Composable
fun MediaSourceSelectionDialog(
    onDismissRequest: () -> Unit,
    onPhotosSelected: () -> Unit,
    onDocsSelected: () -> Unit,
    viewModel: AirBridgeViewModel
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(
                text = viewModel.getStringResource("choose_source"),
                color = BentoPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Photo Picker Card option
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onPhotosSelected()
                            onDismissRequest()
                        }
                        .testTag("source_picker_photos"),
                    colors = CardDefaults.cardColors(containerColor = BentoLightPurple.copy(alpha = 0.2f)),
                    border = BorderStroke(1.dp, BentoBorderLight),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(BentoLightPurple, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Image,
                                contentDescription = "Photos & Videos",
                                tint = BentoPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = viewModel.getStringResource("source_photos"),
                                color = BentoText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = viewModel.getStringResource("source_photos_desc"),
                                color = BentoTextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }

                // File/Document Picker Card option
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onDocsSelected()
                            onDismissRequest()
                        }
                        .testTag("source_picker_docs"),
                    colors = CardDefaults.cardColors(containerColor = BentoLightPurple.copy(alpha = 0.2f)),
                    border = BorderStroke(1.dp, BentoBorderLight),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .background(BentoLightPurple, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = "Documents & Files",
                                tint = BentoPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = viewModel.getStringResource("source_docs"),
                                color = BentoText,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = viewModel.getStringResource("source_docs_desc"),
                                color = BentoTextSecondary,
                                fontSize = 11.sp,
                                lineHeight = 13.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismissRequest,
                modifier = Modifier.testTag("source_picker_cancel")
            ) {
                Text(
                    text = viewModel.getStringResource("cancel"),
                    color = BentoTextSecondary,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        containerColor = BentoCardBg,
        shape = RoundedCornerShape(24.dp)
    )
}
