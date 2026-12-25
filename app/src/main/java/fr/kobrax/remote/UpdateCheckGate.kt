package fr.kobrax.remote

/** Coalesces update checks and preserves a user's request for visible feedback.
 * Call only on the activity's main thread. */
internal class UpdateCheckGate {
    var inProgress = false
        private set
    private var showResult = false

    /** Returns true only for the caller responsible for launching the network request. */
    fun start(manual: Boolean): Boolean {
        if (inProgress) {
            showResult = showResult || manual
            return false
        }
        inProgress = true
        showResult = manual
        return true
    }

    /** Invoked on completion, including failure, before refreshing the UI. */
    fun finish(): Boolean {
        val requested = showResult
        showResult = false
        inProgress = false
        return requested
    }
}
