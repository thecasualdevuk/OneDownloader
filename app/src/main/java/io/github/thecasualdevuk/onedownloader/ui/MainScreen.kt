package io.github.thecasualdevuk.onedownloader.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Divider
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import io.github.thecasualdevuk.onedownloader.R
import io.github.thecasualdevuk.onedownloader.model.DownloadStatus
import io.github.thecasualdevuk.onedownloader.model.DownloadMode
import io.github.thecasualdevuk.onedownloader.model.FetchState
import io.github.thecasualdevuk.onedownloader.model.MediaItem
import io.github.thecasualdevuk.onedownloader.model.MediaType
import io.github.thecasualdevuk.onedownloader.model.ThemeMode
import io.github.thecasualdevuk.onedownloader.util.FileSizeFormatter
import kotlin.math.roundToInt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    viewModel: MainViewModel = viewModel(),
    isLoggedIn: Boolean = false,
    isTwitterLoggedIn: Boolean = false,
    onLoginClick: () -> Unit = {},
    onTwitterLoginClick: () -> Unit = {},
    onLogoutClick: () -> Unit = {},
    onTwitterLogoutClick: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() }
) {
    val fetchError = viewModel.fetchError
    val fetchState = viewModel.fetchState

    val context = LocalContext.current

    val focusManager = LocalFocusManager.current

    var showSettings by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showTwitterLogoutConfirm by remember { mutableStateOf(false) }

    val folderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            val name = runCatching { DocumentFile.fromTreeUri(context, uri)?.name }
                .getOrNull()
                ?: uri.lastPathSegment
                ?: "Selected folder"
            viewModel.setDownloadFolder(uri.toString(), name)
        }
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_brand_logo),
                                contentDescription = null,
                                modifier = Modifier.size(32.dp)
                            )
                            androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.app_name),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Row {
                            IconButton(onClick = { focusManager.clearFocus(); showSettings = true }) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = stringResource(R.string.settings)
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { focusManager.clearFocus() })
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                UrlInputSection(
                    urlInput = viewModel.urlInput,
                    fetchState = viewModel.fetchState,
                    fetchError = fetchError,
                    isDownloading = viewModel.isDownloading,
                    onUrlChange = viewModel::updateUrlInput,
                    onFetchClick = { focusManager.clearFocus(); viewModel.fetchMedia() },
                    onClearClick = viewModel::clearUrlInput,
                    onPasteClick = {
                        val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE)
                            as? ClipboardManager)?.primaryClip
                        val text = if (clip != null && clip.itemCount > 0) {
                            clip.getItemAt(0).text?.toString()
                        } else null
                        if (!text.isNullOrBlank()) {
                            viewModel.updateUrlInput(text)
                            // Optional: paste and look up in one tap. Mirrors the Fetch
                            // button's enabled state so it can't stack a second fetch.
                            if (viewModel.pasteAndFetch &&
                                viewModel.fetchState != FetchState.LOADING &&
                                !viewModel.isDownloading
                            ) {
                                focusManager.clearFocus()
                                viewModel.fetchMedia()
                            }
                        }
                    },
                    privateRetryAvailable = viewModel.privateRetryAvailable,
                    onRetryWithAccount = { focusManager.clearFocus(); viewModel.retryWithAccount() }
                )
                
                if (viewModel.mediaItems.isNotEmpty()) {
                    MediaListSection(
                        mediaItems = viewModel.mediaItems,
                        ownerHandle = viewModel.ownerHandle,
                        ownerIsAccount = viewModel.ownerIsAccount,
                        platformLabel = viewModel.ownerPlatformLabel,
                        selectedCount = viewModel.selectedCount,
                        showFileSizes = viewModel.showFileSizes,
                        fetchState = fetchState,
                        isDownloading = viewModel.isDownloading,
                        downloadCompleted = viewModel.downloadCompleted,
                        onSelectionChange = { focusManager.clearFocus(); viewModel.toggleSelection(it) },
                        onSelectAll = { focusManager.clearFocus(); viewModel.selectAll() },
                        onDeselectAll = { focusManager.clearFocus(); viewModel.deselectAll() },
                        onDownloadClick = { focusManager.clearFocus(); viewModel.startDownload() }
                    )
                }
                
                if (viewModel.downloadMessage.isNotBlank()) {
                    DownloadProgressSection(
                        progress = viewModel.downloadProgress,
                        message = viewModel.downloadMessage,
                        isDownloading = viewModel.isDownloading,
                        failedCount = viewModel.failedCount,
                        onCancel = { focusManager.clearFocus(); viewModel.cancelDownload() },
                        onRetry = { focusManager.clearFocus(); viewModel.retryFailed() },
                        onDismiss = { focusManager.clearFocus(); viewModel.dismissDownloadSummary() }
                    )
                }

                if (viewModel.showProfileChoice) {
                    ProfileChoiceBottomSheet(
                        username = viewModel.pendingProfileUsername ?: "",
                        onProfilePhotoClick = { focusManager.clearFocus(); viewModel.onProfilePhotoChosen() },
                        onStoriesClick = { focusManager.clearFocus(); viewModel.onStoriesChosen() },
                        onDismiss = { focusManager.clearFocus(); viewModel.onProfileChoiceDismissed() }
                    )
                }

                if (viewModel.fetchLoadingMessage != null) {
                    LoadingDialog(
                        message = viewModel.fetchLoadingMessage!!
                    )
                }

                if (showSettings) {
                    SettingsDialog(
                        themeMode = viewModel.themeMode,
                        downloadDirectory = viewModel.downloadDirectory,
                        useDefaultFolder = viewModel.downloadTreeUri.isBlank(),
                        showNotifications = viewModel.showNotifications,
                        showDebugWebView = viewModel.showDebugWebView,
                        saveDebugLogs = viewModel.saveDebugLogs,
                        isLoggedIn = isLoggedIn,
                        isTwitterLoggedIn = isTwitterLoggedIn,
                        tiktokUsePublicFallback = viewModel.tiktokUsePublicFallback,
                        downloadMode = viewModel.downloadMode,
                        pasteAndFetch = viewModel.pasteAndFetch,
                        showFileSizes = viewModel.showFileSizes,
                        blockAdsAndTrackers = viewModel.blockAdsAndTrackers,
                        cobaltInstanceUrl = viewModel.cobaltInstanceUrl,
                        cobaltInstanceInvalid = viewModel.cobaltInstanceInvalid,
                        onThemeChange = viewModel::updateThemeMode,
                        onChooseFolder = { folderLauncher.launch(null) },
                        onUseDefaultFolder = viewModel::resetDownloadFolder,
                        onNotificationsChange = viewModel::updateNotifications,
                        onDebugWebViewChange = viewModel::updateDebugWebView,
                        onSaveDebugLogsChange = viewModel::updateSaveDebugLogs,
                        onDownloadModeChange = viewModel::updateDownloadMode,
                        onPasteAndFetchChange = viewModel::updatePasteAndFetch,
                        onShowFileSizesChange = viewModel::updateShowFileSizes,
                        onBlockAdsAndTrackersChange = viewModel::updateBlockAdsAndTrackers,
                        onCobaltInstanceSave = viewModel::saveCobaltInstance,
                        onCobaltInstanceReset = viewModel::resetCobaltInstance,
                        onInstagramClick = {
                            showSettings = false
                            if (isLoggedIn) showLogoutConfirm = true else onLoginClick()
                        },
                        onTwitterClick = {
                            showSettings = false
                            if (isTwitterLoggedIn) showTwitterLogoutConfirm = true else onTwitterLoginClick()
                        },
                        onTikTokPublicFallbackChange = viewModel::updateTikTokPublicFallback,
                         onDismiss = { showSettings = false }
                    )
                }

                if (showLogoutConfirm) {
                    AlertDialog(
                        onDismissRequest = { showLogoutConfirm = false },
                        title = { Text(stringResource(R.string.logout)) },
                        text = { Text("Remove the saved Instagram session from this device?") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showLogoutConfirm = false
                                    onLogoutClick()
                                }
                            ) {
                                Text(stringResource(R.string.logout))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showLogoutConfirm = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    )
                }

                if (showTwitterLogoutConfirm) {
                    AlertDialog(
                        onDismissRequest = { showTwitterLogoutConfirm = false },
                        title = { Text(stringResource(R.string.twitter_logout)) },
                        text = { Text("Remove the saved Twitter/X session from this device?") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    showTwitterLogoutConfirm = false
                                    onTwitterLogoutClick()
                                }
                            ) {
                                Text(stringResource(R.string.twitter_logout))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { showTwitterLogoutConfirm = false }) {
                                Text(stringResource(R.string.cancel))
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun UrlInputSection(
    urlInput: String,
    fetchState: FetchState,
    fetchError: String?,
    isDownloading: Boolean,
    onUrlChange: (String) -> Unit,
    onFetchClick: () -> Unit,
    onClearClick: () -> Unit,
    onPasteClick: () -> Unit,
    privateRetryAvailable: Boolean = false,
    onRetryWithAccount: () -> Unit = {}
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TextField(
                value = urlInput,
                onValueChange = onUrlChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.url_hint)) },
                placeholder = { Text(stringResource(R.string.url_hint)) },
                singleLine = true,
                isError = fetchError != null,
                supportingText = { if (fetchError != null) Text(fetchError!!) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onPasteClick) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = stringResource(R.string.paste)
                            )
                        }
                        if (urlInput.isNotBlank()) {
                            IconButton(onClick = onClearClick) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear"
                                )
                            }
                        }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Button(
                    onClick = onFetchClick,
                    enabled = fetchState != FetchState.LOADING &&
                        urlInput.isNotBlank() &&
                        !isDownloading,
                    modifier = Modifier.height(40.dp),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp)
                ) {
                    if (fetchState == FetchState.LOADING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.fetch_button))
                        }
                    }
                }
            }

            // Public-first note + optional "Try with my account"
            if (fetchError != null && !fetchError!!.contains("Unsupported", ignoreCase = true)) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (fetchError!!.contains("instagram", ignoreCase = true) ||
                        fetchError!!.contains("private", ignoreCase = true)) {
                        Text(
                            text = stringResource(R.string.public_no_account_note),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (privateRetryAvailable) {
                        OutlinedButton(
                            onClick = onRetryWithAccount,
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ArrowDownward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.try_with_account),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.private_retry_note),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ColumnScope.MediaListSection(
    mediaItems: List<MediaItem>,
    ownerHandle: String,
    ownerIsAccount: Boolean,
    platformLabel: String,
    selectedCount: Int,
    showFileSizes: Boolean,
    fetchState: FetchState,
    onSelectionChange: (Int) -> Unit,
    onSelectAll: () -> Unit,
    onDeselectAll: () -> Unit,
    onDownloadClick: () -> Unit,
    isDownloading: Boolean,
    downloadCompleted: Boolean
) {
    // Size labels only exist for Bluesky and Twitter/X, and only when the user
    // keeps them enabled. A trailing "+" means some selected items have no
    // known size, so the total is a lower bound.
    val selectedSize = if (showFileSizes) {
        val selectedItems = mediaItems.filter { it.isSelected }
        val knownBytes = selectedItems.mapNotNull { it.sizeBytes }.sum()
        val allSizesKnown = selectedItems.isNotEmpty() &&
            selectedItems.all { (it.sizeBytes ?: 0L) > 0L }
        FileSizeFormatter.format(knownBytes)
            ?.let { size -> size + if (allSizesKnown) "" else "+" }
    } else {
        null
    }

    val allSelected = mediaItems.isNotEmpty() && selectedCount >= mediaItems.size

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                // No account was resolvable, so show the platform
                                // rather than inventing an @handle from a post id.
                                !ownerIsAccount -> platformLabel.ifBlank { ownerHandle }
                                // oEmbed can return a display name ("TSO Photography");
                                // an @handle only makes sense without spaces.
                                ownerHandle.any { it.isWhitespace() } -> ownerHandle
                                else -> "@$ownerHandle"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (selectedSize != null) {
                                stringResource(
                                    R.string.items_selected_with_size,
                                    selectedCount,
                                    selectedSize
                                )
                            } else {
                                stringResource(R.string.items_selected, selectedCount)
                            },
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    // One button that flips between the two actions: a second
                    // button made this row wrap on narrow screens.
                    TextButton(
                        onClick = if (allSelected) onDeselectAll else onSelectAll
                    ) {
                        Text(
                            text = stringResource(
                                if (allSelected) R.string.deselect_all else R.string.select_all
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
            
            Divider()
            
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(mediaItems) { index, item ->
                    MediaItemCard(
                        item = item,
                        index = index,
                        showFileSizes = showFileSizes,
                        onSelectionChange = onSelectionChange
                    )
                }
            }
            
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Button(
                    onClick = onDownloadClick,
                    enabled = selectedCount > 0 && !isDownloading && !downloadCompleted,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = null
                        )
                        androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.download_button),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun MediaItemCard(
    item: MediaItem,
    index: Int,
    showFileSizes: Boolean,
    onSelectionChange: (Int) -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (item.isSelected) 
                MaterialTheme.colorScheme.primaryContainer 
            else MaterialTheme.colorScheme.surface
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .clickable { onSelectionChange(index) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = item.isSelected,
                onCheckedChange = { onSelectionChange(index) },
                modifier = Modifier.padding(end = 12.dp)
            )
            
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val isVideoWithNoThumb = (item.type == MediaType.VIDEO || item.type == MediaType.STORY || item.type == MediaType.REEL) && item.previewUrl.isBlank()
                
                AsyncImage(
                    model = item.previewUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    placeholder = if (isVideoWithNoThumb) {
                        painterResource(R.drawable.ic_x)
                    } else null
                )

                // Show video type indicator for videos without thumbnail
                if (isVideoWithNoThumb) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.3f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = stringResource(R.string.media_video),
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(
                            color = Color.Black.copy(alpha = 0.7f),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = item.type.name.substring(0, 1),
                        color = Color.White,
                        fontSize = 10.sp
                    )
                }
            }
            
            androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(12.dp))
            
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = formatMediaItem(item),
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeLabel = if (showFileSizes) FileSizeFormatter.format(item.sizeBytes) else null
                Text(
                    text = if (sizeLabel != null) {
                        "$sizeLabel · ${formatTimestamp(item.timestamp)}"
                    } else {
                        formatTimestamp(item.timestamp)
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.downloadStatus == DownloadStatus.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = item.downloadProgress,
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (item.downloadStatus == DownloadStatus.COMPLETED) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.downloaded),
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else if (item.downloadStatus == DownloadStatus.FAILED) {
                    Text(
                        text = item.errorMessage ?: stringResource(R.string.failed),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            
            if (item.downloadStatus == DownloadStatus.DOWNLOADING) {
                CircularProgressIndicator(
                    progress = item.downloadProgress,
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 3.dp
                )
            }
        }
    }
}

@Composable
fun DownloadProgressSection(
    progress: Float,
    message: String,
    isDownloading: Boolean,
    failedCount: Int,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = message,
                fontWeight = FontWeight.Medium
            )
            LinearProgressIndicator(
                progress = progress,
                modifier = Modifier.fillMaxWidth(),
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                color = MaterialTheme.colorScheme.primary
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${(progress * 100).toInt()}%",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (isDownloading) {
                        OutlinedButton(onClick = onCancel) {
                            Text(stringResource(R.string.cancel_download))
                        }
                    } else {
                        if (failedCount > 0) {
                            OutlinedButton(onClick = onRetry) {
                                Text(stringResource(R.string.retry_failed))
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.dismiss)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LoadingDialog(message: String) {
    AlertDialog(
        onDismissRequest = { }, // Prevent manual dismiss - controlled by ViewModel
        title = {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(28.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = message,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                )
                Text(
                    text = stringResource(R.string.loading_hint),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
            }
        },
        confirmButton = { }, // No buttons - auto dismisses
        dismissButton = { }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileChoiceBottomSheet(
    username: String,
    onProfilePhotoClick: () -> Unit,
    onStoriesClick: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.profile_choice_title, username),
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
        },
        text = {
            Text(
                text = stringResource(R.string.profile_choice_subtitle),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onProfilePhotoClick()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                ),
                contentPadding = PaddingValues(vertical = 16.dp, horizontal = 24.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.profile_photo_option),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        dismissButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        onStoriesClick()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(vertical = 16.dp)
                ) {
                    Row(
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Movie,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.stories_option),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        fontSize = 16.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDialog(
    themeMode: ThemeMode,
    downloadDirectory: String,
    useDefaultFolder: Boolean,
    showNotifications: Boolean,
    showDebugWebView: Boolean,
    saveDebugLogs: Boolean,
    isLoggedIn: Boolean,
    isTwitterLoggedIn: Boolean,
    tiktokUsePublicFallback: Boolean,
    downloadMode: DownloadMode,
    pasteAndFetch: Boolean,
    showFileSizes: Boolean,
    blockAdsAndTrackers: Boolean,
    cobaltInstanceUrl: String,
    cobaltInstanceInvalid: Boolean,
    onThemeChange: (ThemeMode) -> Unit,
    onChooseFolder: () -> Unit,
    onUseDefaultFolder: () -> Unit,
    onNotificationsChange: (Boolean) -> Unit,
    onDebugWebViewChange: (Boolean) -> Unit,
    onSaveDebugLogsChange: (Boolean) -> Unit,
    onDownloadModeChange: (DownloadMode) -> Unit,
    onPasteAndFetchChange: (Boolean) -> Unit,
    onShowFileSizesChange: (Boolean) -> Unit,
    onBlockAdsAndTrackersChange: (Boolean) -> Unit,
    onCobaltInstanceSave: (String) -> Unit,
    onCobaltInstanceReset: () -> Unit,
    onInstagramClick: () -> Unit,
    onTwitterClick: () -> Unit,
    onTikTokPublicFallbackChange: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    // Match the app's chosen theme, not just the system night mode.
    val darkTheme = when (themeMode) {
        ThemeMode.DARK, ThemeMode.AMOLED -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    // Collapsed on each open: the public-only view stays uncluttered by default.
    var advancedExpanded by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    // Edited locally so typing does not write prefs on every keystroke.
    var instanceDraft by remember(cobaltInstanceUrl) { mutableStateOf(cobaltInstanceUrl) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings)) },
        text = {
            Column(
                modifier = Modifier
                    .padding(8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.theme), fontWeight = FontWeight.Medium)
                    // Two rows of two so all four modes stay readable on narrow screens.
                    ThemeMode.values().toList().chunked(2).forEach { rowModes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowModes.forEach { mode ->
                                OutlinedButton(
                                    onClick = { onThemeChange(mode) },
                                    modifier = Modifier.weight(1f),
                                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (themeMode == mode)
                                            MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.surface
                                    )
                                ) {
                                    Text(
                                        text = when (mode) {
                                            ThemeMode.LIGHT -> stringResource(R.string.theme_light)
                                            ThemeMode.DARK -> stringResource(R.string.theme_dark)
                                            ThemeMode.AMOLED -> stringResource(R.string.theme_amoled)
                                            ThemeMode.SYSTEM -> stringResource(R.string.theme_system)
                                        },
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                    }
                }

                Divider()

                PlatformInfoRow(
                    iconRes = R.drawable.ic_instagram,
                    title = stringResource(R.string.instagram),
                    note = stringResource(R.string.instagram_note),
                    tint = Color.Unspecified
                )

                Divider()

                PlatformInfoRow(
                    iconRes = R.drawable.ic_x,
                    title = stringResource(R.string.twitter_x),
                    note = stringResource(R.string.twitter_x_note),
                    tint = MaterialTheme.colorScheme.onSurface
                )

                Divider()

                PlatformInfoRow(
                    iconRes = R.drawable.ic_tiktok,
                    title = stringResource(R.string.tiktok),
                    note = stringResource(R.string.tiktok_note),
                    tint = Color.Unspecified
                )

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_snapchat),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.snapchat),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.snapchat_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_bluesky),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.bluesky),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.bluesky_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_facebook),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.facebook),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.facebook_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_reddit),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.reddit),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.reddit_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_pinterest),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.pinterest),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.pinterest_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_youtube),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier
                                .width(22.dp)
                                .height(16.dp)
                        )
                        Text(
                            stringResource(R.string.youtube),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.youtube_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_vimeo),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.vimeo),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.vimeo_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_twitch),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier
                                .width(19.dp)
                                .height(22.dp)
                        )
                        Text(
                            stringResource(R.string.twitch),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.twitch_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_tumblr),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.tumblr),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.tumblr_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            // Dailymotion's glyph is near-black; swap to the white
                            // variant so it stays visible in dark and AMOLED themes.
                            painter = painterResource(
                                id = if (darkTheme) {
                                    R.drawable.ic_dailymotion_dark
                                } else {
                                    R.drawable.ic_dailymotion
                                }
                            ),
                            contentDescription = null,
                            tint = Color.Unspecified,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            stringResource(R.string.dailymotion),
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = stringResource(R.string.dailymotion_note),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Divider()

                AdvancedSettingsHeader(
                    expanded = advancedExpanded,
                    onToggle = { advancedExpanded = !advancedExpanded }
                )

                if (advancedExpanded) {
                    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.accounts),
                                fontWeight = FontWeight.Medium
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.accounts_risk_warning),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                            AccountRow(
                                iconRes = R.drawable.ic_instagram,
                                title = stringResource(R.string.instagram),
                                subtitle = stringResource(
                                    if (isLoggedIn) R.string.instagram_account_connected
                                    else R.string.instagram_account_public
                                ),
                                connected = isLoggedIn,
                                tint = Color.Unspecified,
                                onClick = onInstagramClick
                            )
                            Divider()

                            AccountRow(
                                iconRes = R.drawable.ic_x,
                                title = stringResource(R.string.twitter_x),
                                subtitle = stringResource(
                                    if (isTwitterLoggedIn) R.string.twitter_logged_in
                                    else R.string.twitter_login_not_yet
                                ),
                                connected = isTwitterLoggedIn,
                                tint = MaterialTheme.colorScheme.onSurface,
                                onClick = onTwitterClick
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.download_method),
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.download_method_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            DownloadMode.values().forEach { mode ->
                                val labelRes = when (mode) {
                                    DownloadMode.NON_LOGIN -> R.string.download_mode_non_login
                                    DownloadMode.USE_LOGIN -> R.string.download_mode_login
                                    DownloadMode.NON_LOGIN_WITH_FALLBACK ->
                                        R.string.download_mode_fallback
                                }
                                OutlinedButton(
                                    onClick = { onDownloadModeChange(mode) },
                                    modifier = Modifier.fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = if (downloadMode == mode) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            Color.Transparent
                                        }
                                    )
                                ) {
                                    Text(stringResource(labelRes))
                                }
                            }
                            Text(
                                text = stringResource(
                                    when (downloadMode) {
                                        DownloadMode.NON_LOGIN ->
                                            R.string.download_mode_non_login_note
                                        DownloadMode.USE_LOGIN ->
                                            R.string.download_mode_login_note
                                        DownloadMode.NON_LOGIN_WITH_FALLBACK ->
                                            R.string.download_mode_fallback_note
                                    }
                                ),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.paste_and_fetch))
                                Switch(
                                    checked = pasteAndFetch,
                                    onCheckedChange = onPasteAndFetchChange
                                )
                            }
                            Text(
                                text = stringResource(R.string.paste_and_fetch_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.show_file_sizes))
                                Switch(
                                    checked = showFileSizes,
                                    onCheckedChange = onShowFileSizesChange
                                )
                            }
                            Text(
                                text = stringResource(R.string.show_file_sizes_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.tiktok_public_fallback),
                                    fontSize = 14.sp
                                )
                                Switch(
                                    checked = tiktokUsePublicFallback,
                                    onCheckedChange = onTikTokPublicFallbackChange
                                )
                            }
                            Text(
                                text = stringResource(R.string.tiktok_public_fallback_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.block_ads_and_trackers))
                                Switch(
                                    checked = blockAdsAndTrackers,
                                    onCheckedChange = onBlockAdsAndTrackersChange
                                )
                            }
                            Text(
                                text = stringResource(R.string.block_ads_and_trackers_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.download_directory),
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = if (useDefaultFolder) {
                                    stringResource(R.string.folder_default, downloadDirectory)
                                } else {
                                    downloadDirectory.ifBlank {
                                        stringResource(R.string.folder_not_set)
                                    }
                                },
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = onChooseFolder) {
                                    Text(stringResource(R.string.choose_folder))
                                }
                                if (!useDefaultFolder) {
                                    TextButton(onClick = onUseDefaultFolder) {
                                        Text(stringResource(R.string.use_default_folder))
                                    }
                                }
                            }
                            Text(
                                text = stringResource(R.string.folder_hint),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.show_notifications))
                                Switch(
                                    checked = showNotifications,
                                    onCheckedChange = onNotificationsChange
                                )
                            }
                            if (!showNotifications) {
                                Text(
                                    text = stringResource(R.string.notifications_off_note),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.show_debug_webview))
                                Switch(
                                    checked = showDebugWebView,
                                    onCheckedChange = onDebugWebViewChange
                                )
                            }
                            Text(
                                text = stringResource(R.string.show_debug_webview_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.save_debug_logs))
                                Switch(
                                    checked = saveDebugLogs,
                                    onCheckedChange = onSaveDebugLogsChange
                                )
                            }
                            Text(
                                text = stringResource(R.string.save_debug_logs_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                stringResource(R.string.cobalt_instance),
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = stringResource(R.string.cobalt_instance_note),
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextField(
                                value = instanceDraft,
                                onValueChange = { instanceDraft = it },
                                singleLine = true,
                                placeholder = {
                                    Text(stringResource(R.string.cobalt_instance_placeholder))
                                },
                                isError = cobaltInstanceInvalid,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (cobaltInstanceInvalid) {
                                Text(
                                    text = stringResource(R.string.cobalt_instance_invalid),
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(onClick = { onCobaltInstanceSave(instanceDraft) }) {
                                    Text(stringResource(R.string.save))
                                }
                                if (cobaltInstanceUrl.isNotBlank()) {
                                    TextButton(
                                        onClick = {
                                            instanceDraft = ""
                                            onCobaltInstanceReset()
                                        }
                                    ) {
                                        Text(stringResource(R.string.use_public_instances))
                                    }
                                }
                            }
                        }
                    }
                }

                Divider()

                TextButton(
                    onClick = { showAbout = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(stringResource(R.string.about))
                }

                Text(
                    text = stringResource(R.string.sequential_note),
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.done))
            }
        }
    )

    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }
}

@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val versionName = remember {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager
                .getPackageInfo(context.packageName, 0)
                .versionName
        }.getOrNull().orEmpty()
    }
    val openLink: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
        Unit
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.app_name))
                if (versionName.isNotBlank()) {
                    Text(
                        text = stringResource(R.string.about_version, versionName),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .padding(8.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(stringResource(R.string.about_summary), fontSize = 13.sp)
                Text(stringResource(R.string.about_disclaimer), fontSize = 12.sp)

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.about_links),
                        fontWeight = FontWeight.Medium
                    )
                    TextButton(
                        onClick = { openLink("https://github.com/thecasualdevuk/OneDownloader") },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(stringResource(R.string.about_source))
                    }
                    TextButton(
                        onClick = { openLink("https://ko-fi.com/thecasualdevuk") },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(stringResource(R.string.about_kofi))
                    }
                    TextButton(
                        onClick = { openLink("https://www.gnu.org/licenses/gpl-3.0.html") },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(stringResource(R.string.about_license_link))
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.about_license),
                        fontWeight = FontWeight.Medium
                    )
                    Text(stringResource(R.string.about_license_body), fontSize = 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.about_privacy),
                        fontWeight = FontWeight.Medium
                    )
                    Text(stringResource(R.string.about_privacy_body), fontSize = 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.about_ads),
                        fontWeight = FontWeight.Medium
                    )
                    Text(stringResource(R.string.about_ads_body), fontSize = 12.sp)
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        stringResource(R.string.about_notices),
                        fontWeight = FontWeight.Medium
                    )
                    Text(stringResource(R.string.about_notices_body), fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

@Composable
private fun PlatformInfoRow(
    iconRes: Int,
    title: String,
    note: String,
    tint: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp)
            )
            Text(title, fontWeight = FontWeight.Medium)
        }
        Text(
            text = note,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AdvancedSettingsHeader(expanded: Boolean, onToggle: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                stringResource(R.string.advanced_settings),
                fontWeight = FontWeight.Medium
            )
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null
            )
        }
        Text(
            text = stringResource(R.string.advanced_settings_note),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AccountRow(
    iconRes: Int,
    title: String,
    subtitle: String? = null,
    connected: Boolean? = null,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp)
            val sub = subtitle ?: stringResource(
                if (connected == true) R.string.connected else R.string.not_connected
            )
            Text(
                text = sub,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onClick) {
            val btnText = if (connected == true) stringResource(R.string.sign_out) else stringResource(R.string.sign_in)
            Text(btnText)
        }
    }
}

@Composable
fun formatMediaItem(item: MediaItem): String {
    val typeStr = when (item.type) {
        MediaType.VIDEO -> stringResource(R.string.media_video)
        MediaType.REEL -> stringResource(R.string.media_reel)
        MediaType.STORY -> stringResource(R.string.media_story)
        MediaType.CAROUSEL -> stringResource(R.string.media_carousel)
        else -> stringResource(R.string.media_image)
    }
    val dims = if (item.width > 0 && item.height > 0) " ${item.width}x${item.height}" else ""
    return "$typeStr$dims"
}

fun formatTimestamp(timestamp: Long): String {
    return SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))
}