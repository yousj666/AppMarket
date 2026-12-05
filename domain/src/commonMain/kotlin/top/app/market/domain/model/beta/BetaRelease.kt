package top.app.market.domain.model.beta

/** One entry of the beta channel manifest (beta.json). Plain model — parsed by hand. */
data class BetaRelease(
    val versionCode: Long,
    val versionName: String = "",
    val downloadUrl: String,
    val changelog: String = "",
    /** APK size in bytes; 0 = unknown, the downloader probes it. */
    val size: Long = 0L,
)
