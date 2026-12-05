package top.app.market.domain.repository

import kotlinx.coroutines.flow.StateFlow
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.wishlist.WishlistItem

/** Local-only wishlist, persisted across restarts. */
interface WishlistRepository {
    val items: StateFlow<List<WishlistItem>>
    val packageNames: StateFlow<Set<String>>
    suspend fun add(app: MarketAppInfo)
    suspend fun remove(packageName: String)
    suspend fun toggle(app: MarketAppInfo): Boolean
    fun isWishlisted(packageName: String): Boolean
}
