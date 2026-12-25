package fr.kobrax.remote

import org.junit.Assert.*
import org.junit.Test

class LatestRefreshTest {
    private fun connection(profile: String = "A", token: String = "fixture-token") =
        RefreshConnection("http://homeassistant:80", token, profile, "kobra_x", "{}", false)

    @Test fun repeatedRefreshForSameConnectionIsCoalesced() {
        val gate = LatestRefresh<RefreshConnection>()
        val id = gate.begin(connection())!!
        assertNull(gate.begin(connection()))
        assertTrue(gate.finish(id))
        assertNotNull(gate.begin(connection()))
    }

    @Test fun switchingPrinterSupersedesAndCannotBeClearedByOldResponse() {
        val gate = LatestRefresh<RefreshConnection>()
        val first = gate.begin(connection())!!
        val second = gate.begin(connection("B"))!!
        assertFalse(gate.isCurrent(first))
        assertFalse(gate.finish(first))
        assertTrue(gate.isCurrent(second))
        assertTrue(gate.finish(second))
    }

    @Test fun changingCredentialsOrOfflineInvalidatesOutstandingCallback() {
        val gate = LatestRefresh<RefreshConnection>()
        val first = gate.begin(connection())!!
        val second = gate.begin(connection(token = "another-fixture"))!!
        assertFalse(gate.finish(first))
        gate.invalidate()
        assertFalse(gate.finish(second))
        assertFalse(connection().toString().contains("fixture-token"))
    }
}
