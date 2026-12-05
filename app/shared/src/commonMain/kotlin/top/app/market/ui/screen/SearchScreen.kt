package top.app.market.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import top.app.market.domain.model.download.DownloadState
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.resources.Res
import top.app.market.resources.cancel
import top.app.market.resources.clear_history
import top.app.market.resources.no_results
import top.app.market.resources.open
import top.app.market.resources.reserve
import top.app.market.resources.retry
import top.app.market.resources.search_hint
import top.app.market.resources.search_history
import top.app.market.resources.search_sources_failed_all
import top.app.market.resources.search_sources_failed_partial
import top.app.market.resources.update
import top.app.market.ui.component.AppRow
import top.app.market.ui.component.AppTextButton
import top.app.market.ui.component.LoadingBox
import top.app.market.ui.component.PageVerticalPadding
import top.app.market.ui.model.AppActionKind
import top.app.market.ui.model.SearchRow
import top.app.market.ui.util.appSourceLabel
import top.app.market.ui.util.installActionText
import top.app.market.viewmodel.SearchUiState
import top.app.market.viewmodel.SearchViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Close
import top.yukonga.miuix.kmp.icon.extended.Search
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun SearchTab(
    viewModel: SearchViewModel,
    bottomPadding: Dp,
    onOpenDetail: (MarketAppInfo) -> Unit,
    isCurrentPage: Boolean = true,
    focusRequestId: Int = 0,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val downloadStates = viewModel.downloadStates.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    // Infinite scroll: fire on entering the bottom zone; distinctUntilChanged stops a stale "at bottom"
    // from re-firing after a new search.
    LaunchedEffect(listState) {
        snapshotFlow {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            lastVisible >= 0 && info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 3
        }
            .distinctUntilChanged()
            .collect { atBottom -> if (atBottom) viewModel.loadMore() }
    }
    // Reset scroll to top on every completed search (epoch changes even for a same-keyword re-search).
    LaunchedEffect(state.searchEpoch) {
        if (state.searchEpoch > 0) listState.scrollToItem(0)
    }

    val scrollBehavior = MiuixScrollBehavior()
    // 固定顶栏不收起：与 PlayTabScaffold 同款修复，未设上限的 behavior 会吃掉全部上滑量。
    SideEffect { scrollBehavior.state.heightOffsetLimit = 0f }
    var isFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    var handledFocusRequestId by remember { mutableIntStateOf(focusRequestId) }

    LaunchedEffect(focusRequestId) {
        if (isCurrentPage && focusRequestId != handledFocusRequestId) {
            handledFocusRequestId = focusRequestId
            focusRequester.requestFocus()
            keyboardController?.show()
        }
    }

    // A search is "active" when the field is actually focused or a keyword is present (e.g. searched
    // via a history chip, which does not focus the field).
    val searchActive = isFocused || state.keyword.isNotEmpty()
    val dismissSearchInput: () -> Unit = {
        focusManager.clearFocus()
        keyboardController?.hide()
    }
    val cancelSearch: () -> Unit = {
        viewModel.clearSearch()
        dismissSearchInput()
    }

    // While a search is active, Back clears it first (taking priority over the pager's
    // back-to-home handler); only once there is no active search does Back fall through.
    val backState = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(
        state = backState,
        isBackEnabled = isCurrentPage && searchActive,
        onBackCompleted = cancelSearch,
    )

    Scaffold(
        topBar = {
            PlaySearchTopBar(
                keyword = state.keyword,
                onKeywordChange = viewModel::setKeyword,
                onSearch = {
                    viewModel.runSearch()
                    dismissSearchInput()
                },
                onClearSearch = { viewModel.clearSearch() },
                searchActive = searchActive,
                onCancel = cancelSearch,
                focusRequester = focusRequester,
                onFocusChanged = { focused -> isFocused = focused },
            )
        },
    ) { innerPadding ->
        val contentPadding = PaddingValues(
            start = 0.dp,
            end = 0.dp,
            top = innerPadding.calculateTopPadding() + PageVerticalPadding,
            bottom = bottomPadding + PageVerticalPadding,
        )
        Box(Modifier.fillMaxHeight()) {
            Crossfade(
                targetState = state.loading && state.results.isEmpty(),
                modifier = Modifier.fillMaxSize(),
                label = "search",
            ) { fullScreenLoading ->
                if (fullScreenLoading) {
                    LoadingBox(Modifier.fillMaxSize().padding(contentPadding))
                } else {
                    SearchResultsList(
                        state = state,
                        listState = listState,
                        downloadStates = downloadStates,
                        contentPadding = contentPadding,
                        scrollBehavior = scrollBehavior,
                        viewModel = viewModel,
                        onSearchHistory = { item ->
                            viewModel.searchWith(item)
                            dismissSearchInput()
                        },
                        onOpenDetail = onOpenDetail,
                    )
                }
            }
        }
    }
}

/**
 * Play 风格顶部搜索栏：白底固定栏 + 浅灰圆角搜索框（搜索图标 + 输入框 + 清除 ×），
 * 右侧有激活态才出现的「取消」。不折叠、不放大标题，输入框常驻展开。
 */
@Composable
private fun PlaySearchTopBar(
    keyword: String,
    onKeywordChange: (String) -> Unit,
    onSearch: () -> Unit,
    onClearSearch: () -> Unit,
    searchActive: Boolean,
    onCancel: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MiuixTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .squircleSurface(
                    color = MiuixTheme.colorScheme.surfaceContainerHighest,
                    cornerRadius = 22.dp,
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = MiuixIcons.Search,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = keyword,
                onValueChange = onKeywordChange,
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) },
                singleLine = true,
                textStyle = TextStyle(
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 16.sp,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (keyword.isEmpty()) {
                            Text(
                                text = stringResource(Res.string.search_hint),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                fontSize = 16.sp,
                                maxLines = 1,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            if (keyword.isNotEmpty()) {
                Icon(
                    imageVector = MiuixIcons.Close,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            onClick = onClearSearch,
                        )
                        .size(20.dp),
                )
            }
        }
        AnimatedVisibility(
            visible = searchActive,
            enter = expandHorizontally() + fadeIn(),
            exit = shrinkHorizontally() + fadeOut(),
        ) {
            Text(
                text = stringResource(Res.string.cancel),
                fontWeight = FontWeight.Bold,
                color = MiuixTheme.colorScheme.primary,
                modifier = Modifier
                    .padding(start = 12.dp)
                    .clickable(interactionSource = null, indication = null, onClick = onCancel),
            )
        }
    }
}

@Composable
private fun SearchResultsList(
    state: SearchUiState,
    listState: LazyListState,
    downloadStates: State<Map<String, DownloadState>>,
    contentPadding: PaddingValues,
    scrollBehavior: ScrollBehavior,
    viewModel: SearchViewModel,
    onSearchHistory: (String) -> Unit,
    onOpenDetail: (MarketAppInfo) -> Unit,
) {
    val installText = installActionText()
    val updateText = stringResource(Res.string.update)
    val openText = stringResource(Res.string.open)
    val reserveText = stringResource(Res.string.reserve)
    val noResults = stringResource(Res.string.no_results)
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .scrollEndHaptic()
            .overScrollVertical()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        verticalArrangement = Arrangement.spacedBy(0.dp),
        contentPadding = contentPadding,
    ) {
        // Compact spinner only for a re-search (results present) — a fresh search uses the centered
        // full-screen one; the gate also prevents a stray spinner mid-Crossfade (loading true, no results).
        if (state.loading && state.results.isNotEmpty()) item(key = "loading") { LoadingBox() }
        // 失败来源点名 + 重试：单源挂了不拖垮其他源，但要让用户知道谁没回来、能点重试。
        // 有结果时是“部分不可用”提示条，无结果时是整屏失败说明；重试任何时候都能点，
        // runSearch 会取消卡住的旧搜索再重搜。
        if (state.failedSources.isNotEmpty()) {
            item(key = "source-errors") {
                // appSourceLabel 是 @Composable，不能在 joinToString 的普通 lambda 里调：
                // 先在组合作用域里逐个取好标签，再拼字符串。
                val names = state.failedSources.map { appSourceLabel(it) }.joinToString("、")
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (state.results.isEmpty()) {
                            stringResource(Res.string.search_sources_failed_all, names)
                        } else {
                            stringResource(Res.string.search_sources_failed_partial, names)
                        },
                        color = MiuixTheme.colorScheme.onErrorContainer,
                    )
                    AppTextButton(
                        text = stringResource(Res.string.retry),
                        onClick = viewModel::runSearch,
                    )
                }
            }
        } else if (state.errorMessage.isNotEmpty()) {
            item(key = "error") {
                Text(
                    state.errorMessage,
                    color = MiuixTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
        } else if (state.showNoResults) {
            item(key = "empty") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        noResults,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    AppTextButton(
                        text = stringResource(Res.string.retry),
                        onClick = viewModel::runSearch,
                    )
                }
            }
        }

        if (state.results.isEmpty() && state.keyword.isBlank() && state.history.isNotEmpty()) {
            item(key = "history") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(Res.string.search_history),
                            style = MiuixTheme.textStyles.title4,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = stringResource(Res.string.clear_history),
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.clickable(
                                interactionSource = null,
                                indication = null,
                                onClick = viewModel::clearHistory,
                            ),
                        )
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.history.forEach { item ->
                            val selected = state.selectedHistory == item
                            Box(
                                modifier = Modifier
                                    .squircleSurface(
                                        color = MiuixTheme.colorScheme.surfaceContainer,
                                        cornerRadius = 14.dp,
                                    )
                                    .combinedClickable(
                                        onClick = { onSearchHistory(item) },
                                        onLongClick = { viewModel.selectHistory(item) },
                                    ),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(item, style = MiuixTheme.textStyles.body1)
                                    AnimatedVisibility(
                                        visible = selected,
                                        enter = expandHorizontally(expandFrom = Alignment.Start) + fadeIn(),
                                        exit = shrinkHorizontally(shrinkTowards = Alignment.Start) + fadeOut(),
                                    ) {
                                        Icon(
                                            imageVector = MiuixIcons.Close,
                                            contentDescription = null,
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            modifier = Modifier
                                                .clickable(
                                                    interactionSource = null,
                                                    indication = null,
                                                    onClick = { viewModel.removeHistory(item) },
                                                )
                                                .padding(start = 8.dp)
                                                .size(13.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        items(
            state.results,
            key = { row ->
                when (row) {
                    is SearchRow.Header -> "header:${row.source.token}"
                    is SearchRow.App -> row.item.app.packageName
                }
            },
            contentType = { row -> if (row is SearchRow.Header) "header" else "app" },
        ) { row ->
            when (row) {
                is SearchRow.Header -> {
                    Text(
                        text = appSourceLabel(row.source) + " · ${row.count}",
                        style = MiuixTheme.textStyles.title4,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }

                is SearchRow.App -> {
                    val item = row.item
                    val app = item.app
                    val packageName = app.packageName
                    val downloadState by remember(packageName) {
                        derivedStateOf { downloadStates.value[packageName] }
                    }
                    AppRow(
                        app = app,
                        modifier = Modifier.animateItem(placementSpec = null),
                        actionText = when (item.actionKind) {
                            AppActionKind.INSTALL -> installText
                            AppActionKind.UPDATE -> updateText
                            AppActionKind.OPEN -> openText
                            AppActionKind.RESERVE -> reserveText
                        },
                        actionKind = item.actionKind,
                        downloadState = downloadState,
                        onOpenDetail = { onOpenDetail(app) },
                        onAction = { viewModel.onAction(item) },
                        onResumeDownload = { viewModel.download(app, item.actionKind == AppActionKind.UPDATE) },
                        onInstallDownloaded = viewModel::installDownloaded,
                        onCancel = viewModel::cancelDownload,
                        showSearchTags = true,
                        // 分组头已标明来源，行内不再重复贴来源标签。
                        showSourceTag = false,
                    )
                }
            }
        }

        if (state.loadingMore) {
            item(key = "loadmore") { LoadingBox() }
        }
    }
}
