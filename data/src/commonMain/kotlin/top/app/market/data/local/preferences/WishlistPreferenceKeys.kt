package top.app.market.data.local.preferences

import top.app.market.data.local.StringPreferenceKey

internal object WishlistPreferenceKeys {
    private const val NS = "wishlist_preferences"
    /** JSON array of WishlistItem, most recently added first. */
    val Items = StringPreferenceKey(NS, "items")
}
