package top.app.market.data.security

/** SHA-256 hex digest of [input] (UTF-8). Platform crypto via expect/actual. */
internal expect fun sha256Hex(input: String): String

/** Fresh random 16-byte salt, hex-encoded. */
internal expect fun generateSaltHex(): String

/** Salted password hash: SHA-256("$salt:$password"). */
internal fun hashPassword(saltHex: String, password: String): String =
    sha256Hex("$saltHex:$password")
