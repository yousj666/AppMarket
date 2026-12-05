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
