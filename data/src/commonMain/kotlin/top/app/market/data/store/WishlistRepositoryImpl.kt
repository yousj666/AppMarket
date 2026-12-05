package top.app.market.data.store

import top.app.market.data.local.PreferencesDataSource
import top.app.market.data.local.preferences.WishlistPreferenceKeys
import top.app.market.data.platform.debugLog
import top.app.market.domain.model.market.MarketAppInfo
import top.app.market.domain.model.wishlist.WishlistItem
import top.app.market.domain.repository.WishlistRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.Clock
import kotlinx.serialization.json.Json

internal class WishlistRepositoryImpl(
    private val preferences: PreferencesDataSource,
    private val scope: CoroutineScope,
    private val json: Json,
) : WishlistRepository {

    private val _items = MutableStateFlow<List<WishlistItem>>(emptyList())
    override val items: StateFlow<List<WishlistItem>> = _items.asStateFlow()

    private val _packageNames = MutableStateFlow<Set<String>>(emptySet())
    override val packageNames: StateFlow<Set<String>> = _packageNames.asStateFlow()

    private val mutex = Mutex()

    init {
        scope.launch {
            try {
                preferences.observe(WishlistPreferenceKeys.Items).collect { raw ->
                    val parsed = parse(raw)
                    _items.value = parsed
                    _packageNames.value = parsed.map { it.packageName }.toSet()
                }
            } catch (error: Throwable) {
                debugLog("WishlistRepository") { "observe wishlist failed: $error" }
            }
        }
    }

    override suspend fun add(app: MarketAppInfo) = mutex.withLock {
        val current = readItems()
        if (current.any { it.packageName == app.packageName }) return@withLock
        persist(
            listOf(
                WishlistItem(
                    packageName = app.packageName,
                    displayName = app.displayName,
                    icon = app.icon,
                    source = app.source,
                    appId = app.appId,
                    versionCode = app.versionCode,
                    versionName = app.versionName,
                    addedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
                ),
            ) + current,
        )
    }

    override suspend fun remove(packageName: String) = mutex.withLock {
        persist(readItems().filterNot { it.packageName == packageName })
    }

    override suspend fun toggle(app: MarketAppInfo): Boolean = mutex.withLock {
        val current = readItems()
        return if (current.any { it.packageName == app.packageName }) {
            persist(current.filterNot { it.packageName == app.packageName })
            false
        } else {
            persist(
                listOf(
                    WishlistItem(
                        packageName = app.packageName,
                        displayName = app.displayName,
                        icon = app.icon,
                        source = app.source,
                        appId = app.appId,
                        versionCode = app.versionCode,
                        versionName = app.versionName,
                        addedAtEpochMs = Clock.System.now().toEpochMilliseconds(),
                    ),
                ) + current,
            )
            true
        }
    }

    override fun isWishlisted(packageName: String): Boolean = packageName in _packageNames.value

    private suspend fun readItems(): List<WishlistItem> =
        parse(preferences.read(WishlistPreferenceKeys.Items))

    private suspend fun persist(items: List<WishlistItem>) {
        preferences.put(
            WishlistPreferenceKeys.Items,
            json.encodeToString(items),
        )
    }

    private fun parse(raw: String?): List<WishlistItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<WishlistItem>>(raw) }.getOrElse {
            debugLog("WishlistRepository") { "corrupt wishlist payload, dropping: $it" }
            emptyList()
        }
    }
}
