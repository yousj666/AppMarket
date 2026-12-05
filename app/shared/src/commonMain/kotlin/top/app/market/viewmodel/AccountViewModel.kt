package top.app.market.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import top.app.market.domain.repository.AuthError
import top.app.market.domain.repository.AuthResult
import top.app.market.domain.repository.UserAccountRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 注册/登录的单次结果：成功显示提示，失败显示对应错误。 */
data class AccountUiState(
    val busy: Boolean = false,
    val error: AuthError? = null,
    val notice: AuthNotice? = null,
)

enum class AuthNotice { REGISTERED, LOGGED_IN, LOGGED_OUT }

class AccountViewModel(
    private val accounts: UserAccountRepository,
) : ViewModel() {

    val currentEmail: StateFlow<String?> = accounts.currentEmail
    val cloudSyncEnabled: StateFlow<Boolean> = accounts.cloudSyncEnabled

    private val _uiState = MutableStateFlow(AccountUiState())
    val uiState: StateFlow<AccountUiState> = _uiState.asStateFlow()

    fun register(email: String, password: String, confirmPassword: String) {
        _uiState.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            when (val result = accounts.register(email, password, confirmPassword)) {
                is AuthResult.Success ->
                    _uiState.update { it.copy(busy = false, notice = AuthNotice.REGISTERED) }
                is AuthResult.Error ->
                    _uiState.update { it.copy(busy = false, error = result.reason) }
            }
        }
    }

    fun login(email: String, password: String) {
        _uiState.update { it.copy(busy = true, error = null, notice = null) }
        viewModelScope.launch {
            when (val result = accounts.login(email, password)) {
                is AuthResult.Success ->
                    _uiState.update { it.copy(busy = false, notice = AuthNotice.LOGGED_IN) }
                is AuthResult.Error ->
                    _uiState.update { it.copy(busy = false, error = result.reason) }
            }
        }
    }

    fun logout() {
        viewModelScope.launch {
            accounts.logout()
            _uiState.update { AccountUiState(notice = AuthNotice.LOGGED_OUT) }
        }
    }

    fun setCloudSyncEnabled(value: Boolean) {
        viewModelScope.launch { accounts.setCloudSyncEnabled(value) }
    }

    fun clearMessage() {
        _uiState.update { it.copy(error = null, notice = null) }
    }
}
