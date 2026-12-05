package top.app.market.domain.repository

import top.app.market.domain.model.update.AppReleaseInfo

interface AppUpdateRepository {
    /**
     * 检查本应用新版本：先查 yousj.cc/market/version.json（直连主源），
     * 失败再回退 GitHub 最新 Release（走代理）。
     * @param currentVersionName 目前 App 的 versionName (例如 "1.0.0")
     * @return 若有新版本則回傳 AppReleaseInfo，否則回傳 null
     */
    suspend fun checkForUpdate(currentVersionName: String): AppReleaseInfo?
}
