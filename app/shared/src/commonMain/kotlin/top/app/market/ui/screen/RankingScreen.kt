package top.app.market.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.app.market.domain.model.market.GameRanking
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.resources.Res
import top.app.market.resources.install
import top.app.market.resources.open
import top.app.market.resources.ranking
import top.app.market.resources.ranking_hot
import top.app.market.resources.ranking_new
import top.app.market.resources.ranking_no_data
import top.app.market.resources.retry
import top.app.market.resources.update
import top.app.market.ui.component.AppRow
import top.app.market.ui.component.LoadingBox
import top.app.market.ui.component.MarketScaffold
import top.app.market.ui.component.PageVerticalPadding
import top.app.market.ui.component.SectionTitle
import top.app.market.ui.model.AppActionKind
import top.app.market.ui.util.appSourceLabel
import top.app.market.ui.util.installActionText
import top.app.market.viewmodel.RankingViewModel
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 排行榜：热门榜 / 新品榜两档，聚合小米 / 华为 / TapTap / OPPO 四个来源。
 * 某来源拉不到时该组只显示“暂无榜单”，不阻断其他来源；点行进详情。
 */
@Composable
fun RankingScreen(
    viewModel: RankingViewModel,
    onOpenDetail: (MarketAppInfo) -> Unit,
    onBack: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val ranking by viewModel.ranking.collectAsStateWithLifecycle()
    val downloadStates = viewModel.downloadStates.collectAsStateWithLifecycle()
    val installText = installActionText()
    val updateText = stringResource(Res.string.update)
    val openText = stringResource(Res.string.open)

    LaunchedEffect(Unit) { viewModel.ensureLoaded() }

    MarketScaffold(
        title = stringResource(Res.string.ranking),
        onBack = onBack,
    ) { innerPadding, backdropModifier, scrollBehavior ->
        val layoutDirection = LocalLayoutDirection.current
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(backdropModifier)
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = innerPadding.calculateStartPadding(layoutDirection),
                end = innerPadding.calculateEndPadding(layoutDirection),
                top = innerPadding.calculateTopPadding() + PageVerticalPadding,
                bottom = innerPadding.calculateBottomPadding() + PageVerticalPadding,
            ),
        ) {
            item(key = "tabs") {
                RankingTabs(
                    selected = ranking,
                    onSelect = viewModel::selectRanking,
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 4.dp),
                )
            }
            if (state.loading && state.sections.isEmpty()) {
                item(key = "loading") { LoadingBox(Modifier.fillMaxWidth().padding(vertical = 64.dp)) }
            } else {
                state.sections.forEach { section ->
                    item(key = "header-${section.source}") {
                        SectionTitle(text = appSourceLabel(section.source))
                    }
                    if (section.items.isEmpty()) {
                        item(key = "empty-${section.source}") {
                            Text(
                                text = stringResource(Res.string.ranking_no_data),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                    } else {
                        items(section.items, key = { "${section.source}-${it.app.packageName}" }) { item ->
                            val app = item.app
                            val downloadState by remember(app.packageName) {
                                derivedStateOf { downloadStates.value[app.packageName] }
                            }
                            AppRow(
                                app = app,
                                actionText = when (item.actionKind) {
                                    AppActionKind.INSTALL -> installText
                                    AppActionKind.UPDATE -> updateText
                                    AppActionKind.OPEN -> openText
                                    AppActionKind.RESERVE -> installText
                                },
                                actionKind = item.actionKind,
                                downloadState = downloadState,
                                onOpenDetail = { onOpenDetail(app) },
                                onAction = { viewModel.onAction(item) },
                                onResumeDownload = { viewModel.download(app, item.actionKind == AppActionKind.UPDATE) },
                                onInstallDownloaded = viewModel::installDownloaded,
                                onCancel = viewModel::cancelDownload,
                            )
                        }
                    }
                }
                item(key = "retry") {
                    Text(
                        text = stringResource(Res.string.retry),
                        color = MiuixTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .clickable { viewModel.refresh() },
                    )
                }
            }
        }
    }
}

@Composable
private fun RankingTabs(
    selected: GameRanking,
    onSelect: (GameRanking) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier = modifier) {
        Row(modifier = Modifier.fillMaxWidth()) {
            RankingTab(
                label = stringResource(Res.string.ranking_hot),
                isSelected = selected == GameRanking.HOT,
                onClick = { onSelect(GameRanking.HOT) },
                modifier = Modifier.weight(1f),
            )
            RankingTab(
                label = stringResource(Res.string.ranking_new),
                isSelected = selected == GameRanking.NEW,
                onClick = { onSelect(GameRanking.NEW) },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RankingTab(
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.clickable(onClick = onClick).padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (isSelected) MiuixTheme.colorScheme.primary
            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}
