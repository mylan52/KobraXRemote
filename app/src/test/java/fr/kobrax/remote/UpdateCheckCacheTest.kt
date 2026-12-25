package fr.kobrax.remote

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckCacheTest {
    private val now = 2_000_000L
    private val ttl = 30L * 60L * 1000L

    @Test fun currentBuildRecentSuccessIsReused() {
        assertTrue(UpdateCheckCache.isFresh("up_to_date", 89, 89, now - 1, now, ttl))
    }

    @Test fun priorBuildAndLegacyCacheForceRecheck() {
        assertFalse(UpdateCheckCache.isFresh("up_to_date", 88, 89, now - 1, now, ttl))
        assertFalse(UpdateCheckCache.isFresh("up_to_date", -1, 89, now - 1, now, ttl))
    }

    @Test fun expiredAndFutureTimestampsAreRejected() {
        assertFalse(UpdateCheckCache.isFresh("up_to_date", 89, 89, now - ttl, now, ttl))
        assertFalse(UpdateCheckCache.isFresh("up_to_date", 89, 89, now + 1, now, ttl))
        assertFalse(UpdateCheckCache.isFresh("up_to_date", 89, 89, 0, now, ttl))
    }

    @Test fun otherResultsDoNotSuppressChecks() {
        assertFalse(UpdateCheckCache.isFresh("update_available", 89, 89, now - 1, now, ttl))
        assertFalse(UpdateCheckCache.isFresh("no_release", 89, 89, now - 1, now, ttl))
    }
}
