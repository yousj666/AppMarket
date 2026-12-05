package top.app.market.ui.model

import androidx.compose.runtime.Immutable
import top.app.market.domain.model.market.AppSource
import top.app.market.domain.model.market.MarketAppInfo

@Immutable
data class SearchResultItem(
    val app: MarketAppInfo,
    val actionKind: AppActionKind,
)

/**
 * 搜索结果按来源分组展示的行模型：每个有结果的来源先出一个分组头，
 * 下面跟该来源的应用。分组顺序按 [AppSource] 枚举顺序（小米在前）。
 */
sealed interface SearchRow {
    @Immutable
    data class Header(val source: AppSource, val count: Int) : SearchRow

    @Immutable
    data class App(val item: SearchResultItem) : SearchRow
}

/** 从分组行里取出全部应用（去重后的合并顺序）。 */
fun List<SearchRow>.apps(): List<MarketAppInfo> =
    filterIsInstance<SearchRow.App>().map { it.item.app }

/** 按来源分组建行：同来源连续排列，每组前插一个头。 */
fun List<SearchResultItem>.toSearchRows(): List<SearchRow> {
    if (isEmpty()) return emptyList()
    val rows = ArrayList<SearchRow>(size + AppSource.entries.size)
    AppSource.entries.forEach { source ->
        val group = filter { it.app.source == source }
        if (group.isNotEmpty()) {
            rows += SearchRow.Header(source, group.size)
            group.forEach { rows += SearchRow.App(it) }
        }
    }
    // 枚举之外的来源（理论上没有）兜底排在最后，不丢结果。
    val rest = filter { it.app.source !in AppSource.entries }
    if (rest.isNotEmpty()) {
        rest.groupBy { it.app.source }.forEach { (source, group) ->
            rows += SearchRow.Header(source, group.size)
            group.forEach { rows += SearchRow.App(it) }
        }
    }
    return rows
}

/**
 * 搜索相关性档位（越小越匹配）：
 * 0 应用名与搜索词完全一致 → 1 名字开头匹配 → 2 名字包含 → 3 包名匹配 →
 * 4 开发者名匹配 → 5 都不匹配（兜底，排最后）。
 * 比较忽略大小写与首尾空白；中文按字面开头/包含算。
 */
fun searchRelevanceTier(app: MarketAppInfo, keyword: String): Int {
    val q = keyword.trim().lowercase()
    if (q.isEmpty()) return 5
    val name = app.displayName.trim().lowercase()
    val pkg = app.packageName.trim().lowercase()
    val dev = app.publisherName.trim().lowercase()
    return when {
        name == q -> 0
        name.startsWith(q) -> 1
        name.contains(q) -> 2
        pkg.contains(q) -> 3
        dev.contains(q) -> 4
        else -> 5
    }
}

/**
 * 按相关性排完再分组展示：各源结果汇总后先按 [searchRelevanceTier] 稳定排序，
 * 最匹配的整体放最前面，再按来源分组（分组顺序按排序后首次出现的来源，
 * 不是枚举顺序——否则重排会被枚举顺序吃掉）。
 */
fun List<SearchResultItem>.toSearchRowsByRelevance(keyword: String): List<SearchRow> {
    if (isEmpty()) return emptyList()
    val sorted = sortedWith(compareBy { searchRelevanceTier(it.app, keyword) })
    val rows = ArrayList<SearchRow>(size + AppSource.entries.size)
    val seenSources = LinkedHashSet<AppSource>()
    sorted.forEach { seenSources += it.app.source }
    seenSources.forEach { source ->
        val group = sorted.filter { it.app.source == source }
        rows += SearchRow.Header(source, group.size)
        group.forEach { rows += SearchRow.App(it) }
    }
    return rows
}
