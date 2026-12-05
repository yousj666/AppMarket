package top.app.market.domain.repository

import top.app.market.domain.model.beta.BetaRelease

/**
 * Beta channel update checker. Fetches the beta manifest from the in-app channel
 * (https://yousj.cc/yousj-market/beta.json) — never from GitHub Releases.
 * Any fetch/parse failure returns null silently; callers must not surface an error.
 */
interface BetaUpdateChecker {
    /** Latest beta release, or null when there is none / the manifest is unreachable. */
    suspend fun checkLatest(): BetaRelease?

    /** Current installed version code of this app, for comparison with [BetaRelease.versionCode]. */
    suspend fun currentVersionCode(): Long

    /** Download the beta APK through the existing download manager and install it. */
    fun download(release: BetaRelease)
}
