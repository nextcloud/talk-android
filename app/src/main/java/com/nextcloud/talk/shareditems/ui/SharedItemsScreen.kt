/*
 * Nextcloud Talk - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

@file:Suppress("TooManyFunctions")

package com.nextcloud.talk.shareditems.ui

import android.content.res.Configuration
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.nextcloud.talk.R
import com.nextcloud.talk.components.StandardAppBar
import com.nextcloud.talk.shareditems.model.SharedDeckCardItem
import com.nextcloud.talk.shareditems.model.SharedFileItem
import com.nextcloud.talk.shareditems.model.SharedItem
import com.nextcloud.talk.shareditems.model.SharedItemType
import com.nextcloud.talk.shareditems.model.SharedItems
import com.nextcloud.talk.shareditems.model.SharedLocationItem
import com.nextcloud.talk.shareditems.model.SharedOtherItem
import com.nextcloud.talk.shareditems.model.SharedPinnedItem
import com.nextcloud.talk.shareditems.model.SharedPollItem
import com.nextcloud.talk.shareditems.repositories.SharedItemsRepositoryImpl
import com.nextcloud.talk.shareditems.viewmodels.SharedItemsViewModel
import com.nextcloud.talk.shareditems.viewmodels.SharedItemsViewModel.NextPageState
import com.nextcloud.talk.ui.LocalImageAuthHeader
import com.nextcloud.talk.ui.chat.DateHeaderLabel
import com.nextcloud.talk.ui.chat.GridPlayBadge
import com.nextcloud.talk.ui.theme.mimetypeIconTint
import com.nextcloud.talk.ui.withAuthHeader
import com.nextcloud.talk.utils.DrawableUtils
import com.nextcloud.talk.utils.Mimetype
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val MIN_GRID_COLUMNS = 3
private const val MIN_GRID_CELL_SIZE_DP = 120

/** One page ahead, so the next page is usually loaded before a fling reaches the end of the list. */
private const val LOAD_MORE_THRESHOLD = SharedItemsRepositoryImpl.BATCH_SIZE

/** About one page ahead in the media grid, whose rows hold several items. */
private const val MEDIA_LOAD_MORE_THRESHOLD = LOAD_MORE_THRESHOLD / MIN_GRID_COLUMNS

private const val LIST_ICON_SIZE_DP = 50
private const val PREVIEW_CORNER_RADIUS_DP = 4
private const val CAPTION_BACKGROUND_ALPHA = 0.55f
private const val GRID_FILE_ICON_SIZE_DP = 48

/** The order of the tabs, and the label of each. */
private val tabTypes: List<Pair<SharedItemType, Int>> = listOf(
    SharedItemType.MEDIA to R.string.shared_items_media,
    SharedItemType.FILE to R.string.shared_items_file,
    SharedItemType.AUDIO to R.string.shared_items_audio,
    SharedItemType.RECORDING to R.string.shared_items_recording,
    SharedItemType.VOICE to R.string.shared_items_voice,
    SharedItemType.POLL to R.string.shared_items_poll,
    SharedItemType.PINNED to R.string.pinned,
    SharedItemType.LOCATION to R.string.nc_shared_items_location,
    SharedItemType.DECKCARD to R.string.nc_shared_items_deck_card,
    SharedItemType.OTHER to R.string.shared_items_other
)

class SharedItemsScreenCallbacks(
    val onTypeSelected: (SharedItemType) -> Unit,
    val onRetry: () -> Unit,
    val onLoadMore: () -> Unit,
    val onItemClick: (SharedItem) -> Unit,
    /** Opens the chat at the message that shared the item. */
    val onGoToMessage: (SharedItem) -> Unit,
    /** Null when the user may not unpin messages, which then show no button to unpin them. */
    val onUnpinClick: ((SharedPinnedItem) -> Unit)?
) {
    /** For the items of a type that is not selected, as [onLoadMore] loads the items of the selected type. */
    fun withoutLoadMore() =
        SharedItemsScreenCallbacks(onTypeSelected, onRetry, {}, onItemClick, onGoToMessage, onUnpinClick)
}

/**
 * @param loadedItems the items loaded so far per type, shown on the pages of the types that are not selected
 * @param isDownloading whether the file with the given id is being downloaded, to show a progress indicator on it
 */
@Suppress("LongParameterList")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedItemsScreen(
    title: String,
    viewState: SharedItemsViewModel.ViewState,
    loadedItems: Map<SharedItemType, SharedItems> = emptyMap(),
    isDownloading: (fileId: String) -> Flow<Boolean>,
    snackbarHostState: SnackbarHostState,
    callbacks: SharedItemsScreenCallbacks
) {
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val typesLoadedState = viewState as? SharedItemsViewModel.TypesLoadedState
    val selectedType = typesLoadedState?.selectedType
    // Another type may not fill the screen, and then the hidden app bar could not be scrolled back.
    LaunchedEffect(selectedType) {
        scrollBehavior.state.heightOffset = 0f
    }
    val tabs = remember(typesLoadedState?.types) {
        tabTypes.filter { (type, _) -> typesLoadedState?.types?.contains(type) == true }
    }
    val selectedIndex = tabs.indexOfFirst { (type, _) -> type == selectedType }.coerceAtLeast(0)
    // A new pager state when the tabs change, so its pages always match them.
    val pagerState = key(tabs) { rememberPagerState(initialPage = selectedIndex) { tabs.size } }
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        snackbarHost = { SnackbarHost(snackbarHostState, modifier = Modifier.navigationBarsPadding()) },
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
        topBar = {
            Column {
                StandardAppBar(
                    title = title,
                    menuItems = null,
                    // The same color while scrolled, so the app bar keeps matching the tabs below it.
                    colors = TopAppBarDefaults.topAppBarColors(
                        scrolledContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    scrollBehavior = scrollBehavior
                )
                if (typesLoadedState != null) {
                    SharedItemsTabs(
                        tabs = tabs,
                        selectedIndex = pagerState.currentPage,
                        onTypeSelected = callbacks.onTypeSelected
                    )
                }
            }
        }
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.surface)
        ) {
            when (viewState) {
                SharedItemsViewModel.TypesErrorState ->
                    ErrorView(onRetry = callbacks.onRetry, modifier = Modifier.align(Alignment.Center))

                SharedItemsViewModel.NoSharedItemsState ->
                    EmptyView(modifier = Modifier.align(Alignment.Center))

                is SharedItemsViewModel.TypesLoadedState ->
                    SharedItemsPager(viewState, loadedItems, tabs, selectedIndex, pagerState, isDownloading, callbacks)

                SharedItemsViewModel.InitialState ->
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

/**
 * One page per tab. A page swiped to selects its type once the pager settles, and a selected type scrolls the pager to
 * its page. The pages of the other types show the items loaded for them before, without loading more.
 */
@Suppress("LongParameterList")
@Composable
private fun SharedItemsPager(
    state: SharedItemsViewModel.TypesLoadedState,
    loadedItems: Map<SharedItemType, SharedItems>,
    tabs: List<Pair<SharedItemType, Int>>,
    selectedIndex: Int,
    pagerState: PagerState,
    isDownloading: (fileId: String) -> Flow<Boolean>,
    callbacks: SharedItemsScreenCallbacks
) {
    LaunchedEffect(pagerState, selectedIndex) {
        if (pagerState.settledPage != selectedIndex) {
            pagerState.animateScrollToPage(selectedIndex)
        }
    }
    val currentTabs by rememberUpdatedState(tabs)
    val currentSelectedType by rememberUpdatedState(state.selectedType)
    val currentOnTypeSelected by rememberUpdatedState(callbacks.onTypeSelected)
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .collect { page ->
                val type = currentTabs.getOrNull(page)?.first
                if (type != null && type != currentSelectedType) {
                    currentOnTypeSelected(type)
                }
            }
    }
    val unselectedCallbacks = remember(callbacks) { callbacks.withoutLoadMore() }
    HorizontalPager(
        state = pagerState,
        modifier = Modifier.fillMaxSize(),
        key = { page -> tabs[page].first }
    ) { page ->
        val type = tabs[page].first
        val isSelected = type == state.selectedType
        val pageState = if (isSelected) {
            state as? SharedItemsViewModel.LoadedState
        } else {
            loadedItems[type]?.let { items -> SharedItemsViewModel.LoadedState(state.types, type, items) }
        }
        Box(modifier = Modifier.fillMaxSize()) {
            when {
                // The same call for the selected and the other pages, so a page keeps its list once selected, and
                // the scroll position the pager saved for it when it is swiped back in.
                pageState != null ->
                    SharedItemsContent(pageState, isDownloading, if (isSelected) callbacks else unselectedCallbacks)

                isSelected && state is SharedItemsViewModel.ItemsErrorState ->
                    ErrorView(onRetry = callbacks.onRetry, modifier = Modifier.align(Alignment.Center))

                else -> CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun SharedItemsTabs(
    tabs: List<Pair<SharedItemType, Int>>,
    selectedIndex: Int,
    onTypeSelected: (SharedItemType) -> Unit
) {
    val containerColor = MaterialTheme.colorScheme.surface
    // Keeps the tabs clear of a display cutout in landscape.
    Box(
        modifier = Modifier
            .background(containerColor)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
    ) {
        PrimaryScrollableTabRow(
            selectedTabIndex = selectedIndex,
            containerColor = containerColor,
            edgePadding = 0.dp
        ) {
            tabs.forEachIndexed { index, (type, labelRes) ->
                Tab(
                    selected = index == selectedIndex,
                    onClick = { if (index != selectedIndex) onTypeSelected(type) },
                    text = { Text(stringResource(labelRes)) }
                )
            }
        }
    }
}

@Composable
private fun SharedItemsContent(
    state: SharedItemsViewModel.LoadedState,
    isDownloading: (fileId: String) -> Flow<Boolean>,
    callbacks: SharedItemsScreenCallbacks
) {
    val sections = remember(state.items.items, state.selectedType) {
        sectionsByMonth(state.items.items, state.selectedType, ZoneId.systemDefault())
    }
    val pageCursor = state.items.lastSeenId
    when {
        // e.g. after its last pinned message was unpinned while another type was shown
        state.items.items.isEmpty() && !state.items.moreItemsExisting ->
            Box(modifier = Modifier.fillMaxSize()) {
                EmptyView(modifier = Modifier.align(Alignment.Center))
            }

        state.selectedType == SharedItemType.MEDIA ->
            SharedMediaGrid(sections, state.nextPageState, pageCursor, isDownloading, callbacks)

        else -> SharedItemsList(sections, state.nextPageState, pageCursor, isDownloading, callbacks)
    }
}

/** The media in rows of equal height, where each item keeps its aspect ratio as far as possible. */
@Composable
private fun SharedMediaGrid(
    sections: List<SharedItemsSection>,
    nextPageState: NextPageState,
    pageCursor: Int?,
    isDownloading: (fileId: String) -> Flow<Boolean>,
    callbacks: SharedItemsScreenCallbacks
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val targetAspectRatio = targetRowAspectRatio(maxWidth.value, MIN_GRID_CELL_SIZE_DP.toFloat(), MIN_GRID_COLUMNS)
        val sectionRows = remember(sections, targetAspectRatio) {
            sections.map { section ->
                section to justifiedRows(section.items.filterIsInstance<SharedFileItem>(), targetAspectRatio)
            }
        }
        val listState = rememberStickyHeaderListState()
        LoadMoreEffect(listState, pageCursor, MEDIA_LOAD_MORE_THRESHOLD, callbacks.onLoadMore)
        LazyColumn(
            state = listState,
            contentPadding = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues(),
            modifier = Modifier.fillMaxSize()
        ) {
            sectionRows.forEach { (section, rows) ->
                section.month?.let { month ->
                    stickyHeader(key = section.headerKey) { MonthHeader(month) }
                }
                items(rows, key = { row -> row.items.first().stableKey() }) { row ->
                    SharedMediaGridRow(row, targetAspectRatio, isDownloading, callbacks)
                }
            }
            if (nextPageState != NextPageState.IDLE) {
                item {
                    NextPageFooter(nextPageState, callbacks.onRetry)
                }
            }
        }
    }
}

/** A complete row fills the width, while the last one of a section keeps the height of a complete row. */
@Composable
private fun SharedMediaGridRow(
    row: MediaGridRow,
    targetAspectRatio: Float,
    isDownloading: (fileId: String) -> Flow<Boolean>,
    callbacks: SharedItemsScreenCallbacks
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(if (row.fillsWidth) row.aspectRatio else targetAspectRatio)
    ) {
        row.items.zip(row.aspectRatios).forEach { (item, aspectRatio) ->
            key(item.stableKey()) {
                SharedMediaGridItem(
                    item = item,
                    isDownloading = item.collectIsDownloading(isDownloading),
                    callbacks = callbacks,
                    modifier = Modifier
                        .weight(aspectRatio)
                        .fillMaxHeight()
                )
            }
        }
        if (!row.fillsWidth) {
            Spacer(modifier = Modifier.weight(targetAspectRatio - row.aspectRatio))
        }
    }
}

@Composable
private fun SharedItemsList(
    sections: List<SharedItemsSection>,
    nextPageState: NextPageState,
    pageCursor: Int?,
    isDownloading: (fileId: String) -> Flow<Boolean>,
    callbacks: SharedItemsScreenCallbacks
) {
    val listState = rememberStickyHeaderListState()
    LoadMoreEffect(listState, pageCursor, LOAD_MORE_THRESHOLD, callbacks.onLoadMore)
    LazyColumn(
        state = listState,
        contentPadding = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom).asPaddingValues(),
        modifier = Modifier.fillMaxSize()
    ) {
        sections.forEach { section ->
            section.month?.let { month ->
                stickyHeader(key = section.headerKey) { MonthHeader(month) }
            }
            items(section.items, key = { it.stableKey() }) { item ->
                SharedListItem(
                    item = item,
                    isDownloading = (item as? SharedFileItem)?.collectIsDownloading(isDownloading) == true,
                    callbacks = callbacks
                )
            }
        }
        if (nextPageState != NextPageState.IDLE) {
            item {
                NextPageFooter(nextPageState, callbacks.onRetry)
            }
        }
    }
}

/**
 * A list state that prefetches items without the default cache window, to work around a bug in Compose foundation
 * 1.13: with sticky headers, the cache window composes every item between the last pinned header and the next one at
 * once when the next header gets pinned, so scrolling from one month into the next stalls on all items of a month.
 * The deprecated prefetch strategy can be dropped once Compose fixes this.
 */
@Suppress("DEPRECATION")
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun rememberStickyHeaderListState(): LazyListState =
    rememberLazyListState(prefetchStrategy = remember { LazyListPrefetchStrategy() })

private fun SharedFileItem.isVideo(): Boolean = mimeType.startsWith(Mimetype.VIDEO_PREFIX)

/** The localized month and year, like the date headers in the chat. */
@Composable
private fun MonthHeader(month: YearMonth) {
    val locale = LocalConfiguration.current.locales[0]
    val title = remember(month, locale) {
        val pattern = DateFormat.getBestDateTimePattern(locale, "MMMMyyyy")
        month.format(DateTimeFormatter.ofPattern(pattern, locale))
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .semantics { heading() },
        contentAlignment = Alignment.Center
    ) {
        DateHeaderLabel(text = title)
    }
}

/** The item [id] repeats when a file, location or card was shared several times, unlike the message id. */
private fun SharedItem.stableKey(): String = "message-$messageId"

@Composable
private fun SharedFileItem.collectIsDownloading(isDownloading: (fileId: String) -> Flow<Boolean>): Boolean {
    val flow = remember(id) { isDownloading(id) }
    return flow.collectAsStateWithLifecycle(initialValue = false).value
}

/**
 * Calls [onLoadMore] when the end of the list comes within [threshold] rows. It also runs after each page, identified
 * by its [pageCursor], and for a new [onLoadMore], so pages keep loading while the list does not fill the screen, even
 * when a page leaves the number of shown rows unchanged.
 */
@Composable
private fun LoadMoreEffect(state: LazyListState, pageCursor: Int?, threshold: Int, onLoadMore: () -> Unit) {
    LaunchedEffect(state, pageCursor, onLoadMore) {
        snapshotFlow {
            (state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to state.layoutInfo.totalItemsCount
        }
            .distinctUntilChanged()
            .collect { (lastVisible, total) ->
                if (lastVisible >= total - threshold) onLoadMore()
            }
    }
}

/**
 * Opens [item] on a tap, and on a long press shows a menu to go to the message that shared it.
 *
 * @param contentModifier applied to the area that reacts to taps and long presses
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SharedItemContainer(
    item: SharedItem,
    callbacks: SharedItemsScreenCallbacks,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }
    val goToMessage = stringResource(R.string.pinned_go_to_message)
    Box(modifier = modifier) {
        Box(
            modifier = contentModifier.combinedClickable(
                onLongClickLabel = goToMessage,
                onLongClick = { showMenu = true },
                onClick = { callbacks.onItemClick(item) }
            ),
            content = content
        )
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(
                text = { Text(goToMessage) },
                onClick = {
                    showMenu = false
                    callbacks.onGoToMessage(item)
                }
            )
        }
    }
}

@Composable
private fun SharedMediaGridItem(
    item: SharedFileItem,
    isDownloading: Boolean,
    callbacks: SharedItemsScreenCallbacks,
    modifier: Modifier
) {
    SharedItemContainer(
        item = item,
        callbacks = callbacks,
        modifier = modifier,
        contentModifier = Modifier
            .fillMaxSize()
            .padding(2.dp)
            .clip(RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            FilePreview(item, GRID_FILE_ICON_SIZE_DP.dp, Modifier.fillMaxSize())
            if (item.isVideo()) {
                GridPlayBadge()
            }
            if (item.actorName.isNotEmpty()) {
                ActorCaption(item.actorName, Modifier.align(Alignment.BottomCenter))
            }
            if (isDownloading) {
                CircularProgressIndicator()
            }
        }
    }
}

/** The name of who shared a media item, readable on any preview. */
@Composable
private fun ActorCaption(actorName: String, modifier: Modifier = Modifier) {
    Text(
        text = actorName,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.SemiBold,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = CAPTION_BACKGROUND_ALPHA))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

/**
 * The preview of [item], or the icon of its file type while there is none.
 *
 * @param iconSize the size of the file type icon, or null to fill the preview
 */
@Composable
private fun FilePreview(item: SharedFileItem, iconSize: Dp?, modifier: Modifier) {
    val iconRes = DrawableUtils.getDrawableResourceIdForMimeType(item.mimeType)
    var isPreviewLoaded by remember(item.previewLink) { mutableStateOf(false) }
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (!isPreviewLoaded) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = if (item.previewAvailable) null else item.name,
                tint = mimetypeIconTint(iconRes),
                modifier = if (iconSize != null) Modifier.size(iconSize) else Modifier.fillMaxSize()
            )
        }
        if (item.previewAvailable) {
            val request = ImageRequest.Builder(LocalContext.current)
                .data(item.previewLink)
                .withAuthHeader(LocalImageAuthHeader.current)
                .crossfade(true)
                .build()
            AsyncImage(
                model = request,
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                onSuccess = { isPreviewLoaded = true },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun SharedListItem(item: SharedItem, isDownloading: Boolean, callbacks: SharedItemsScreenCallbacks) {
    SharedItemContainer(item = item, callbacks = callbacks, contentModifier = Modifier.fillMaxWidth()) {
        SharedListItemRow(item, isDownloading, callbacks)
    }
}

@Composable
private fun SharedListItemRow(item: SharedItem, isDownloading: Boolean, callbacks: SharedItemsScreenCallbacks) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(LIST_ICON_SIZE_DP.dp),
            contentAlignment = Alignment.Center
        ) {
            SharedListItemIcon(item, callbacks.onUnpinClick)
            if (isDownloading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                fontSize = 16.sp,
                color = colorResource(R.color.high_emphasis_text),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = metadataLine(item),
                fontSize = 14.sp,
                color = colorResource(R.color.textColorMaxContrast),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun metadataLine(item: SharedItem): String {
    val parts = buildList {
        if (item is SharedFileItem) add(Formatter.formatShortFileSize(LocalContext.current, item.fileSize))
        add(item.dateTime)
        add(item.actorName)
    }
    return parts.joinToString(separator = " | ")
}

@Composable
private fun SharedListItemIcon(item: SharedItem, onUnpinClick: ((SharedPinnedItem) -> Unit)?) {
    val iconModifier = Modifier
        .fillMaxSize()
        .padding(4.dp)
    when (item) {
        is SharedFileItem -> FilePreview(
            item,
            iconSize = null,
            modifier = iconModifier.clip(RoundedCornerShape(PREVIEW_CORNER_RADIUS_DP.dp))
        )
        is SharedPollItem -> TypeIcon(R.drawable.ic_baseline_bar_chart_24, iconModifier)
        is SharedLocationItem -> TypeIcon(R.drawable.ic_baseline_location_on_24, iconModifier)
        is SharedDeckCardItem -> TypeIcon(R.drawable.ic_baseline_deck_24, iconModifier)
        is SharedOtherItem -> TypeIcon(R.drawable.ic_mimetype_file, iconModifier)
        is SharedPinnedItem -> if (onUnpinClick != null) {
            IconButton(onClick = { onUnpinClick(item) }) {
                Icon(
                    painter = painterResource(R.drawable.keep_off_24px),
                    contentDescription = stringResource(R.string.unpin_message),
                    tint = colorResource(R.color.high_emphasis_menu_icon)
                )
            }
        } else {
            TypeIcon(R.drawable.keep_off_24px, iconModifier)
        }
    }
}

@Composable
private fun TypeIcon(@DrawableRes iconRes: Int, modifier: Modifier) {
    Icon(
        painter = painterResource(iconRes),
        contentDescription = null,
        tint = colorResource(R.color.high_emphasis_menu_icon),
        modifier = modifier.padding(8.dp)
    )
}

@Composable
private fun NextPageFooter(nextPageState: NextPageState, onRetry: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(dimensionResource(R.dimen.standard_padding)),
        contentAlignment = Alignment.Center
    ) {
        if (nextPageState == NextPageState.FAILED) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text = stringResource(R.string.nc_shared_items_error), textAlign = TextAlign.Center)
                TextButton(onClick = onRetry) {
                    Text(stringResource(R.string.nc_retry))
                }
            }
        } else {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun ErrorView(onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(dimensionResource(R.dimen.standard_padding)),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = stringResource(R.string.nc_shared_items_error),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center
        )
        FilledTonalButton(
            onClick = onRetry,
            modifier = Modifier.padding(top = dimensionResource(R.dimen.standard_half_margin))
        ) {
            Text(stringResource(R.string.nc_retry))
        }
    }
}

@Composable
private fun EmptyView(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.nc_shared_items_empty),
        fontSize = 26.sp,
        textAlign = TextAlign.Center,
        color = colorResource(R.color.high_emphasis_text),
        modifier = modifier.padding(dimensionResource(R.dimen.standard_margin))
    )
}

private val previewCallbacks = SharedItemsScreenCallbacks(
    onTypeSelected = {},
    onRetry = {},
    onLoadMore = {},
    onItemClick = {},
    onGoToMessage = {},
    onUnpinClick = {}
)

private val previewTypes = setOf(SharedItemType.MEDIA, SharedItemType.FILE, SharedItemType.POLL, SharedItemType.PINNED)

private const val PREVIEW_FILE_SIZE = 11_264L
private const val PREVIEW_MEDIA_COUNT = 10
private const val PREVIEW_TIMESTAMP = 1_778_000_000L
private const val PREVIEW_SECONDS_BETWEEN_FILES = 400_000L

/** Portrait, landscape, square and panorama pictures, in pixels. */
@Suppress("MagicNumber")
private val previewMediaSizes = listOf(3000 to 4000, 4000 to 3000, 1080 to 1080, 4000 to 1500, 1080 to 1920)

private fun previewFile(id: Int, name: String, mimeType: String, size: Pair<Int, Int>? = null) =
    SharedFileItem(
        id = "$id",
        name = name,
        actorId = "alice",
        actorName = "Alice",
        dateTime = "04.05.2026 21:16",
        fileSize = PREVIEW_FILE_SIZE * id,
        path = "/Talk/$name",
        link = "",
        mimeType = mimeType,
        previewAvailable = false,
        previewLink = "",
        messageId = id.toLong(),
        referenceId = null,
        timestamp = PREVIEW_TIMESTAMP - id * PREVIEW_SECONDS_BETWEEN_FILES,
        width = size?.first,
        height = size?.second
    )

@Composable
private fun PreviewTheme(content: @Composable () -> Unit) {
    val colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()
    MaterialTheme(colorScheme = colorScheme) {
        Surface(content = content)
    }
}

@Preview(name = "Light – Files", showBackground = true)
@Preview(name = "Dark – Files", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSharedItemsFiles() {
    PreviewTheme {
        SharedItemsScreen(
            title = "Design team",
            viewState = SharedItemsViewModel.LoadedState(
                previewTypes,
                SharedItemType.FILE,
                SharedItems(
                    listOf(
                        previewFile(id = 1, name = "Notes.md", mimeType = "text/markdown"),
                        previewFile(id = 2, name = "Report.pdf", mimeType = "application/pdf"),
                        previewFile(id = 3, name = "Budget.xlsx", mimeType = "application/vnd.ms-excel")
                    ),
                    SharedItemType.FILE,
                    lastSeenId = null,
                    moreItemsExisting = true
                ),
                NextPageState.LOADING
            ),
            isDownloading = { fileId -> flowOf(fileId == "2") },
            snackbarHostState = remember { SnackbarHostState() },
            callbacks = previewCallbacks
        )
    }
}

@Preview(name = "Light – Media", showBackground = true)
@Composable
private fun PreviewSharedItemsMedia() {
    PreviewTheme {
        SharedItemsScreen(
            title = "Design team",
            viewState = SharedItemsViewModel.LoadedState(
                previewTypes,
                SharedItemType.MEDIA,
                SharedItems(
                    (1..PREVIEW_MEDIA_COUNT).map {
                        previewFile(it, "Image $it.jpg", "image/jpeg", previewMediaSizes[it % previewMediaSizes.size])
                    },
                    SharedItemType.MEDIA,
                    lastSeenId = PREVIEW_MEDIA_COUNT,
                    moreItemsExisting = true
                ),
                NextPageState.FAILED
            ),
            isDownloading = { flowOf(false) },
            snackbarHostState = remember { SnackbarHostState() },
            callbacks = previewCallbacks
        )
    }
}

@Preview(name = "Light – Pinned", showBackground = true)
@Preview(name = "RTL – Arabic", showBackground = true, locale = "ar")
@Composable
private fun PreviewSharedItemsPinned() {
    PreviewTheme {
        SharedItemsScreen(
            title = "Design team",
            viewState = SharedItemsViewModel.LoadedState(
                previewTypes,
                SharedItemType.PINNED,
                SharedItems(
                    listOf(
                        SharedPinnedItem(
                            "1",
                            "Meeting moved to 3 pm",
                            "alice",
                            "Alice",
                            "04.05.2026 21:16",
                            PREVIEW_TIMESTAMP,
                            messageId = 1L
                        ),
                        SharedPinnedItem(
                            "2",
                            "Please review the draft",
                            "bob",
                            "Bob",
                            "05.05.2026 09:02",
                            PREVIEW_TIMESTAMP,
                            messageId = 2L
                        )
                    ),
                    SharedItemType.PINNED,
                    lastSeenId = 2,
                    moreItemsExisting = false
                )
            ),
            isDownloading = { flowOf(false) },
            snackbarHostState = remember { SnackbarHostState() },
            callbacks = previewCallbacks
        )
    }
}

@Preview(name = "Light – Error", showBackground = true)
@Composable
private fun PreviewSharedItemsError() {
    PreviewTheme {
        SharedItemsScreen(
            title = "Design team",
            viewState = SharedItemsViewModel.TypesErrorState,
            isDownloading = { flowOf(false) },
            snackbarHostState = remember { SnackbarHostState() },
            callbacks = previewCallbacks
        )
    }
}

@Preview(name = "Dark – Empty", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PreviewSharedItemsEmpty() {
    PreviewTheme {
        SharedItemsScreen(
            title = "Design team",
            viewState = SharedItemsViewModel.NoSharedItemsState,
            isDownloading = { flowOf(false) },
            snackbarHostState = remember { SnackbarHostState() },
            callbacks = previewCallbacks
        )
    }
}
