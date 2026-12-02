package ps.ame.honeylab.core.session

import ps.ame.honeylab.core.common.Issue

enum class SessionState { IDLE, RUNNING, PAUSED, ERROR, AWAITING_APPROVAL, APPROVED, CANCELLED }

data class LogEntry(val timeMs: Long, val stage: String, val event: String, val detail: String = "")

/** Immutable, serialisable snapshot saved after every transition — the basis for "resume from last saved stage". */
data class SessionSnapshot(
    val id: String,
    val sampleId: Long?,
    val stages: List<String>,
    val currentIndex: Int,
    val state: SessionState,
    val stageResults: Map<String, String>,
    val pendingError: Issue?,
    val log: List<LogEntry>,
    val manualEdits: Map<String, String>,
)

/**
 * State machine for a guided inspection: start / pause / resume / redo / approve / cancel / manual edit.
 * Resuming re-checks the error condition through a verifier and continues from the saved stage — completed stages
 * are never repeated.
 */
class InspectionSession(initial: SessionSnapshot, private val clock: () -> Long = System::currentTimeMillis) {
    var snapshot: SessionSnapshot = initial
        private set

    val currentStage: String? get() = snapshot.stages.getOrNull(snapshot.currentIndex)

    private fun log(event: String, detail: String = "") =
        snapshot.log + LogEntry(clock(), currentStage ?: "-", event, detail)

    private fun require(vararg states: SessionState) {
        check(snapshot.state in states) { "Invalid action in state ${snapshot.state}" }
    }

    fun start() {
        require(SessionState.IDLE)
        snapshot = snapshot.copy(state = SessionState.RUNNING, currentIndex = 0, log = log("start"))
    }

    fun pause() {
        require(SessionState.RUNNING)
        snapshot = snapshot.copy(state = SessionState.PAUSED, log = log("pause"))
    }

    /** Called by the live camera / sensor monitor. Blocking issues stop the measurement. */
    fun reportIssue(issue: Issue) {
        require(SessionState.RUNNING)
        if (issue.severity == Issue.Severity.BLOCKING) {
            snapshot = snapshot.copy(state = SessionState.ERROR, pendingError = issue, log = log("error", issue.code))
        } else {
            snapshot = snapshot.copy(log = log("warning", issue.code))
        }
    }

    /**
     * "Continue": verifies that the error has been corrected, then resumes at the saved stage.
     * @param verifier returns remaining blocking issues (empty = fixed)
     * @return true if resumed
     */
    fun resume(verifier: () -> List<Issue>): Boolean {
        require(SessionState.PAUSED, SessionState.ERROR)
        val remaining = verifier().filter { it.severity == Issue.Severity.BLOCKING }
        if (remaining.isNotEmpty()) {
            snapshot = snapshot.copy(state = SessionState.ERROR, pendingError = remaining.first(), log = log("resume_refused", remaining.first().code))
            return false
        }
        snapshot = snapshot.copy(state = SessionState.RUNNING, pendingError = null, log = log("resume"))
        return true
    }

    fun completeStage(result: String) {
        require(SessionState.RUNNING)
        val st = currentStage ?: error("no stage")
        val results = snapshot.stageResults + (st to result)
        val next = snapshot.currentIndex + 1
        snapshot = if (next >= snapshot.stages.size)
            snapshot.copy(stageResults = results, currentIndex = next, state = SessionState.AWAITING_APPROVAL, log = log("stage_done", st))
        else snapshot.copy(stageResults = results, currentIndex = next, log = log("stage_done", st))
    }

    /** "Re-measure": discards the result of [stage] (default: current or last) and continues from there. */
    fun redo(stage: String? = null) {
        require(SessionState.RUNNING, SessionState.PAUSED, SessionState.ERROR, SessionState.AWAITING_APPROVAL)
        val target = stage ?: currentStage ?: snapshot.stages.last()
        val idx = snapshot.stages.indexOf(target)
        check(idx >= 0) { "unknown stage" }
        val kept = snapshot.stageResults.filterKeys { snapshot.stages.indexOf(it) < idx }
        snapshot = snapshot.copy(currentIndex = idx, stageResults = kept, state = SessionState.RUNNING, pendingError = null, log = log("redo", target))
    }

    fun manualEdit(key: String, value: String, reason: String) {
        require(SessionState.RUNNING, SessionState.PAUSED, SessionState.AWAITING_APPROVAL)
        require(reason.isNotBlank()) { "a reason is required for manual edits" }
        snapshot = snapshot.copy(manualEdits = snapshot.manualEdits + (key to value), log = log("manual_edit", "$key=$value; $reason"))
    }

    fun approve() {
        require(SessionState.AWAITING_APPROVAL)
        snapshot = snapshot.copy(state = SessionState.APPROVED, log = log("approve"))
    }

    fun cancel(reason: String = "") {
        check(snapshot.state != SessionState.APPROVED && snapshot.state != SessionState.CANCELLED) { "already closed" }
        snapshot = snapshot.copy(state = SessionState.CANCELLED, log = log("cancel", reason))
    }

    companion object {
        fun new(id: String, sampleId: Long?, stages: List<String>) =
            InspectionSession(SessionSnapshot(id, sampleId, stages, 0, SessionState.IDLE, emptyMap(), null, emptyList(), emptyMap()))
    }
}
