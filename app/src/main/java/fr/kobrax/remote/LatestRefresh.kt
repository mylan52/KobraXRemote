package fr.kobrax.remote

/** A refresh for another profile or connection supersedes the earlier one.
 * Callbacks may only finish their own request; a stale response cannot clear a newer request. */
internal class LatestRefresh<T> {
    private var sequence = 0L
    private var activeId: Long? = null
    private var activeContext: T? = null

    @Synchronized fun begin(context: T): Long? {
        if (activeId != null && activeContext == context) return null
        sequence += 1
        activeId = sequence
        activeContext = context
        return sequence
    }

    @Synchronized fun isCurrent(id: Long): Boolean = activeId == id

    @Synchronized fun finish(id: Long): Boolean {
        if (activeId != id) return false
        activeId = null
        activeContext = null
        return true
    }

    @Synchronized fun invalidate() {
        activeId = null
        activeContext = null
    }
}

/** Connection identity is never printed in diagnostic messages. */
internal data class RefreshConnection(
    val host: String,
    val token: String,
    val profileName: String,
    val modelId: String?,
    val entitiesJson: String,
    val offline: Boolean
) {
    override fun toString(): String = "RefreshConnection(redacted)"
}
