package top.app.market.domain.repository

import kotlinx.coroutines.flow.StateFlow

/** Local-first account. Passwords are stored only as salted hashes, never in plain text. */
sealed interface AuthResult {
    data class Success(val email: String) : AuthResult
    data class Error(val reason: AuthError) : AuthResult
}

enum class AuthError {
    INVALID_EMAIL,
    PASSWORD_TOO_SHORT,
    PASSWORD_MISMATCH,
    EMAIL_EXISTS,
    NO_ACCOUNT,
    WRONG_PASSWORD,
}

interface UserAccountRepository {
    /** Currently signed-in email, or null in guest mode. */
    val currentEmail: StateFlow<String?>

    /** Cloud sync is a preference only for now; there is no backend yet. */
    val cloudSyncEnabled: StateFlow<Boolean>
    suspend fun setCloudSyncEnabled(value: Boolean)

    suspend fun register(email: String, password: String, confirmPassword: String): AuthResult
    suspend fun login(email: String, password: String): AuthResult
    suspend fun logout()
}
