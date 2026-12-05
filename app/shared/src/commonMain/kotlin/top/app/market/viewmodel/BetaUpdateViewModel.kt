package top.app.market.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import top.app.market.domain.model.beta.BetaRelease
import top.app.market.domain.repository.BetaUpdateChecker
import top.app.market.domain.repository.UpdatePreferencesRepository
import top.app.market.domain.repository.UserAccountRepository
import top.app.market.platform.UiPlatform
import top.app.market.resources.Res
import top.app.market.resources.beta_downloading
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

/**
 * 测试版弹窗的守门人。全部条件同时满足才弹窗：
 * 已注册且当前登录、开了“接收测试版”、有比当前 versionCode 更新的测试版、
 * 该版本没被点过“稍后再说”。检查失败（拉不到/超时/格式不对）静默无事发生。
 */
class BetaUpdateViewModel(
    private val checker: BetaUpdateChecker,
    private val prefs: UpdatePreferencesRepository,
    private val accounts: UserAccountRepository,
    private val uiPlatform: UiPlatform,
) : ViewModel() {

    private val _release = MutableStateFlow<BetaRelease?>(null)
    val release: StateFlow<BetaRelease?> = _release.asStateFlow()

    private var checked = false

    init {
        // 启动时已登录：检查一次；应用内刚登录：登录成功时再检查一次。
        viewModelScope.launch {
            accounts.currentEmail.collect { email ->
                if (email != null) {
                    checked = false
                    checkOnce()
                }
            }
        }
    }

    /** 应用回到前台时调用一次；已检查过不再重复拉取。 */
    fun checkOnce() {
        if (checked) return
        checked = true
        viewModelScope.launch {
            if (accounts.currentEmail.value == null) return@launch
            if (!prefs.receiveBetaUpdates.value) return@launch
            val latest = checker.checkLatest() ?: return@launch
            if (latest.versionCode <= checker.currentVersionCode()) return@launch
            if (latest.versionCode == prefs.dismissedBetaVersionCode.value) return@launch
            _release.value = latest
        }
    }

    fun dismiss(release: BetaRelease) {
        viewModelScope.launch { prefs.setDismissedBetaVersionCode(release.versionCode) }
        _release.value = null
    }

    fun downloadNow(release: BetaRelease) {
        checker.download(release)
        _release.value = null
        viewModelScope.launch {
            uiPlatform.showToast(getString(Res.string.beta_downloading))
        }
    }
}
