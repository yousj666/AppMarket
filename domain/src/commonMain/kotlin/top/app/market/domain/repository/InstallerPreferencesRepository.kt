package top.app.market.domain.repository

import top.app.market.domain.model.installer.InstallerAttributionMode
import top.app.market.domain.model.installer.InstallerMode

/** Persisted installer settings and availability of platform-dependent installer options. */
interface InstallerPreferencesRepository {
    suspend fun mode(): InstallerMode
    suspend fun setMode(mode: InstallerMode)
    suspend fun thirdPartyInstallerPackage(): String
    suspend fun setThirdPartyInstallerPackage(packageName: String)
    suspend fun saveToDownloads(): Boolean
    suspend fun setSaveToDownloads(enabled: Boolean)

    suspend fun autoLaunchConfirmUi(): Boolean
    suspend fun setAutoLaunchConfirmUi(enabled: Boolean)

    fun userActionNotRequiredConfigurable(): Boolean
    suspend fun userActionNotRequiredEnabled(): Boolean
    suspend fun setUserActionNotRequiredEnabled(enabled: Boolean)
    fun deltaUpdateSupported(): Boolean
    suspend fun deltaUpdateEnabled(): Boolean
    suspend fun setDeltaUpdateEnabled(enabled: Boolean)

    /** 增量回退全量时弹提示，用于暴露尚未实现的补丁格式分支。 */
    suspend fun deltaFallbackNoticeEnabled(): Boolean
    suspend fun setDeltaFallbackNoticeEnabled(enabled: Boolean)

    /** 设备支持焦点通知（OS2）或超级岛（OS3），控制开关显隐。 */
    fun focusNotificationSupported(): Boolean

    /** 设备为超级岛（OS3 带岛胶囊）模式，控制开关的标题措辞。 */
    fun xiaomiIslandSupported(): Boolean
    suspend fun xiaomiIslandOptimizationEnabled(): Boolean
    suspend fun setXiaomiIslandOptimizationEnabled(enabled: Boolean)

    suspend fun attributionMode(): InstallerAttributionMode
    suspend fun setAttributionMode(mode: InstallerAttributionMode)
    suspend fun attributionCustomPackage(): String
    suspend fun setAttributionCustomPackage(packageName: String)

    /**
     * “Shizuku 静默安装”开关（默认关）。开 = 安装走 Shizuku（无感），
     * 关 = 走普通安装（弹系统确认框）。开关本身只改模式，不动其他设置。
     */
    suspend fun shizukuSilentInstallEnabled(): Boolean
    suspend fun setShizukuSilentInstallEnabled(enabled: Boolean)

    /** 打开静默安装前用户原先的安装模式，关开关时恢复。 */
    suspend fun shizukuPreviousMode(): InstallerMode
    suspend fun setShizukuPreviousMode(mode: InstallerMode)
}
