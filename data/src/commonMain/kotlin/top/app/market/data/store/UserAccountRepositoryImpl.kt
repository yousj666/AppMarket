package top.app.market.data.store

import top.app.market.data.local.PreferencesDataSource
import top.app.market.data.local.preferences.UserAccountPreferenceKeys
import top.app.market.data.platform.debugLog
import top.app.market.data.security.generateSaltHex
import top.app.market.data.security.hashPassword
import top.app.market.domain.repository.AuthError
import top.app.market.domain.repository.AuthResult
import top.app.market.domain.repository.UserAccountRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Local-only accounts: any number of emails, each with its own salted SHA-256 password hash.
 * No network involved; “cloud sync” is only a stored preference until a backend exists.
 */
internal class UserAccountRepositoryImpl(
    private val preferences: PreferencesDataSource,
    private val scope: CoroutineScope,
    private val json: Json,
) : UserAccountRepository {

    private val _currentEmail = MutableStateFlow<String?>(null)
    override val currentEmail: StateFlow<String?> = _currentEmail.asStateFlow()

    private val _cloudSyncEnabled = MutableStateFlow(false)
    override val cloudSyncEnabled: StateFlow<Boolean> = _cloudSyncEnabled.asStateFlow()

    private val mutex = Mutex()

    init {
        scope.launch {
            try {
                preferences.observe(UserAccountPreferenceKeys.CurrentEmail).collect {
                    _currentEmail.value = it?.takeIf { it.isNotBlank() }
                }
            } catch (error: Throwable) {
                debugLog("UserAccountRepository") { "observe current email failed: $error" }
            }
        }
        scope.launch {
            try {
                preferences.observe(UserAccountPreferenceKeys.CloudSyncEnabled).collect {
                    _cloudSyncEnabled.value = it
                }
            } catch (error: Throwable) {
                debugLog("UserAccountRepository") { "observe cloud sync failed: $error" }
            }
        }
    }

    override suspend fun setCloudSyncEnabled(value: Boolean) {
        preferences.put(UserAccountPreferenceKeys.CloudSyncEnabled, value)
    }

    override suspend fun register(
        email: String,
        password: String,
        confirmPassword: String,
    ): AuthResult = mutex.withLock {
        val normalized = email.trim().lowercase()
        if (!isValidEmail(normalized)) return AuthResult.Error(AuthError.INVALID_EMAIL)
        if (password.length < MIN_PASSWORD_LENGTH) return AuthResult.Error(AuthError.PASSWORD_TOO_SHORT)
        if (password != confirmPassword) return AuthResult.Error(AuthError.PASSWORD_MISMATCH)
        val accounts = readAccounts()
        if (normalized in accounts) return AuthResult.Error(AuthError.EMAIL_EXISTS)
        val salt = generateSaltHex()
        val updated = accounts + (normalized to (salt to hashPassword(salt, password)))
        preferences.put(UserAccountPreferenceKeys.Accounts, encodeAccounts(updated))
        preferences.put(UserAccountPreferenceKeys.CurrentEmail, normalized)
        AuthResult.Success(normalized)
    }

    override suspend fun login(email: String, password: String): AuthResult = mutex.withLock {
        val normalized = email.trim().lowercase()
        if (!isValidEmail(normalized)) return AuthResult.Error(AuthError.INVALID_EMAIL)
        val credential = readAccounts()[normalized] ?: return AuthResult.Error(AuthError.NO_ACCOUNT)
        if (hashPassword(credential.first, password) != credential.second) {
            return AuthResult.Error(AuthError.WRONG_PASSWORD)
        }
        preferences.put(UserAccountPreferenceKeys.CurrentEmail, normalized)
        AuthResult.Success(normalized)
    }

    override suspend fun logout() {
        preferences.put(UserAccountPreferenceKeys.CurrentEmail, "")
    }

    /** email -> (salt, hash). Corrupt payload is treated as no accounts. */
    private suspend fun readAccounts(): Map<String, Pair<String, String>> {
        val raw = preferences.read(UserAccountPreferenceKeys.Accounts)?.takeIf { it.isNotBlank() }
            ?: return emptyMap()
        return runCatching {
            val root = json.parseToJsonElement(raw).jsonObject
            root.entries.mapNotNull { (email, value) ->
                val obj = (value as? JsonObject) ?: return@mapNotNull null
                val salt = obj["salt"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val hash = obj["hash"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                email to (salt to hash)
            }.toMap()
        }.getOrElse {
            debugLog("UserAccountRepository") { "corrupt accounts payload: $it" }
            emptyMap()
        }
    }

    private fun encodeAccounts(accounts: Map<String, Pair<String, String>>): String =
        json.encodeToString<JsonObject>(
            buildJsonObject {
                accounts.forEach { (email, credential) ->
                    put(email, buildJsonObject {
                        put("salt", credential.first)
                        put("hash", credential.second)
                    })
                }
            },
        )

    private fun isValidEmail(email: String): Boolean {
        if (email.length !in 3..254) return false
        val at = email.indexOf('@')
        if (at <= 0 || at != email.lastIndexOf('@')) return false
        val domain = email.substring(at + 1)
        return '.' in domain && domain.first() != '.' && domain.last() != '.' &&
            email.all { it.isLetterOrDigit() || it in "._%+-@" }
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 6
    }
}
