package sh.hnet.comfychair.ui.screens

import android.app.Activity
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items as lazyItems
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.text.format.Formatter
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.annotation.StringRes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import sh.hnet.comfychair.R
import sh.hnet.comfychair.ui.components.LocalAppSnackbarHostState
import sh.hnet.comfychair.ui.components.LocalMediaViewer
import sh.hnet.comfychair.ui.components.ServerStatusLamp
import sh.hnet.comfychair.ui.components.mediaOrigin
import sh.hnet.comfychair.ui.components.mediaOriginKey
import sh.hnet.comfychair.ui.components.AppMenuDropdown
import sh.hnet.comfychair.ui.components.shared.NoOverscrollContainer
import sh.hnet.comfychair.cache.ActiveView
import sh.hnet.comfychair.cache.LocalCachePolicy
import sh.hnet.comfychair.cache.MediaCache
import sh.hnet.comfychair.connection.ConnectionManager
import sh.hnet.comfychair.storage.AppSettings
import sh.hnet.comfychair.storage.SequenceStore
import sh.hnet.comfychair.ui.components.rememberLazyBitmap
import sh.hnet.comfychair.util.GalleryColumns
import sh.hnet.comfychair.util.PinchSteps
import sh.hnet.comfychair.util.showsMissingPlaceholder
import sh.hnet.comfychair.ui.navigation.GalleryBackStep
import sh.hnet.comfychair.ui.navigation.GalleryFirstRow
import sh.hnet.comfychair.ui.navigation.GallerySequenceFolder
import sh.hnet.comfychair.ui.navigation.GalleryTree
import sh.hnet.comfychair.ui.navigation.GalleryHistory
import sh.hnet.comfychair.ui.navigation.GallerySpot
import sh.hnet.comfychair.ui.navigation.galleryBackStep
import sh.hnet.comfychair.viewmodel.ConnectionStatus
import sh.hnet.comfychair.viewmodel.GalleryEvent
import sh.hnet.comfychair.viewmodel.GalleryItem
import sh.hnet.comfychair.viewmodel.GalleryViewModel
import sh.hnet.comfychair.viewmodel.GenerationViewModel
import sh.hnet.comfychair.viewmodel.MediaViewerItem

private val galleryHistorySaver: Saver<GalleryHistory, Any> = listSaver(
    save = { history -> history.spots.flatMap { listOf(it.category, it.folder) } },
    restore = { flat ->
        GalleryHistory(flat.chunked(2).filter { it.size == 2 }.map { GallerySpot(it[0], it[1]) })
    }
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    generationViewModel: GenerationViewModel,
    galleryViewModel: GalleryViewModel,
    onNavigateToSettings: () -> Unit,
    onLogout: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val cacheScope = rememberCoroutineScope()
    val uiState by galleryViewModel.uiState.collectAsState()
    val favorites by galleryViewModel.favorites.collectAsState()
    var showCacheSheet by remember { mutableStateOf(false) }
    // Emptying the cache deletes the files on the phone; that is not something to do on a stray tap.
    var showClearConfirm by remember { mutableStateOf(false) }
    // Deleting a batch takes every output of the task with it; the bar that follows offers Undo.
    var showDeleteConfirm by remember { mutableStateOf(false) }
    // The filter survives configuration changes and page switches; a gallery that silently jumps
    // back to "all" is worse than no filter at all.
    var categoryName by rememberSaveable { mutableStateOf(GalleryCategory.ALL.name) }
    val category = GalleryCategory.valueOf(categoryName)
    var cacheLimitGb by remember { mutableStateOf(LocalCachePolicy.limitGb(context)) }
    var cacheUsedBytes by remember { mutableStateOf(0L) }
    LaunchedEffect(showCacheSheet) {
        if (showCacheSheet) {
            cacheLimitGb = LocalCachePolicy.limitGb(context)
            cacheUsedBytes = withContext(Dispatchers.IO) { MediaCache.diskUsageBytes(context) }
        }
    }
    LaunchedEffect(Unit) { galleryViewModel.loadFavorites(context) }
    val connectionStatus by generationViewModel.connectionStatus.collectAsState()

    // A tile whose picture failed to load is tried again when the connection comes back or the list
    // is loaded again: without this a tile stayed blank until the gallery was left and reopened.
    val lastRefreshTime by galleryViewModel.lastRefreshTime.collectAsState()
    var connectionEpoch by remember { mutableIntStateOf(0) }
    var lastSeenConnection by remember { mutableStateOf(connectionStatus) }
    LaunchedEffect(connectionStatus) {
        if (connectionStatus == ConnectionStatus.CONNECTED && lastSeenConnection != ConnectionStatus.CONNECTED) {
            connectionEpoch++
        }
        lastSeenConnection = connectionStatus
    }
    val tileRetrySignal = remember(connectionEpoch, lastRefreshTime) {
        connectionEpoch * 31 + lastRefreshTime.hashCode()
    }

    // Everything downstream -- grid, viewer, prefetch, selection -- works on the filtered list, so
    // a swipe in the viewer can never land on an item the current filter hides.
    val sequenceIds by galleryViewModel.sequenceIds.collectAsState()
    LaunchedEffect(Unit) { galleryViewModel.reloadSequences(context) }

    // 连拍页按 剧集 → 章节 → 项目文件夹 → 分段 逐级进入：三个空串代表还在第一层。
    // 换分类时收起（见分类按钮）；页面重建后回来还停在原来打开的那一层
    var openSeriesId by rememberSaveable { mutableStateOf("") }
    var openChapterId by rememberSaveable { mutableStateOf("") }
    var openChainId by rememberSaveable { mutableStateOf("") }
    // 换分类也算一步：记下换之前停的那一屏（分类与打开的文件夹），返回时原样放回
    var categoryHistory by rememberSaveable(stateSaver = galleryHistorySaver) { mutableStateOf(GalleryHistory()) }

    // 同一份索引读两遍没意义：promptId -> 所属链，供筛选；链 -> 摘要，供文件夹列表。
    val sequenceIndex = remember(sequenceIds, context) {
        val chainOf = HashMap<String, String>()
        val folders = SequenceStore.groups(context).map { group ->
            group.entries.forEach { chainOf[it.promptId] = group.chainId }
            GallerySequenceFolder(
                chainId = group.chainId,
                name = group.name,
                at = group.at,
                count = group.entries.size,
                lastPosition = group.entries.maxOfOrNull { it.position } ?: group.entries.size,
                seriesId = group.seriesId,
                chapterId = group.chapterId,
                seriesName = group.seriesName,
                chapterName = group.chapterName
            )
        }
        chainOf to folders
    }
    val chainOfPrompt = sequenceIndex.first
    val sequenceFolders = sequenceIndex.second

    val visibleItems = remember(uiState.items, categoryName, favorites, sequenceIds, openChainId, chainOfPrompt) {
        val isFrame = { it: sh.hnet.comfychair.viewmodel.GalleryItem ->
            it.filename.startsWith("frame_") || it.filename.startsWith("extract_") || it.subfolder.equals("frames", ignoreCase = true)
        }
        when (category) {
            GalleryCategory.ALL -> uiState.items.filter { !isFrame(it) }
            GalleryCategory.IMAGE -> uiState.items.filter { !it.isVideo && !isFrame(it) }
            GalleryCategory.VIDEO -> uiState.items.filter { it.isVideo && !isFrame(it) }
            GalleryCategory.FRAME -> uiState.items.filter { isFrame(it) }
            GalleryCategory.FAVORITE -> uiState.items.filter {
                !isFrame(it) && it.toCacheKey().keyString in favorites
            }
            GalleryCategory.SEQUENCE -> uiState.items.filter {
                !isFrame(it) && it.promptId in sequenceIds &&
                    (openChainId.isEmpty() || chainOfPrompt[it.promptId] == openChainId)
            }
        }
    }

    // 文件夹层：连拍页还没点进某一个项目（停在剧集、章节、项目列表上都算）。
    val showingFolders = category == GalleryCategory.SEQUENCE && openChainId.isEmpty()
    val inFolder = category == GalleryCategory.SEQUENCE &&
        (openChainId.isNotEmpty() || openChapterId.isNotEmpty() || openSeriesId.isNotEmpty())

    // 返回一步步收：先退出多选，再退出连拍文件夹，再退回上一个分类；都没有才交给外层（回起始页签或退出主界面）。
    // 左上角的叉、文件夹的返回按钮和系统返回走的是同一条
    val backAStep: () -> Unit = {
        when (galleryBackStep(uiState.isSelectionMode, inFolder, categoryHistory.canReturn)) {
            GalleryBackStep.CLEAR_SELECTION -> galleryViewModel.clearSelection()
            GalleryBackStep.LEAVE_FOLDER -> when {
                // 一次退一层：项目 → 章节 → 剧集 → 第一层
                openChainId.isNotEmpty() -> openChainId = ""
                openChapterId.isNotEmpty() -> openChapterId = ""
                else -> openSeriesId = ""
            }
            GalleryBackStep.PREVIOUS_CATEGORY -> {
                val previous = categoryHistory.previous()
                if (previous != null) {
                    categoryHistory = categoryHistory.dropLast()
                    categoryName = previous.category
                    val (series, chapter, chain) = GalleryTree.decodePath(previous.folder)
                    openSeriesId = series
                    openChapterId = chapter
                    openChainId = chain
                }
            }
            GalleryBackStep.PASS_TO_HOST -> Unit
        }
    }
    BackHandler(
        enabled = galleryBackStep(uiState.isSelectionMode, inFolder, categoryHistory.canReturn) != GalleryBackStep.PASS_TO_HOST
    ) {
        backAStep()
    }

    // Check offline mode
    val isOfflineMode = remember { AppSettings.isOfflineMode(context) }
    val mediaViewer = LocalMediaViewer.current

    // Initialize ViewModel
    LaunchedEffect(Unit) {
        galleryViewModel.initialize(context)
    }

    // Load gallery when connected
    LaunchedEffect(connectionStatus) {
        if (connectionStatus == ConnectionStatus.CONNECTED) {
            galleryViewModel.loadGallery()
        }
    }

    // Event handling
    LaunchedEffect(Unit) {
        galleryViewModel.events.collect { event ->
            when (event) {
                is GalleryEvent.ShowToast -> {
                    Toast.makeText(context, event.messageResId, Toast.LENGTH_SHORT).show()
                }
                is GalleryEvent.ShowMedia -> {
                    // Handle media display
                }
            }
        }
    }

    // Entries leave the list first and come back on Undo until the bar is over (the viewer hands over
    // what is left of its own bar when it closes). The repository ends the offer; the bar follows it.
    val undoOffer by galleryViewModel.pendingUndo.collectAsState()
    val appSnackbar = LocalAppSnackbarHostState.current
    LaunchedEffect(undoOffer?.id) {
        val offer = undoOffer ?: return@LaunchedEffect
        val host = appSnackbar ?: return@LaunchedEffect
        val result = host.showSnackbar(
            message = context.resources.getQuantityString(R.plurals.msg_deleted_from_history, offer.count, offer.count),
            actionLabel = context.getString(R.string.button_undo),
            duration = SnackbarDuration.Indefinite
        )
        if (result == SnackbarResult.ActionPerformed) galleryViewModel.undoPendingDeletion()
    }

    // Helper function to convert GalleryItems to MediaViewerItems
    fun galleryItemsToViewerItems(items: List<GalleryItem>): List<MediaViewerItem> {
        return items.map { item ->
            MediaViewerItem(
                promptId = item.promptId,
                filename = item.filename,
                subfolder = item.subfolder,
                type = item.type,
                isVideo = item.isVideo,
                index = item.index,
                localOnly = item.localOnly,
                localPath = item.localPath
            )
        }
    }

    // Tiles grouped by day, and where each tile's key lands in the grid's item list (a day's heading and the folder's
    // back row take a place each), so the grid can follow the item the viewer shows
    val dayGroups = remember(visibleItems, context, category, openChainId) { groupByDay(context, visibleItems) }
    val gridIndexByKey = remember(visibleItems, dayGroups, category, openChainId) {
        val map = HashMap<String, Int>()
        var index = if (category == GalleryCategory.SEQUENCE && openChainId.isNotEmpty()) 1 else 0
        for (group in dayGroups) {
            index++ // the day's heading
            for (item in group.second) {
                map[item.toGridKey()] = index
                index++
            }
        }
        map
    }

    // Grid state for scroll tracking
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    // Columns chosen by pinching the grid, remembered and kept in the settings backup
    var galleryColumns by rememberSaveable { mutableStateOf(AppSettings.getGalleryColumns(context)) }
    // The lists as they are when the viewer moves on: they may change while it is open
    val currentGridIndex by rememberUpdatedState(gridIndexByKey)
    // Counted up when the viewer closes: the cache priorities follow the grid again from where the viewer left it
    var viewerClosings by remember { mutableIntStateOf(0) }

    // Function to launch media viewer
    fun launchMediaViewer(clickedIndex: Int) {
        if (clickedIndex !in visibleItems.indices) return
        // Set active view to MediaViewer
        MediaCache.setActiveView(ActiveView.MEDIA_VIEWER)

        // Update priorities to protect items around clicked index
        val allKeys = visibleItems.map { it.toCacheKey() }
        MediaCache.updateNavigationPriorities(clickedIndex, allKeys)

        val viewerItems = galleryItemsToViewerItems(visibleItems)
        mediaViewer.openGallery(
            viewerItems, clickedIndex,
            onPage = { shown ->
                // The grid under the viewer follows the item shown, so the flight back lands on its tile, whole
                val target = currentGridIndex["${shown.promptId}_${shown.filename}"]
                if (target != null) {
                    val layout = gridState.layoutInfo
                    val tile = layout.visibleItemsInfo.firstOrNull { it.index == target }
                    val whole = tile != null && tile.offset.y >= 0 &&
                        tile.offset.y + tile.size.height <= layout.viewportEndOffset - layout.afterContentPadding
                    if (!whole) scope.launch { gridState.scrollToItem(target) }
                }
            },
            onClosed = {
                MediaCache.setActiveView(ActiveView.GALLERY)
                viewerClosings++
            }
        )
    }

    // Create prefetch items list from gallery items
    val prefetchItems = remember(visibleItems) {
        visibleItems.map { item ->
            MediaCache.PrefetchItem(
                key = item.toCacheKey(),
                isVideo = item.isVideo,
                subfolder = item.subfolder,
                type = item.type
            )
        }
    }

    // Map each item's grid key (`promptId_filename_index`) to its position in `visibleItems` so
    // date header rows (`day-...`) do not shift the prefetch window as the user scrolls deeper.
    val itemIndexByGridKey = remember(visibleItems) {
        visibleItems.mapIndexed { idx, item ->
            "${item.promptId}_${item.filename}_${item.index}" to idx
        }.toMap()
    }

    // Track scroll position and update cache priorities with debounce
    // Only update when Gallery is the active view (not when MediaViewer is animating closed)
    LaunchedEffect(gridState.firstVisibleItemIndex, gridState.layoutInfo.visibleItemsInfo.size, itemIndexByGridKey, galleryColumns, viewerClosings) {
        if (prefetchItems.isNotEmpty() && MediaCache.isActiveView(ActiveView.GALLERY)) {
            // Debounce scroll updates to avoid excessive calls during fast scrolling
            kotlinx.coroutines.delay(100)
            val visibleIndices = gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? String)?.let { itemIndexByGridKey[it] }
            }
            val firstIdx = visibleIndices.minOrNull()
                ?: gridState.firstVisibleItemIndex.coerceIn(0, (prefetchItems.size - 1).coerceAtLeast(0))
            val count = visibleIndices.size.coerceAtLeast(4)
            MediaCache.updateGalleryPosition(
                firstVisibleIndex = firstIdx,
                visibleItemCount = count,
                allItems = prefetchItems,
                columnsInGrid = galleryColumns.columns
            )
        }
    }

    // Prefetch when items become available or change (e.g., after manual refresh)
    // Use first item's key as part of the effect key to detect list changes
    val itemsKey = remember(visibleItems) {
        if (visibleItems.isEmpty()) "" else "${visibleItems.size}_${visibleItems.first().promptId}"
    }
    LaunchedEffect(itemsKey) {
        if (visibleItems.isNotEmpty()) {
            val visibleIndices = gridState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                (info.key as? String)?.let { itemIndexByGridKey[it] }
            }
            val startIndex = (visibleIndices.minOrNull() ?: gridState.firstVisibleItemIndex)
                .coerceIn(0, (visibleItems.size - 1).coerceAtLeast(0))
            val endIndex = (startIndex + 24).coerceAtMost(visibleItems.size)
            val initialItems = visibleItems.subList(startIndex, endIndex).map { item ->
                MediaCache.PrefetchItem(
                    key = item.toCacheKey(),
                    isVideo = item.isVideo,
                    subfolder = item.subfolder,
                    type = item.type
                )
            }
            MediaCache.initialPrefetch(initialItems)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        if (showCacheSheet) {
            CacheManagementSheet(
                usedBytes = cacheUsedBytes,
                limitGb = cacheLimitGb,
                // Both of these walk the cache directory and delete files; on a phone holding
                // hundreds of videos that is long enough to freeze the screen if it runs here.
                onSelectLimit = { gb ->
                    LocalCachePolicy.setLimitGb(context, gb)
                    cacheLimitGb = gb
                    cacheScope.launch {
                        withContext(Dispatchers.IO) { MediaCache.trimToLimit(context) }
                        cacheUsedBytes = withContext(Dispatchers.IO) { MediaCache.diskUsageBytes(context) }
                    }
                },
                onClear = { showClearConfirm = true },
                onDismiss = { showCacheSheet = false }
            )
        }
        if (showClearConfirm) {
            AlertDialog(
                onDismissRequest = { showClearConfirm = false },
                title = { Text(stringResource(R.string.gal_cache_clear_title)) },
                text = {
                    val total = uiState.items.size
                    // Only favourites still in the list count: stale keys must not make this negative.
                    val favoritesCount = LocalCachePolicy.favoriteCount(
                        uiState.items.map { it.toCacheKey().keyString },
                        LocalCachePolicy.favorites(context)
                    )
                    val megabytes = cacheUsedBytes / (1024.0 * 1024.0)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.gal_cache_clear_body))
                        Text(
                            stringResource(
                                R.string.gal_cache_clear_detail,
                                LocalCachePolicy.removableCount(total, favoritesCount),
                                "%.0f".format(megabytes),
                                favoritesCount
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            stringResource(R.string.gal_cache_clear_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showClearConfirm = false
                            val favoritesCount = LocalCachePolicy.favoriteCount(
                                uiState.items.map { it.toCacheKey().keyString },
                                LocalCachePolicy.favorites(context)
                            )
                            val removed = LocalCachePolicy.removableCount(uiState.items.size, favoritesCount)
                            val before = cacheUsedBytes
                            cacheScope.launch {
                                val kept = withContext(Dispatchers.IO) {
                                    // Files only: the records stay in the list and in the phone's own store,
                                    // so entries the server forgot are not lost with the bytes.
                                    MediaCache.clearAll()
                                    MediaCache.diskUsageBytes(context)
                                }
                                galleryViewModel.onCacheCleared()
                                cacheUsedBytes = kept
                                val freedMb = ((before - kept).coerceAtLeast(0)) / (1024.0 * 1024.0)
                                Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.gal_cache_cleared,
                                        removed,
                                        "%.0f".format(freedMb)
                                    ),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) { Text(stringResource(R.string.gal_cache_clear_action)) }
                },
                dismissButton = {
                    OutlinedButton(onClick = { showClearConfirm = false }) {
                        Text(stringResource(R.string.gal_cancel))
                    }
                }
            )
        }
        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                title = {
                    Text(stringResource(R.string.gallery_delete_confirm_title, uiState.selectedItems.size))
                },
                text = { Text(stringResource(R.string.gallery_delete_confirm_text)) },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirm = false
                        galleryViewModel.deleteSelected()
                    }) {
                        Text(
                            stringResource(R.string.gallery_delete_confirm_action),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteConfirm = false }) {
                        Text(stringResource(R.string.button_cancel))
                    }
                }
            )
        }
        TopAppBar(
            title = {
                if (uiState.isSelectionMode) {
                    Text(
                        stringResource(R.string.gallery_selected_count, uiState.selectedItems.size),
                        maxLines = 1,
                        softWrap = false,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        stringResource(R.string.title_gallery),
                        modifier = Modifier.clickable {
                            scope.launch { gridState.animateScrollToItem(0) }
                        }
                    )
                }
            },
            windowInsets = WindowInsets(0, 0, 0, 0),
            navigationIcon = {
                if (uiState.isSelectionMode) {
                    IconButton(onClick = backAStep) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.button_cancel_selection))
                    }
                }
            },
            actions = {
                // In selection mode, action icons take the full width; hide the queue pill and status lamp
                // so the selected count title is not squeezed into vertical single-character wrap.
                if (!uiState.isSelectionMode) {
                    sh.hnet.comfychair.ui.components.QueueIndicatorPill(
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    ServerStatusLamp()
                }
                if (uiState.isSelectionMode) {
                    val allPicked = galleryViewModel.isEverythingSelected(visibleItems)
                    TextButton(
                        onClick = {
                            if (allPicked) galleryViewModel.clearSelection()
                            else galleryViewModel.selectItems(visibleItems)
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text(
                            stringResource(
                                if (allPicked) R.string.gallery_deselect_all else R.string.gallery_select_all
                            ),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    // Selection mode actions: Delete, Save, and Share
                    IconButton(onClick = { if (uiState.selectedItems.isNotEmpty()) showDeleteConfirm = true }) {
                        Icon(
                            Icons.Default.Delete,
                            contentDescription = stringResource(R.string.button_delete_history_item),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    IconButton(onClick = { galleryViewModel.saveSelectedToGallery(context) }) {
                        Icon(Icons.Default.Save, contentDescription = stringResource(R.string.button_save_image))
                    }
                    IconButton(onClick = { galleryViewModel.shareSelected(context) }) {
                        Icon(Icons.Default.Share, contentDescription = stringResource(R.string.button_share))
                    }
                } else {
                    // Normal mode actions: cache management, Select and Menu
                    IconButton(onClick = { galleryViewModel.enterSelectionMode() }) {
                        Icon(Icons.Default.Checklist, contentDescription = stringResource(R.string.button_gallery_select))
                    }
                    AppMenuDropdown(
                        onSettings = onNavigateToSettings,
                        onLogout = onLogout,
                        extraLabel = stringResource(R.string.cache_management_title),
                        extraIcon = Icons.Default.Delete,
                        onExtra = { showCacheSheet = true }
                    )
                }
            }
        )

        // Six categories no longer fit one screen: a plain Row squeezed the last chip into a
        // two-line sliver. They scroll instead, and every label stays on one line.
        androidx.compose.foundation.lazy.LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(GalleryCategory.values().size) { index ->
                val option = GalleryCategory.values()[index]
                FilterChip(
                    selected = category == option,
                    onClick = {
                        if (categoryName != option.name) {
                            // 先把换之前停的那一屏记下来（连拍要记住停在哪剧集、哪章、哪个项目）
                            categoryHistory = categoryHistory.push(
                                GallerySpot(categoryName, GalleryTree.encodePath(openSeriesId, openChapterId, openChainId))
                            )
                            categoryName = option.name
                            // 真的换了分类才收起连拍文件夹
                            openSeriesId = ""
                            openChapterId = ""
                            openChainId = ""
                        }
                        // Selection is invisible once it is filtered out, and deleting what the
                        // user cannot see is not a surprise worth keeping.
                        if (uiState.isSelectionMode) galleryViewModel.clearSelection()
                    },
                    // 默认选中底走 secondaryContainer，那是中性灰，换主题看不出来。
                    // 显式绑到主题浅底与深色前景，五套主题下选中的那个一眼可辨。
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    label = {
                        Text(
                            stringResource(option.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                )
            }
        }

        PullToRefreshBox(
            isRefreshing = uiState.isRefreshing,
            onRefresh = { galleryViewModel.manualRefresh() },
            modifier = Modifier.fillMaxSize()
        ) {
            // Always use LazyVerticalGrid for consistent nested scroll behavior with pull-to-refresh
            // Grouping has to happen in composition scope, not inside the grid DSL.
            val indexByKey = remember(visibleItems) {
                visibleItems.withIndex().associate { (i, it) ->
                    "${it.promptId}_${it.filename}" to i
                }
            }
            NoOverscrollContainer(modifier = Modifier.fillMaxSize()) {
                if (showingFolders) {
                    SequenceBrowser(
                        folders = sequenceFolders,
                        openSeriesId = openSeriesId,
                        openChapterId = openChapterId,
                        onOpenSeries = { openSeriesId = it },
                        onOpenChapter = { openChapterId = it },
                        onOpenProject = { openChainId = it },
                        onBack = backAStep,
                        modifier = Modifier.fillMaxSize()
                    )
                    return@NoOverscrollContainer
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(galleryColumns.columns),
                    state = gridState,
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        // Pinching changes the columns: spreading the fingers fewer, larger tiles, closing them more
                        .pinchColumns(galleryColumns) { next ->
                            galleryColumns = next
                            AppSettings.setGalleryColumns(context, next)
                        }
                ) {
                // 点进某个项目后，头一行是回路：不然只能靠返回键猜自己在哪一层。
                if (category == GalleryCategory.SEQUENCE && openChainId.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }, key = "sequence-back") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = backAStep,
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "‹ " + stringResource(R.string.gallery_sequence_back_parent),
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = visibleItems.size.toString() + " / " +
                                    (sequenceFolders.firstOrNull { it.chainId == openChainId }?.lastPosition
                                        ?: visibleItems.size),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (uiState.isLoading && visibleItems.isEmpty()) {
                    // Loading state - show as full-span item
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    }
                } else if (visibleItems.isEmpty()) {
                    // Empty state - show as full-span item
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    imageVector = Icons.Default.Image,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                                Text(
                                    text = stringResource(
                                        when (category) {
                                            GalleryCategory.VIDEO -> R.string.msg_gallery_empty_video
                                            GalleryCategory.FRAME -> R.string.msg_gallery_empty_frame
                                            GalleryCategory.FAVORITE -> R.string.msg_gallery_empty_favorite
                                            GalleryCategory.SEQUENCE -> R.string.msg_gallery_empty_sequence
                                            else -> R.string.msg_gallery_empty
                                        }
                                    ),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    // Gallery items
                    // Grouped by the day the phone first saw each item. Anything that predates
                    // metadata recording has no date and falls into one trailing block.
                    dayGroups.forEach { group ->
                        item(span = { GridItemSpan(maxLineSpan) }, key = "day-${group.first}") {
                            val dayKeys = remember(group.second) {
                                group.second.map { "${it.promptId}_${it.filename}" }.toSet()
                            }
                            val dayPicked = galleryViewModel.isEverythingSelected(group.second)
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = group.first,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))
                                if (uiState.isSelectionMode) {
                                    TextButton(
                                        onClick = {
                                            if (dayPicked) {
                                                galleryViewModel.selectItems(
                                                    visibleItems.filter {
                                                        "${it.promptId}_${it.filename}" !in dayKeys
                                                    }
                                                )
                                            } else {
                                                galleryViewModel.selectItems(group.second)
                                            }
                                        },
                                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            stringResource(
                                                if (dayPicked) R.string.gallery_deselect_day
                                                else R.string.gallery_select_day
                                            ),
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                        }
                        items(group.second, key = { "${it.promptId}_${it.filename}" }) { item ->
                            GalleryItemCard(
                            item = item,
                            isSelected = galleryViewModel.isItemSelected(item),
                            isFavorite = item.toCacheKey().keyString in favorites,
                            onToggleFavorite = { galleryViewModel.toggleFavorite(context, item) },
                            isOfflineMode = isOfflineMode,
                            isSelectionMode = uiState.isSelectionMode,
                            retrySignal = tileRetrySignal,
                            onTap = {
                                if (uiState.isSelectionMode) {
                                    // In selection mode, tap toggles selection
                                    galleryViewModel.toggleSelection(item)
                                } else {
                                    // Normal mode, tap opens MediaViewer at this item's place in
                                    // the filtered list rather than its place in the grid.
                                    launchMediaViewer(
                                        indexByKey["${item.promptId}_${item.filename}"] ?: -1
                                    )
                                }
                            },
                            onLongPress = {
                                // Long press enters selection mode and selects this item
                                galleryViewModel.toggleSelection(item)
                            }
                        )
                        }
                    }
                }
                }
            }
        }
    }
}

private val GALLERY_DAY_FORMAT: DateFormat = DateFormat.getDateInstance(DateFormat.MEDIUM)

/** One bucket per calendar day, in list order, plus a block for undated items. */
private fun groupByDay(
    context: android.content.Context,
    items: List<GalleryItem>
): List<Pair<String, List<GalleryItem>>> {
    val today = startOfDay(System.currentTimeMillis())
    val yesterday = today - 86_400_000L
    val buckets = LinkedHashMap<String, MutableList<GalleryItem>>()
    for (item in items) {
        val label = when {
            item.createdAt <= 0L -> context.getString(R.string.gallery_date_earlier)
            item.createdAt >= today -> context.getString(R.string.gallery_date_today)
            item.createdAt >= yesterday -> context.getString(R.string.gallery_date_yesterday)
            else -> GALLERY_DAY_FORMAT.format(Date(item.createdAt))
        }
        buckets.getOrPut(label) { mutableListOf() }.add(item)
    }
    return buckets.map { it.key to it.value }
}

private fun startOfDay(time: Long): Long = Calendar.getInstance().apply {
    timeInMillis = time
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

/**
 * Gallery item card with lazy bitmap loading.
 * Bitmaps are loaded from MediaCache on-demand.
 */
@Composable
private fun GalleryItemCard(
    item: GalleryItem,
    isSelected: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    isOfflineMode: Boolean = false,
    /** Selection mode takes every tap for picking, even on a placeholder tile. */
    isSelectionMode: Boolean = false,
    /** Bumped when failed loads should be tried again (reconnected, list reloaded). */
    retrySignal: Int = 0,
    onTap: () -> Unit,
    onLongPress: () -> Unit
) {
    // Create cache key directly from item's stable properties
    val cacheKey = item.toCacheKey()
    // A tile is ~190dp wide; decoding the 2K original for it is pure waste.
    val tileTargetPx = with(LocalDensity.current) { 190.dp.roundToPx() }
    // Tapping the placeholder asks for this one tile again
    var retryTick by remember(item.promptId, item.filename) { mutableIntStateOf(0) }
    val (bitmap, isLoading) = rememberLazyBitmap(
        cacheKey = cacheKey,
        isVideo = item.isVideo,
        subfolder = item.subfolder,
        type = item.type,
        targetPx = tileTargetPx,
        localPath = item.localPath,
        retrySignal = retrySignal + retryTick
    )

    // A record the server no longer lists, with no file on the phone and none served: the tile keeps its
    // place and says so (tap to try again, long press to select and delete) instead of vanishing.
    val missing = showsMissingPlaceholder(
        localOnly = item.localOnly,
        hasBitmap = bitmap != null,
        isLoading = isLoading,
        hasLocalPath = item.localPath != null,
        connected = ConnectionManager.clientOrNull != null,
        offlineMode = isOfflineMode,
        subfolderUnknown = item.subfolderUnknown
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .mediaOrigin(
                key = mediaOriginKey(item.promptId, item.filename),
                corner = 12.dp,
                still = bitmap
            )
            .then(
                if (isSelected) {
                    Modifier.border(
                        width = 3.dp,
                        color = MaterialTheme.colorScheme.primary,
                        shape = MaterialTheme.shapes.medium
                    )
                } else {
                    Modifier
                }
            )
            .pointerInput(missing, isSelectionMode) {
                detectTapGestures(
                    onTap = { if (missing && !isSelectionMode) retryTick++ else onTap() },
                    onLongPress = { onLongPress() }
                )
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Thumbnail from cache
            when {
                bitmap != null -> {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = if (item.isVideo) {
                            stringResource(R.string.content_description_gallery_video_thumbnail)
                        } else {
                            stringResource(R.string.content_description_gallery_thumbnail)
                        },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                }
                isLoading -> {
                    // Loading placeholder
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.dp
                        )
                    }
                }
                else -> {
                    // Fallback placeholder: a record neither the phone nor the server can show says so and
                    // offers a retry; offline mode says it is not cached; anything else keeps the plain icon.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (missing || isOfflineMode) {
                                Icons.Default.CloudOff
                            } else if (item.isVideo) {
                                Icons.Default.PlayArrow
                            } else {
                                Icons.Default.Image
                            },
                            contentDescription = if (missing) {
                                stringResource(R.string.gallery_missing_title)
                            } else if (isOfflineMode) {
                                stringResource(R.string.content_description_not_cached)
                            } else {
                                null
                            },
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        )
                        if (missing) {
                            Text(
                                stringResource(R.string.gallery_missing_title),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 6.dp, start = 6.dp, end = 6.dp)
                            )
                            Text(
                                stringResource(R.string.gallery_missing_retry),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 2.dp)
                            )
                        } else if (isOfflineMode) Text(
                            stringResource(R.string.msg_gallery_offline_unavailable),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }
            }

            // Favourite: the only item-level flag the user controls, and the only exemption from
            // size-driven eviction.
            IconButton(
                onClick = onToggleFavorite,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(32.dp)
                    .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            ) {
                Icon(
                    imageVector = if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(
                        if (isFavorite) R.string.favorite_remove else R.string.favorite_add
                    ),
                    tint = if (isFavorite) MaterialTheme.colorScheme.error else Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }

            // Selection indicator
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .size(24.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = stringResource(R.string.label_item_selected),
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Cached-only: the server forgot this one, the phone still has it.
            if (item.localOnly && item.cachedCopy && !missing) Surface(
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                shape = RoundedCornerShape(6.dp)
            ) {
                Text(
                    stringResource(R.string.gallery_badge_cached),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }

            // Video indicator (only show when not selected and not loading)
            if (item.isVideo && !isSelected && bitmap != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(48.dp)
                        .background(Color.Black.copy(alpha = 0.5f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.content_description_video),
                        tint = Color.White,
                        modifier = Modifier.size(32.dp)
                    )
                }

                // Video duration badge at bottom end
                val cardContext = LocalContext.current
                val durationMs = item.durationMs.takeIf { it > 0 } ?: MediaCache.getVideoDurationMs(cacheKey, cardContext)
                if (durationMs != null && durationMs > 0) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp),
                        color = Color.Black.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = formatPlaybackTime(durationMs, roundUp = true),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Cache management sheet: the cache is disposable, so the only decisions are how big it may grow
 * and when to empty it. Anything the user wants to keep goes to the system gallery instead.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CacheManagementSheet(
    usedBytes: Long,
    limitGb: Long,
    onSelectLimit: (Long) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(R.string.cache_management_title),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(modifier = Modifier.height(16.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalCachePolicy.limitOptionsGb.forEach { gb ->
                    FilterChip(
                        selected = gb == limitGb,
                        onClick = { onSelectLimit(gb) },
                        label = {
                            Text(
                                text = if (gb <= 0L) stringResource(R.string.cache_limit_unlimited)
                                else "${gb}GB"
                            )
                        },
                        // 与图库顶部分类筛选同一套：选中跟随主题色，不再落到中性灰。
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(
                    R.string.cache_used_format,
                    Formatter.formatShortFileSize(context, usedBytes),
                    if (limitGb <= 0L) stringResource(R.string.cache_limit_unlimited) else "${limitGb}GB"
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onClear) {
                Text(
                    text = stringResource(R.string.button_clear_cache),
                    color = MaterialTheme.colorScheme.error
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

/** What the gallery grid is showing. Favourites is a filter, not a second list. */
private enum class GalleryCategory(@StringRes val labelRes: Int) {
    ALL(R.string.gallery_filter_all),
    IMAGE(R.string.gallery_filter_image),
    VIDEO(R.string.gallery_filter_video),
    FRAME(R.string.gallery_filter_frame),
    FAVORITE(R.string.gallery_filter_favorite),
    /** Segments submitted while 连拍 was on; recognised by the phone's own record. */
    SEQUENCE(R.string.gallery_filter_sequence)
}

/** Formats a video's duration in ms as m:ss, or h:mm:ss. */
private fun formatPlaybackTime(ms: Long, roundUp: Boolean = false): String {
    val totalSeconds = if (roundUp) (ms + 999) / 1000 else ms / 1000
    val hours = totalSeconds / 3600
    val minutes = totalSeconds % 3600 / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

/** 连拍页一层里的一张卡：剧集、章节、项目文件夹长得一样，只是图标与副标题不同。 */
private data class SequenceCard(
    val key: String,
    val icon: String,
    val title: String,
    val detail: String,
    val warn: Boolean = false,
    val onClick: () -> Unit
)

/**
 * 连拍页的三层浏览：第一层是剧集与独立项目平列，点进剧集看章节，点进章节看项目文件夹；
 * 点开项目文件夹才进原来的分段网格。
 *
 * 没有剧集章节信息的老链与独立项目留在第一层，和剧集卡排在同一列里，避免老视频找不到。
 */
@Composable
private fun SequenceBrowser(
    folders: List<GallerySequenceFolder>,
    openSeriesId: String,
    openChapterId: String,
    onOpenSeries: (String) -> Unit,
    onOpenChapter: (String) -> Unit,
    onOpenProject: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        openSeriesId.isEmpty() -> {
            val cards = GalleryTree.firstLevelOf(folders).map { row ->
                when (row) {
                    is GalleryFirstRow.Series -> SequenceCard(
                        key = "series:" + row.group.id,
                        icon = "🎞",
                        title = row.group.name.ifBlank { stringResource(R.string.gallery_sequence_series_default) },
                        detail = stringResource(
                            R.string.gallery_sequence_series_summary,
                            row.group.chapterCount,
                            row.group.projectCount,
                            row.group.videoCount
                        ),
                        onClick = { onOpenSeries(row.group.id) }
                    )
                    is GalleryFirstRow.Project -> projectFolderCard(row.folder) { onOpenProject(row.folder.chainId) }
                }
            }
            SequenceCardList(
                cards = cards,
                heading = null,
                onBack = null,
                empty = stringResource(R.string.gallery_sequence_projects_empty),
                modifier = modifier
            )
        }
        openChapterId.isEmpty() -> {
            val cards = GalleryTree.chaptersOf(folders, openSeriesId).map { chapter ->
                SequenceCard(
                    key = "chapter:" + chapter.id,
                    icon = "📁",
                    title = chapter.name.ifBlank { stringResource(R.string.gallery_sequence_chapter_default) },
                    detail = stringResource(
                        R.string.gallery_sequence_chapter_summary,
                        chapter.projectCount,
                        chapter.videoCount
                    ),
                    onClick = { onOpenChapter(chapter.id) }
                )
            }
            val heading = folders.firstOrNull { it.seriesId == openSeriesId }?.seriesName.orEmpty()
            SequenceCardList(
                cards = cards,
                heading = heading.takeIf { it.isNotBlank() },
                onBack = onBack,
                empty = stringResource(R.string.gallery_sequence_chapters_empty),
                modifier = modifier
            )
        }
        else -> {
            val cards = GalleryTree.projectsOf(folders, openSeriesId, openChapterId)
                .map { projectFolderCard(it) { onOpenProject(it.chainId) } }
            val heading = folders
                .firstOrNull { it.seriesId == openSeriesId && it.chapterId == openChapterId }
                ?.chapterName.orEmpty()
            SequenceCardList(
                cards = cards,
                heading = heading.takeIf { it.isNotBlank() },
                onBack = onBack,
                empty = stringResource(R.string.gallery_sequence_projects_empty),
                modifier = modifier
            )
        }
    }
}

@Composable
private fun projectFolderCard(folder: GallerySequenceFolder, onClick: () -> Unit): SequenceCard {
    val missing = (folder.lastPosition - folder.count).coerceAtLeast(0)
    val detail = buildString {
        append(stringResource(R.string.gallery_sequence_project_count, folder.count))
        if (missing > 0) {
            append(" · ")
            append(stringResource(R.string.gallery_sequence_missing, missing))
        }
    }
    return SequenceCard(
        key = "project:" + folder.chainId,
        icon = "🎬",
        title = folder.name.ifBlank { folder.chainId },
        detail = detail,
        warn = missing > 0,
        onClick = onClick
    )
}

@Composable
private fun SequenceCardList(
    cards: List<SequenceCard>,
    heading: String?,
    onBack: (() -> Unit)?,
    empty: String,
    modifier: Modifier = Modifier
) {
    if (cards.isEmpty() && onBack == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = null,
                    modifier = Modifier.size(64.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = empty,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (onBack != null) {
            item(key = "back") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onBack,
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text(
                            text = "‹ " + stringResource(R.string.gallery_sequence_back_parent),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                    if (!heading.isNullOrBlank()) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = heading,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                }
            }
        }
        if (cards.isEmpty()) {
            item(key = "empty") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = empty,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        lazyItems(cards, key = { it.key }) { card ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { card.onClick() },
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = card.icon, fontSize = 22.sp)
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = card.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = card.detail,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (card.warn) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = "›",
                        fontSize = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** The key a tile has in the grid (and the list the viewer shows). */
private fun GalleryItem.toGridKey(): String = "${promptId}_${filename}"

/**
 * Pinching the grid changes its columns, as the family's Gallery: spreading the fingers shows fewer, larger tiles,
 * closing them more. A single finger is left to the grid (taps, scrolling, pull to refresh); only while two or more
 * fingers are down are the moves taken over.
 */
@Composable
private fun Modifier.pinchColumns(current: GalleryColumns, onChange: (GalleryColumns) -> Unit): Modifier {
    val step by rememberUpdatedState(current)
    val change by rememberUpdatedState(onChange)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            var zoom = 1f
            while (true) {
                val event = awaitPointerEvent()
                if (event.changes.none { it.pressed }) break
                if (event.changes.count { it.pressed } >= 2) {
                    val factor = event.calculateZoom()
                    if (factor != 1f) {
                        zoom *= factor
                        val (next, base) = PinchSteps.track(step, zoom)
                        zoom = base
                        if (next != null) change(next)
                        event.changes.forEach { if (it.positionChanged()) it.consume() }
                    }
                }
            }
        }
    }
}
