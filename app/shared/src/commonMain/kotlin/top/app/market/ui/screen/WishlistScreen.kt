package top.app.market.ui.screen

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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.resources.Res
import top.app.market.resources.open
import top.app.market.resources.update
import top.app.market.resources.wishlist
import top.app.market.resources.wishlist_empty
import top.app.market.resources.wishlist_empty_summary
import top.app.market.resources.wishlist_remove
import top.app.market.resources.wishlist_status_installed
import top.app.market.resources.wishlist_status_not_installed
import top.app.market.resources.wishlist_status_update
import top.app.market.ui.component.AppRow
import top.app.market.ui.component.AppTextButton
import top.app.market.ui.component.MarketScaffold
import top.app.market.ui.component.PageVerticalPadding
import top.app.market.ui.model.AppActionKind
import top.app.market.ui.util.installActionText
import top.app.market.viewmodel.WishlistRow
import top.app.market.viewmodel.WishlistStatus
import top.app.market.viewmodel.WishlistViewModel
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 愿望单：本地收藏列表。重启后仍在；每行显示安装/更新状态，
 * 点行进详情（取最新数据），点主按钮安装/打开/更新。
 */
@Composable
fun WishlistScreen(
    viewModel: WishlistViewModel,
    onOpenDetail: (MarketAppInfo) -> Unit,
    onBack: () -> Unit,
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val downloadStates = viewModel.downloadStates.collectAsStateWithLifecycle()
    val installText = installActionText()
    val updateText = stringResource(Res.string.update)
    val openText = stringResource(Res.string.open)

    MarketScaffold(
        title = stringResource(Res.string.wishlist),
        onBack = onBack,
    ) { innerPadding, backdropModifier, scrollBehavior ->
        val layoutDirection = LocalLayoutDirection.current
        if (rows.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().then(backdropModifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(Res.string.wishlist_empty) + "\n" +
                        stringResource(Res.string.wishlist_empty_summary),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            }
            return@MarketScaffold
        }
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
            items(rows, key = { it.item.packageName }) { row ->
                val app = row.app
                val downloadState by remember(app.packageName) {
                    derivedStateOf { downloadStates.value[app.packageName] }
                }
                val actionKind = when (row.status) {
                    WishlistStatus.NOT_INSTALLED -> AppActionKind.INSTALL
                    WishlistStatus.INSTALLED -> AppActionKind.OPEN
                    WishlistStatus.UPDATE_AVAILABLE -> AppActionKind.UPDATE
                }
                AppRow(
                    app = app,
                    actionText = when (actionKind) {
                        AppActionKind.INSTALL -> installText
                        AppActionKind.UPDATE -> updateText
                        AppActionKind.OPEN -> openText
                        AppActionKind.RESERVE -> installText
                    },
                    actionKind = actionKind,
                    downloadState = downloadState,
                    onOpenDetail = { onOpenDetail(app) },
                    onAction = { viewModel.onAction(row) },
                    onResumeDownload = { viewModel.download(app) },
                    onInstallDownloaded = viewModel::installDownloaded,
                    onCancel = viewModel::cancelDownload,
                    showSourceTag = true,
                )
                WishlistStatusRow(row, onRemove = { viewModel.remove(row.item.packageName) })
            }
        }
    }
}

@Composable
private fun WishlistStatusRow(row: WishlistRow, onRemove: () -> Unit) {
    val statusText = when (row.status) {
        WishlistStatus.NOT_INSTALLED -> stringResource(Res.string.wishlist_status_not_installed)
        WishlistStatus.INSTALLED -> stringResource(Res.string.wishlist_status_installed) +
            (row.installedVersionName?.takeIf { it.isNotBlank() }?.let { " $it" } ?: "")
        WishlistStatus.UPDATE_AVAILABLE -> stringResource(Res.string.wishlist_status_update)
    }
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = statusText,
            color = when (row.status) {
                WishlistStatus.UPDATE_AVAILABLE -> MiuixTheme.colorScheme.primary
                else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
            },
            modifier = Modifier.weight(1f),
        )
        AppTextButton(
            text = stringResource(Res.string.wishlist_remove),
            onClick = onRemove,
        )
    }
}
