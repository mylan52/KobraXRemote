package fr.kobrax.remote

/** Identifies the selected monitoring target without logging credentials. */
internal data class MonitorScope(
    val host: String,
    val token: String,
    val profile: String,
    val generation: String
) {
    override fun toString(): String = "MonitorScope(redacted)"
}

/** A completion requires a known, uninterrupted baseline for the same selected connection. */
internal object MonitorTransition {
    private val finishedStates = setOf("idle", "finished", "complete", "completed", "ready",
        "terminé", "termine", "print_finished", "print_complete", "print_completed",
        "impression terminée", "impression terminee")
    private val explicitActiveStates = setOf("printing", "busy", "paused", "pause",
        "impression", "impression en cours")

    fun knownFinished(state: String): Boolean =
        state.trim().lowercase(java.util.Locale.ROOT) in finishedStates

    fun eligibleForAutomaticCooldown(previous: String, current: String): Boolean =
        previous.trim().lowercase(java.util.Locale.ROOT) in explicitActiveStates && knownFinished(current)

    fun completed(hasBaseline: Boolean, wasPrinting: Boolean, finished: Boolean, sameScope: Boolean): Boolean =
        hasBaseline && wasPrinting && finished && sameScope
}
