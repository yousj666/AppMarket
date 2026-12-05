package top.app.market.domain.model.wishlist

import kotlinx.serialization.Serializable
import top.app.market.domain.model.market.AppSource

/** One wishlisted app. Stored locally only; survives restarts. */
@Serializable
data class WishlistItem(
    val packageName: String,
    val displayName: String,
    val icon: String = "",
    val source: AppSource = AppSource.XIAOMI,
    val appId: Long = 0L,
    /** Store version at the time it was wishlisted; used for the installed/update badge. */
    val versionCode: Long = 0L,
    val versionName: String = "",
    val addedAtEpochMs: Long = 0L,
)
