package top.app.market.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.app.market.domain.repository.AuthError
import top.app.market.platform.UiPlatform
import top.app.market.resources.Res
import top.app.market.resources.account
import top.app.market.resources.account_benefit_beta
import top.app.market.resources.account_benefit_beta_summary
import top.app.market.resources.account_benefit_sync
import top.app.market.resources.account_benefit_sync_summary
import top.app.market.resources.account_benefits_title
import top.app.market.resources.account_cloud_sync
import top.app.market.resources.account_cloud_sync_summary
import top.app.market.resources.account_email
import top.app.market.resources.account_error_email_exists
import top.app.market.resources.account_error_invalid_email
import top.app.market.resources.account_error_no_account
import top.app.market.resources.account_error_password_mismatch
import top.app.market.resources.account_error_password_short
import top.app.market.resources.account_error_wrong_password
import top.app.market.resources.account_guest
import top.app.market.resources.account_guest_summary
import top.app.market.resources.account_logged_in_as
import top.app.market.resources.account_login
import top.app.market.resources.account_login_success
import top.app.market.resources.account_login_title
import top.app.market.resources.account_logout
import top.app.market.resources.account_logout_success
import top.app.market.resources.account_password
import top.app.market.resources.account_password_confirm
import top.app.market.resources.account_register
import top.app.market.resources.account_register_success
import top.app.market.resources.account_register_title
import top.app.market.ui.component.AppButton
import top.app.market.ui.component.MarketScaffold
import top.app.market.ui.component.PageVerticalPadding
import top.app.market.ui.component.SectionTitle
import top.app.market.viewmodel.AccountViewModel
import top.app.market.viewmodel.AuthNotice
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 我的账号：本地注册 / 登录 / 退出。密码只存加盐哈希，不存明文。
 * 不注册也能用全部功能（游客模式）；注册好处写在页面上。
 */
@Composable
fun AccountScreen(
    viewModel: AccountViewModel,
    onBack: () -> Unit,
) {
    val currentEmail by viewModel.currentEmail.collectAsStateWithLifecycle()
    val cloudSyncEnabled by viewModel.cloudSyncEnabled.collectAsStateWithLifecycle()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val uiPlatform = koinInject<UiPlatform>()

    var email by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var confirmPassword by rememberSaveable { mutableStateOf("") }
    var isRegister by rememberSaveable { mutableStateOf(false) }

    val registeredText = stringResource(Res.string.account_register_success)
    val loggedInText = stringResource(Res.string.account_login_success)
    val loggedOutText = stringResource(Res.string.account_logout_success)
    LaunchedEffect(state.notice) {
        when (state.notice) {
            AuthNotice.REGISTERED -> {
                uiPlatform.showToast(registeredText)
                password = ""
                confirmPassword = ""
            }
            AuthNotice.LOGGED_IN -> {
                uiPlatform.showToast(loggedInText)
                password = ""
                confirmPassword = ""
            }
            AuthNotice.LOGGED_OUT -> uiPlatform.showToast(loggedOutText)
            null -> Unit
        }
    }

    MarketScaffold(
        title = stringResource(Res.string.account),
        onBack = onBack,
    ) { innerPadding, backdropModifier, scrollBehavior ->
        val layoutDirection = LocalLayoutDirection.current
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .then(backdropModifier)
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(
                start = innerPadding.calculateStartPadding(layoutDirection) + 12.dp,
                end = innerPadding.calculateEndPadding(layoutDirection) + 12.dp,
                top = innerPadding.calculateTopPadding() + PageVerticalPadding,
                bottom = innerPadding.calculateBottomPadding() + PageVerticalPadding,
            ),
        ) {
            item(key = "status") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (currentEmail != null) {
                            Text(
                                text = stringResource(Res.string.account_logged_in_as, currentEmail!!),
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                        } else {
                            Text(
                                text = stringResource(Res.string.account_guest),
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(Res.string.account_guest_summary),
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            )
                        }
                    }
                }
            }
            if (currentEmail == null) {
                item(key = "form") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(
                                    if (isRegister) Res.string.account_register_title
                                    else Res.string.account_login_title,
                                ),
                                color = MiuixTheme.colorScheme.onSurface,
                            )
                            TextField(
                                value = email,
                                onValueChange = { email = it; viewModel.clearMessage() },
                                label = stringResource(Res.string.account_email),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            PasswordField(
                                value = password,
                                onValueChange = { password = it; viewModel.clearMessage() },
                                label = stringResource(Res.string.account_password),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (isRegister) {
                                PasswordField(
                                    value = confirmPassword,
                                    onValueChange = { confirmPassword = it; viewModel.clearMessage() },
                                    label = stringResource(Res.string.account_password_confirm),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            state.error?.let { error ->
                                Text(
                                    text = stringResource(error.stringRes()),
                                    color = MiuixTheme.colorScheme.onErrorContainer,
                                )
                            }
                            AppButton(
                                text = stringResource(
                                    if (isRegister) Res.string.account_register else Res.string.account_login,
                                ),
                                onClick = {
                                    if (isRegister) viewModel.register(email, password, confirmPassword)
                                    else viewModel.login(email, password)
                                },
                                enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            AppButton(
                                text = stringResource(
                                    if (isRegister) Res.string.account_login else Res.string.account_register,
                                ),
                                onClick = { isRegister = !isRegister; viewModel.clearMessage() },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            } else {
                item(key = "logout") {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                            AppButton(
                                text = stringResource(Res.string.account_logout),
                                onClick = viewModel::logout,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            item { SectionTitle(text = stringResource(Res.string.account_benefits_title)) }
            item(key = "benefits") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = stringResource(Res.string.account_benefit_beta),
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(Res.string.account_benefit_beta_summary),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                        Text(
                            text = stringResource(Res.string.account_benefit_sync),
                            color = MiuixTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(Res.string.account_benefit_sync_summary),
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
            item(key = "cloud-sync") {
                Card(modifier = Modifier.fillMaxWidth()) {
                    SwitchPreference(
                        title = stringResource(Res.string.account_cloud_sync),
                        summary = stringResource(Res.string.account_cloud_sync_summary),
                        checked = cloudSyncEnabled,
                        onCheckedChange = viewModel::setCloudSyncEnabled,
                    )
                }
            }
        }
    }
}

/** 密码输入框：圆点掩码，不依赖 Miuix TextField 未确认的参数。 */
@Composable
private fun PasswordField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        textStyle = MiuixTheme.textStyles.main.copy(color = MiuixTheme.colorScheme.onSurface),
        decorationBox = { innerTextField ->
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (value.isEmpty()) {
                    Text(text = label, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
                innerTextField()
            }
        },
        modifier = modifier,
    )
}

private fun AuthError.stringRes() = when (this) {
    AuthError.INVALID_EMAIL -> Res.string.account_error_invalid_email
    AuthError.PASSWORD_TOO_SHORT -> Res.string.account_error_password_short
    AuthError.PASSWORD_MISMATCH -> Res.string.account_error_password_mismatch
    AuthError.EMAIL_EXISTS -> Res.string.account_error_email_exists
    AuthError.NO_ACCOUNT -> Res.string.account_error_no_account
    AuthError.WRONG_PASSWORD -> Res.string.account_error_wrong_password
}
