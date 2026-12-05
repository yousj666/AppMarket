package top.app.market.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import top.app.market.domain.model.download.DownloadState
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.wishlist.WishlistItem
import top.app.market.domain.repository.DownloadRepository
import top.app.market.domain.repository.MarketSourceRepository
import top.app.market.domain.repository.PackageRepository
import top.app.market.domain.repository.WishlistRepository
import top.app.market.platform.UiPlatform
import top.app.market.resources.Res
import top.app.market.resources.wishlist_added
import top.app.market.resources.wishlist_removed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/** 愿望单行的安装/更新状态：按收藏时记下的版本号与本机已装版本比。 */
enum class WishlistStatus { NOT_INSTALLED, INSTALLED, UPDATE_AVAILABLE }

@Immutable
data class WishlistRow(
    val item: WishlistItem,
    val status: WishlistStatus,
    val installedVersionName: String? = null,
    val app: MarketAppInfo,
)

class WishlistViewModel(
    private val wishlist: WishlistRepository,
    private val packages: PackageRepository,
    private val downloads: DownloadRepository,
    private val sources: MarketSourceRepository,
    private val uiPlatform: UiPlatform,
) : ViewModel() {

    val wishlistedPackages: StateFlow<Set<String>> = wishlist.packageNames
    val downloadStates: StateFlow<Map<String, DownloadState>> = downloads.states

    private val installedCodes = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val installedNames = MutableStateFlow<Map<String, String>>(emptyMap())

    val rows: StateFlow<List<WishlistRow>> =
        combine(wishlist.items, installedCodes, installedNames) { items, codes, names ->
            items.map { item ->
                val installed = codes[item.packageName] ?: 0L
                val status = when {
                    installed <= 0L -> WishlistStatus.NOT_INSTALLED
                    item.versionCode > 0L && installed < item.versionCode -> WishlistStatus.UPDATE_AVAILABLE
                    else -> WishlistStatus.INSTALLED
                }
                WishlistRow(item, status, names[item.packageName], item.toMarketAppInfo())
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch { refreshInstalled() }
        viewModelScope.launch {
            packages.changes.collect { refreshInstalled() }
        }
    }

    private suspend fun refreshInstalled() {
        val pkgs = wishlist.items.value.map { it.packageName }
        if (pkgs.isEmpty()) {
            installedCodes.value = emptyMap()
            installedNames.value = emptyMap()
            return
        }
        installedCodes.value = runCatching { packages.installedVersionCodes(pkgs) }.getOrDefault(emptyMap())
        installedNames.value = pkgs.mapNotNull { pkg ->
            runCatching { packages.installedVersionName(pkg) }.getOrNull()?.let { pkg to it }
        }.toMap()
    }

    fun toggle(app: MarketAppInfo) {
        viewModelScope.launch {
            val added = wishlist.toggle(app)
            uiPlatform.showToast(
                getString(if (added) Res.string.wishlist_added else Res.string.wishlist_removed),
            )
        }
    }

    fun remove(packageName: String) {
        viewModelScope.launch { wishlist.remove(packageName) }
    }

    fun isWishlisted(packageName: String): Boolean = wishlist.isWishlisted(packageName)

    /** 行主按钮：已装就打开，否则走现有下载链路下载。 */
    fun onAction(row: WishlistRow) {
        val app = row.app
        if (row.status == WishlistStatus.INSTALLED) {
            if (!packages.openApp(app.packageName)) uiPlatform.showToast(app.displayName)
            return
        }
        download(app)
    }

    fun download(app: MarketAppInfo) {
        viewModelScope.launch {
            runCatchingCancellable { sources.downloadMeta(app.source, app) }
                .onSuccess { downloads.start(it) }
                .onFailure { uiPlatform.showToast(it.message ?: "Download failed") }
        }
    }

    fun installDownloaded(packageName: String) = downloads.install(packageName)
    fun cancelDownload(packageName: String) = downloads.cancel(packageName)

    private fun WishlistItem.toMarketAppInfo(): MarketAppInfo = MarketAppInfo(
        appId = appId,
        packageName = packageName,
        displayName = displayName,
        publisherName = "",
        versionName = versionName,
        versionCode = versionCode,
        icon = icon,
        apkSize = 0L,
        ratingScore = 0.0,
        source = source,
    )
}
