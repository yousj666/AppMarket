package top.app.market.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import top.app.market.domain.model.installer.InstallerAttributionMode
import top.app.market.domain.model.installer.InstallerCandidate
import top.app.market.domain.model.installer.InstallerMode
import top.app.market.domain.repository.InstallerDiscoveryRepository
import top.app.market.domain.repository.InstallerPreferencesRepository
import top.app.market.platform.UiPlatform
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class InstallerSettingsUiState(
    val mode: InstallerMode = InstallerMode.STANDARD,
    val saveToDownloads: Boolean = false,
    val autoLaunchConfirmUi: Boolean = true,
    val userActionNotRequiredConfigurable: Boolean = false,
    val userActionNotRequiredEnabled: Boolean = false,
    val deltaUpdateSupported: Boolean = false,
    val deltaUpdateEnabled: Boolean = false,
    val deltaFallbackNoticeEnabled: Boolean = true,
    val focusNotificationSupported: Boolean = false,
    val xiaomiIslandSupported: Boolean = false,
    val xiaomiIslandOptimizationEnabled: Boolean = false,
    val installationSupported: Boolean = false,
    val installerCandidates: List<InstallerCandidate> = emptyList(),
    val thirdPartyInstallerPackage: String = "",
    val showInstallerPicker: Boolean = false,
    val attributionMode: InstallerAttributionMode = InstallerAttributionMode.AUTO_BY_SOURCE,
    val attributionCustomPackage: String = "",
    val showCustomAttributionDialog: Boolean = false,
    /** “Shizuku 静默安装”开关（默认关）。开 = 安装走 Shizuku，关 = 恢复开之前的模式。 */
    val shizukuSilentInstallEnabled: Boolean = false,
    /** 打开开关时检测到 Shizuku 不可用，弹安装/授权指引。 */
    val showShizukuUnavailableDialog: Boolean = false,
)

class InstallerSettingsViewModel(
    private val controller: InstallerPreferencesRepository,
    private val discovery: InstallerDiscoveryRepository,
    platform: UiPlatform,
) : ViewModel() {

    private val installationSupported = platform.packageInstallationSupported

    private val _uiState = MutableStateFlow(
        InstallerSettingsUiState(installationSupported = installationSupported)
    )
    val uiState: StateFlow<InstallerSettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            // 偏好读取链路上任何一环抛错都不应让设置页崩溃：失败即保留默认值
            runCatchingCancellable { loadInitialState() }
        }
    }

    private suspend fun loadInitialState() {
        val candidates = if (installationSupported) {
            runCatchingCancellable { discovery.listCandidates() }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val persistedPackage = controller.thirdPartyInstallerPackage()
        val selectedPackage = persistedPackage.takeIf { packageName ->
            candidates.any { it.packageName == packageName }
        }.orEmpty()
        val persistedMode = controller.mode()
        val mode = if (persistedMode == InstallerMode.THIRD_PARTY && selectedPackage.isBlank()) {
            controller.setMode(InstallerMode.STANDARD)
            InstallerMode.STANDARD
        } else {
            persistedMode
        }
        if (persistedPackage.isNotBlank() && selectedPackage.isBlank()) {
            controller.setThirdPartyInstallerPackage("")
        }
        _uiState.value = InstallerSettingsUiState(
            mode = mode,
            saveToDownloads = controller.saveToDownloads(),
            autoLaunchConfirmUi = controller.autoLaunchConfirmUi(),
            userActionNotRequiredConfigurable = controller.userActionNotRequiredConfigurable(),
            userActionNotRequiredEnabled = controller.userActionNotRequiredEnabled(),
            deltaUpdateSupported = controller.deltaUpdateSupported(),
            deltaUpdateEnabled = controller.deltaUpdateEnabled(),
            deltaFallbackNoticeEnabled = controller.deltaFallbackNoticeEnabled(),
            focusNotificationSupported = controller.focusNotificationSupported(),
            xiaomiIslandSupported = controller.xiaomiIslandSupported(),
            xiaomiIslandOptimizationEnabled = controller.xiaomiIslandOptimizationEnabled(),
            installationSupported = installationSupported,
            installerCandidates = candidates,
            thirdPartyInstallerPackage = selectedPackage,
            attributionMode = controller.attributionMode(),
            attributionCustomPackage = controller.attributionCustomPackage(),
            shizukuSilentInstallEnabled = controller.shizukuSilentInstallEnabled(),
        )
    }

    /**
     * Shizuku 静默安装开关。打开时先检测 Shizuku 是否可用，不可用就弹窗指引安装/授权，
     * 开关保持关闭；可用才记下当前模式并切到 SHIZUKU。关闭时恢复打开前的模式。
     */
    fun setShizukuSilentInstall(enabled: Boolean) {
        if (!installationSupported) return
        if (!enabled) {
            viewModelScope.launch {
                controller.setShizukuSilentInstallEnabled(false)
                val previous = controller.shizukuPreviousMode()
                controller.setMode(previous)
                _uiState.update { it.copy(shizukuSilentInstallEnabled = false, mode = previous) }
            }
            return
        }
        viewModelScope.launch {
            val available = runCatchingCancellable { discovery.isShizukuAvailable() }.getOrDefault(false)
            if (!available) {
                _uiState.update { it.copy(showShizukuUnavailableDialog = true) }
                return@launch
            }
            controller.setShizukuPreviousMode(controller.mode())
            controller.setShizukuSilentInstallEnabled(true)
            controller.setMode(InstallerMode.SHIZUKU)
            _uiState.update { it.copy(shizukuSilentInstallEnabled = true, mode = InstallerMode.SHIZUKU) }
        }
    }

    fun dismissShizukuUnavailableDialog() {
        _uiState.update { it.copy(showShizukuUnavailableDialog = false) }
    }

    fun setMode(mode: InstallerMode) {
        if (mode == InstallerMode.THIRD_PARTY) {
            showThirdPartyInstallerPicker()
            return
        }
        _uiState.update {
            // 手动切走别的模式时，静默安装开关同步关闭，避免开关与实际模式不一致
            it.copy(mode = mode, shizukuSilentInstallEnabled = if (mode == InstallerMode.SHIZUKU) it.shizukuSilentInstallEnabled else false)
        }
        viewModelScope.launch {
            controller.setMode(mode)
            if (mode != InstallerMode.SHIZUKU) controller.setShizukuSilentInstallEnabled(false)
        }
    }

    fun showThirdPartyInstallerPicker() {
        if (!installationSupported) return
        _uiState.update { it.copy(showInstallerPicker = true) }
        viewModelScope.launch {
            val candidates = runCatchingCancellable { discovery.listCandidates() }.getOrDefault(emptyList())
            val selectedPackage = _uiState.value.thirdPartyInstallerPackage.takeIf { packageName ->
                candidates.any { it.packageName == packageName }
            }.orEmpty()
            if (_uiState.value.mode == InstallerMode.THIRD_PARTY && selectedPackage.isBlank()) {
                controller.setMode(InstallerMode.STANDARD)
            }
            if (_uiState.value.thirdPartyInstallerPackage.isNotBlank() && selectedPackage.isBlank()) {
                controller.setThirdPartyInstallerPackage("")
            }
            _uiState.update {
                it.copy(
                    mode = if (it.mode == InstallerMode.THIRD_PARTY && selectedPackage.isBlank()) {
                        InstallerMode.STANDARD
                    } else {
                        it.mode
                    },
                    installerCandidates = candidates,
                    thirdPartyInstallerPackage = selectedPackage,
                )
            }
        }
    }

    fun dismissThirdPartyInstallerPicker() {
        _uiState.update { it.copy(showInstallerPicker = false) }
    }

    fun selectThirdPartyInstaller(candidate: InstallerCandidate) {
        if (_uiState.value.installerCandidates.none { it.packageName == candidate.packageName }) return
        _uiState.update {
            it.copy(
                mode = InstallerMode.THIRD_PARTY,
                thirdPartyInstallerPackage = candidate.packageName,
                showInstallerPicker = false,
                shizukuSilentInstallEnabled = false,
            )
        }
        viewModelScope.launch {
            controller.setThirdPartyInstallerPackage(candidate.packageName)
            controller.setMode(InstallerMode.THIRD_PARTY)
            controller.setShizukuSilentInstallEnabled(false)
        }
    }

    fun setSaveToDownloads(enabled: Boolean) {
        _uiState.update { it.copy(saveToDownloads = enabled) }
        viewModelScope.launch { controller.setSaveToDownloads(enabled) }
    }

    fun setAutoLaunchConfirmUi(enabled: Boolean) {
        _uiState.update { it.copy(autoLaunchConfirmUi = enabled) }
        viewModelScope.launch { controller.setAutoLaunchConfirmUi(enabled) }
    }

    fun setUserActionNotRequiredEnabled(enabled: Boolean) {
        val state = _uiState.value
        if (state.mode != InstallerMode.STANDARD || !state.userActionNotRequiredConfigurable) return
        _uiState.update { it.copy(userActionNotRequiredEnabled = enabled) }
        viewModelScope.launch { controller.setUserActionNotRequiredEnabled(enabled) }
    }

    fun setDeltaFallbackNoticeEnabled(enabled: Boolean) {
        _uiState.update { it.copy(deltaFallbackNoticeEnabled = enabled) }
        viewModelScope.launch { controller.setDeltaFallbackNoticeEnabled(enabled) }
    }

    fun setDeltaUpdateEnabled(enabled: Boolean) {
        if (!_uiState.value.deltaUpdateSupported) return
        _uiState.update { it.copy(deltaUpdateEnabled = enabled) }
        viewModelScope.launch { controller.setDeltaUpdateEnabled(enabled) }
    }

    fun setXiaomiIslandOptimizationEnabled(enabled: Boolean) {
        _uiState.update { it.copy(xiaomiIslandOptimizationEnabled = enabled) }
        viewModelScope.launch { controller.setXiaomiIslandOptimizationEnabled(enabled) }
    }

    fun setAttributionMode(mode: InstallerAttributionMode) {
        _uiState.update { it.copy(attributionMode = mode) }
        viewModelScope.launch { controller.setAttributionMode(mode) }
        if (mode == InstallerAttributionMode.CUSTOM && _uiState.value.attributionCustomPackage.isBlank()) {
            showCustomAttributionDialog()
        }
    }

    fun showCustomAttributionDialog() {
        _uiState.update { it.copy(showCustomAttributionDialog = true) }
    }

    fun dismissCustomAttributionDialog() {
        _uiState.update { it.copy(showCustomAttributionDialog = false) }
    }

    fun setAttributionCustomPackage(packageName: String) {
        val trimmed = packageName.trim()
        _uiState.update {
            it.copy(
                attributionCustomPackage = trimmed,
                showCustomAttributionDialog = false,
            )
        }
        viewModelScope.launch { controller.setAttributionCustomPackage(trimmed) }
    }
}
