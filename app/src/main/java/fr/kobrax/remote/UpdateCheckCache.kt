package fr.kobrax.remote

/** Only reuse a successful result from the currently installed build. */
internal object UpdateCheckCache {
    fun isFresh(
        result: String?,
        checkedBuild: Int,
        installedBuild: Int,
        checkedAt: Long,
        now: Long,
        ttl: Long
    ): Boolean =
        result == "up_to_date" &&
            checkedBuild == installedBuild &&
            checkedAt > 0L &&
            now >= checkedAt &&
            now - checkedAt < ttl
}
