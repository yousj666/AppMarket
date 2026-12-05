package top.app.market.data.local.preferences

import top.app.market.data.local.BooleanPreferenceKey
import top.app.market.data.local.StringPreferenceKey

/**
 * Local account storage. Only a salted password hash is kept — never the password itself.
 * One account per email; the whole record lives in these keys (single-device, local-first).
 */
internal object UserAccountPreferenceKeys {
    private const val NS = "yousj_account"
    val CurrentEmail = StringPreferenceKey(NS, "current_email")
    /** JSON object: email -> {"salt": "...", "hash": "..."} (salted SHA-256, never plain text). */
    val Accounts = StringPreferenceKey(NS, "accounts")
    val CloudSyncEnabled = BooleanPreferenceKey(NS, "cloud_sync_enabled", default = false)
}
