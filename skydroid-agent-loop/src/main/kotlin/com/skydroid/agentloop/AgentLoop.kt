package com.skydroid.agentloop

import com.skydroid.protocol.Action
import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.AgentPhase
import com.skydroid.protocol.AgentStatus
import com.skydroid.protocol.CompletedStep
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import com.skydroid.protocol.Observation
import com.skydroid.protocol.PhoneControl
import com.skydroid.protocol.ScreenElement
import com.skydroid.protocol.SwipeDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

internal sealed class TaskFailure(val label: String, val detail: String) : Exception(detail) {
    class Model(detail: String) : TaskFailure("Model Error", detail)
    class Phone(detail: String) : TaskFailure("Phone Error", detail)
    class Limit(detail: String) : TaskFailure("Step Limit", detail)

    companion object {
        fun describe(error: Throwable): String {
            val line = (error.message ?: error.javaClass.simpleName)
                .lineSequence()
                .firstOrNull { it.isNotBlank() }
                ?: "Unknown error"
            return if (line.length > 120) line.take(119) + "\u2026" else line
        }
    }
}

private fun Action.statusLabel(): String = when (this) {
    is Action.Tap, is Action.TapPoint -> "Tapping"
    is Action.Type -> "Typing"
    Action.Enter -> "Entering"
    is Action.Swipe -> "Scrolling"
    Action.Home -> "Going Home"
    Action.Back -> "Going Back"
    is Action.Open -> "Opening $app"
    is Action.SystemIntent -> "Running $kind"
    is Action.Wait -> "Waiting"
    is Action.Confirm -> "Confirming"
    is Action.Say -> "Answering"
    is Action.Done -> "Done"
}

/**
 * Core Skydroid turn orchestrator ported from Stardive's Swift `AgentLoop` actor.
 * Supports early start mid-sentence, interruption/correction, deterministic RiskGate countdown,
 * ScreenTrust batching, grouped keypad taps, 2-second tap freshness recheck, local commands
 * (including Android Back), and **live mid-session model switching** via [notifyModelSwapped].
 */
class AgentLoop(
    private val phone: PhoneControl,
    private val model: ActionModel,
    @Volatile var config: AgentLoopConfig = AgentLoopConfig(),
    private val clock: AgentClock = SystemClock(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    private val statusChannel = Channel<AgentStatus>(Channel.UNLIMITED)
    private val metricsChannel = Channel<TaskMetrics>(Channel.UNLIMITED)
    val statuses: Flow<AgentStatus> = statusChannel.receiveAsFlow()
    val metrics: Flow<TaskMetrics> = metricsChannel.receiveAsFlow()

    private val mutex = Mutex()
    private var lastStatus: AgentStatus = AgentStatus.Listening
    private var assignment: Assignment? = null
    private var assignmentCount = 0
    private var workJob: Job? = null
    private var unfinishedWork = 0
    private var isCountingDown = false
    private var activeTurnSerial: Int? = null
    private var activeTurnAssignmentId: Int? = null
    private var turnCount = 0

    private var speechCount = 0
    private var speechWaiters = mutableListOf<CompletableDeferred<Unit>>()

    private var glance: Glance? = null
    private var isGlancing = false
    private var unsettledSinceMs: Long? = null
    private var lastTouchDrewItsScreen = false
    @Volatile private var activeModelJob: Job? = null
    @Volatile private var modelSwapRequested = false

    init {
        statusChannel.trySend(AgentStatus.Listening)
    }

    fun handleUtterance(utterance: String) {
        val heard = utterance.trim()
        if (heard.isEmpty()) return
        scope.launch {
            mutex.withLock {
                val cmd = LocalCommand.parse(heard)
                if (cmd != null) {
                    runLocalCommandLocked(cmd, heard)
                    return@withLock
                }
                val now = clock.nowMs()
                val cur = assignment
                if (cur != null && !cur.isSpoken && activeTurnAssignmentId == cur.id) {
                    cur.spoken = heard
                    cur.isSpoken = true
                    cur.spokenAtMs = now
                    speechMovedLocked()
                    return@withLock
                }
                beginLocked(heard, isSpoken = true, nowMs = now)
            }
        }
    }

    fun handlePartial(partial: String) {
        val heard = partial.trim()
        if (heard.isEmpty()) return
        scope.launch {
            mutex.withLock {
                if (isCountingDown) {
                    isCountingDown = false
                    workJob?.cancel()
                    speechMovedLocked()
                    assignment?.endedAtMs = clock.nowMs()
                    emitLocked(AgentStatus.Listening)
                    return@withLock
                }
                val now = clock.nowMs()
                val cur = assignment
                if (config.startsWhileSpeaking && cur != null && !cur.isSpoken && activeTurnAssignmentId == cur.id) {
                    if (cur.spoken == heard) return@withLock
                    cur.spoken = heard
                    speechMovedLocked()
                    return@withLock
                }
                if (LocalCommand.parse(heard) != null) return@withLock
                if (config.startsWhileSpeaking && Transcript.words(heard).size >= 2) {
                    beginLocked(heard, isSpoken = false, nowMs = now)
                    return@withLock
                }
            }
        }
    }

    /**
     * Called when the user switches between Needle 3, Hybrid, or BYO API while the app is open.
     * Cancels any in-flight model stream so the active turn immediately retries on the new model
     * without dropping the microphone or losing task history!
     */
    fun notifyModelSwapped() {
        modelSwapRequested = true
        activeModelJob?.cancel()
    }

    suspend fun cancelPendingConfirmation() {
        mutex.withLock {
            if (!isCountingDown) return
            dismissLocked(AgentStatus(AgentPhase.DONE, "Cancelled", lastStatus.detail))
        }
    }

    suspend fun stop() {
        mutex.withLock {
            dismissLocked(AgentStatus(AgentPhase.DONE, "Stopped"))
        }
    }

    private fun beginLocked(heard: String, isSpoken: Boolean, nowMs: Long) {
        val cur = assignment
        val target = if (cur != null && cur.acceptsCorrection(nowMs, config.correctionWindowMs)) {
            if (cur.isSpoken) cur.earlier = cur.instruction
            cur.spoken = heard
            cur.isSpoken = isSpoken
            cur.spokenAtMs = if (isSpoken) nowMs else null
            cur.endedAtMs = null
            cur
        } else {
            assignmentCount += 1
            Assignment(assignmentCount, spoken = heard, isSpoken = isSpoken, spokenAtMs = if (isSpoken) nowMs else null).also {
                assignment = it
            }
        }
        turnCount += 1
        activeTurnSerial = turnCount
        activeTurnAssignmentId = target.id
        val turn = Turn(
            serial = turnCount,
            assignmentId = target.id,
            heard = heard,
            startedAtMs = nowMs,
            spokenAtMs = target.spokenAtMs,
            metrics = TaskMetrics(instruction = target.instruction, utteranceReceivedAtMs = nowMs),
        )
        emitLocked(AgentStatus(AgentPhase.THINKING, "Thinking", heard))
        startWorkLocked { runTurn(turn) }
    }

    private fun startWorkLocked(body: suspend () -> Unit) {
        val previous = workJob
        previous?.cancel()
        activeModelJob?.cancel()
        speechMovedLocked()
        isCountingDown = false
        unfinishedWork += 1
        workJob = scope.launch {
            try {
                previous?.join()
                body()
            } finally {
                mutex.withLock { unfinishedWork = (unfinishedWork - 1).coerceAtLeast(0) }
            }
        }
    }

    private fun dismissLocked(status: AgentStatus) {
        assignment = null
        activeTurnSerial = null
        activeTurnAssignmentId = null
        emitLocked(status)
        startWorkLocked { returnToListening() }
    }

    private suspend fun returnToListening() {
        try {
            clock.sleepMs(config.outcomePauseMs)
            mutex.withLock { emitLocked(AgentStatus.Listening) }
        } catch (_: CancellationException) {
            // Interrupted by newer work.
        }
    }

    private fun emitLocked(status: AgentStatus) {
        if (status != lastStatus) {
            lastStatus = status
            statusChannel.trySend(status)
        }
    }

    private suspend fun emit(status: AgentStatus) = mutex.withLock { emitLocked(status) }

    private fun runLocalCommandLocked(cmd: LocalCommand, heard: String) {
        when (cmd) {
            LocalCommand.Stop -> dismissLocked(AgentStatus(AgentPhase.DONE, "Stopped", heard))
            LocalCommand.Home -> runOnPhoneLocked(Action.Home, heard)
            LocalCommand.Back -> runOnPhoneLocked(Action.Back, heard)
            LocalCommand.ScrollDown -> runOnPhoneLocked(Action.Swipe(SwipeDirection.UP), heard)
            LocalCommand.ScrollUp -> runOnPhoneLocked(Action.Swipe(SwipeDirection.DOWN), heard)
        }
    }

    private fun runOnPhoneLocked(action: Action, heard: String) {
        assignment = null
        emitLocked(AgentStatus(AgentPhase.ACTING, action.statusLabel(), heard))
        startWorkLocked { performLocal(action) }
    }

    private suspend fun performLocal(action: Action) {
        try {
            val emptyObs = Observation(null, 0.0, 0.0, emptyList())
            try {
                phone.perform(action, emptyObs)
            } finally {
                mutex.withLock { unsettledSinceMs = clock.nowMs() }
            }
            emit(AgentStatus.Listening)
        } catch (_: CancellationException) {
            // Interrupted.
        } catch (e: Throwable) {
            emit(AgentStatus(AgentPhase.ERROR, "Phone Error", TaskFailure.describe(e)))
            returnToListening()
        }
    }

    private suspend fun runTurn(turn: Turn) {
        try {
            pursue(turn)
            turn.metrics.outcome = TaskOutcome.Done
        } catch (_: CancellationException) {
            turn.metrics.outcome = if (turn.isDone) TaskOutcome.Done else TaskOutcome.Interrupted
        } catch (e: Throwable) {
            if (turn.isDone) {
                turn.metrics.outcome = TaskOutcome.Done
            } else {
                val failure = e as? TaskFailure ?: TaskFailure.Model(TaskFailure.describe(e))
                mutex.withLock {
                    if (assignment?.id == turn.assignmentId) assignment?.endedAtMs = clock.nowMs()
                    emitLocked(AgentStatus(AgentPhase.ERROR, failure.label, failure.detail))
                }
                turn.metrics.outcome = TaskOutcome.Failed(failure.detail)
            }
        }
        mutex.withLock {
            if (activeTurnSerial == turn.serial) {
                val cur = assignment
                if (cur != null && cur.id == turn.assignmentId && turn.spokenAtMs == null && cur.isSpoken) {
                    turn.spokenAtMs = cur.spokenAtMs
                }
                if (turn.startedAtMs != turn.spokenAtMs && cur != null && cur.id == turn.assignmentId) {
                    turn.metrics.instruction = cur.instruction
                }
                activeTurnSerial = null
                activeTurnAssignmentId = null
            }
        }
        val ref = turn.spokenAtMs ?: turn.startedAtMs
        turn.metrics.utteranceReceivedAtMs = ref
        turn.metrics.startedEarlyByMs = (ref - turn.startedAtMs).coerceAtLeast(0L)
        turn.metrics.firstActionEmittedAfterMs = turn.firstEmittedAtMs?.minus(ref)
        turn.metrics.firstActionPerformedAfterMs = turn.firstPerformedAtMs?.minus(ref)
        turn.metrics.totalTimeMs = clock.nowMs() - ref
        metricsChannel.trySend(turn.metrics)
        if (turn.metrics.outcome != TaskOutcome.Interrupted) {
            returnToListening()
        }
    }

    private suspend fun pursue(turn: Turn) {
        var obs = firstLook()
        var lookedAtMs = clock.nowMs()
        while (true) {
            emit(AgentStatus(AgentPhase.THINKING, "Thinking", currentHeard(turn)))
            val before = obs
            val performedBefore = turn.metrics.actions
            val end = runBatch(obs, turn)
            if (end is BatchEnd.Done) return

            if (turn.metrics.modelCalls - turn.metrics.earlyModelCalls >= config.maxModelCalls) {
                throw TaskFailure.Limit("Stopped after ${config.maxModelCalls} model calls without finishing")
            }

            obs = when (end) {
                BatchEnd.Done -> return
                is BatchEnd.Reconsider -> end.observation
                BatchEnd.AskAgain -> if (clock.nowMs() - lookedAtMs <= config.earlyLookLifetimeMs) obs else phone.observe(true)
                is BatchEnd.LookAgain -> if (!end.afterTouching) {
                    phone.observe(includeImage = true)
                } else if (lastTouchDrewItsScreen) {
                    mutex.withLock { unsettledSinceMs = null }
                    phone.observe(includeImage = true)
                } else {
                    settledLook()
                }
            }
            if (turn.metrics.actions > performedBefore) {
                noteTapResult(before, obs, turn)
            } else if (!before.sameControlsAs(obs)) {
                turn.missedPoint = null
            }
            lookedAtMs = clock.nowMs()
        }
    }

    private suspend fun firstLook(): Observation {
        val recentUnsettled = mutex.withLock {
            val s = unsettledSinceMs
            s != null && clock.nowMs() - s < UNSETTLED_WINDOW_MS
        }
        return if (recentUnsettled) settledLook() else phone.observe(includeImage = true)
    }

    private suspend fun settledLook(): Observation {
        val look = config.settling.settledLook(phone, clock)
        mutex.withLock { unsettledSinceMs = null }
        return look
    }

    private suspend fun settle() {
        config.settling.waitUntilSettled(phone, clock)
        mutex.withLock { unsettledSinceMs = null }
    }

    private sealed class BatchEnd {
        data object Done : BatchEnd()
        data class Reconsider(val observation: Observation) : BatchEnd()
        data class LookAgain(val afterTouching: Boolean) : BatchEnd()
        data object AskAgain : BatchEnd()
    }

    private suspend fun openPostComposer(initial: Observation, turn: Turn): BatchEnd {
        var screen = initial
        if (!PostComposer.isX(screen)) {
            val launch = Channel<ModelEvent>(Channel.UNLIMITED)
            launch.trySend(ModelEvent.ActionEmitted(Action.Open("X")))
            launch.close()
            carryOut(launch, screen, askedWhileHearing = null, openingPost = false, turn = turn)
            screen = phone.observe(includeImage = false)
        }
        if (!PostComposer.editorVisible(screen) && PostComposer.button(screen) == null) {
            clock.sleepMs(150L)
            screen = phone.observe(includeImage = false)
        }
        val steps = Channel<ModelEvent>(Channel.UNLIMITED)
        if (!PostComposer.editorVisible(screen)) {
            val target = PostComposer.button(screen)
                ?: throw TaskFailure.Phone("Couldn't identify the Compose post button. Open X's Home tab and try again.")
            steps.trySend(ModelEvent.ActionEmitted(Action.Tap(target.index)))
        }
        steps.trySend(ModelEvent.ActionEmitted(Action.Done("Post editor open")))
        steps.close()
        val res = carryOut(steps, screen, askedWhileHearing = null, openingPost = true, turn = turn)
        if (res !is BatchEnd.Done) {
            throw TaskFailure.Phone("Couldn't verify the post editor. Stopped without another tap.")
        }
        return BatchEnd.Done
    }

    private suspend fun runBatch(observation: Observation, turn: Turn): BatchEnd {
        if (!sentenceHasEnded(turn) && turn.metrics.earlyModelCalls >= config.maxEarlyModelCalls) {
            while (!sentenceHasEnded(turn)) nextSpeech()
        }
        val (request, early, askedSpoken) = mutex.withLock {
            val cur = assignment ?: throw CancellationException()
            if (cur.id != turn.assignmentId || activeTurnSerial != turn.serial) throw CancellationException()
            if (turn.spokenAtMs == null && cur.isSpoken) turn.spokenAtMs = cur.spokenAtMs
            val isEarly = !cur.isSpoken
            val req = ModelRequest(
                instruction = cur.instruction,
                observation = observation,
                history = cur.history.toList(),
                sentenceUnfinished = isEarly,
            )
            Triple(req, isEarly, cur.spoken)
        }
        if (PostComposer.requested(askedSpoken, observation)) {
            return if (early) {
                speechAfter(askedSpoken, turn)
                BatchEnd.AskAgain
            } else {
                openPostComposer(observation, turn)
            }
        }

        turn.metrics.modelCalls += 1
        if (early) turn.metrics.earlyModelCalls += 1

        modelSwapRequested = false
        val events = Channel<ModelEvent>(Channel.UNLIMITED)
        val producer = scope.launch {
            try {
                model.actions(request).collect { event -> events.trySend(event) }
                events.close()
            } catch (e: Throwable) {
                events.close(e)
            }
        }
        activeModelJob = producer
        return try {
            carryOut(events, observation, if (early) askedSpoken else null, openingPost = false, turn = turn)
        } catch (e: CancellationException) {
            if (modelSwapRequested && coroutineContextIsActive()) {
                modelSwapRequested = false
                BatchEnd.AskAgain
            } else {
                throw e
            }
        } finally {
            if (activeModelJob === producer) activeModelJob = null
            producer.cancel()
        }
    }

    private suspend fun coroutineContextIsActive(): Boolean = kotlin.coroutines.coroutineContext.isActive

    private suspend fun carryOut(
        events: Channel<ModelEvent>,
        observation: Observation,
        askedWhileHearing: String?,
        openingPost: Boolean,
        turn: Turn,
    ): BatchEnd {
        var trust = ScreenTrust.AS_OBSERVED
        var announcedRisk: String? = null
        var sawAction = false
        var touchedPhone = false
        var expectsEditor = false
        var heardThen = askedWhileHearing
        val pendingBuffered = ArrayDeque<ModelEvent>()

        suspend fun nextEvent(): ModelEvent? {
            if (pendingBuffered.isNotEmpty()) return pendingBuffered.removeFirst()
            val received = events.receiveCatching()
            if (received.isFailure) {
                val err = received.exceptionOrNull()
                if (err != null) throw err
                return null
            }
            return received.getOrNull()
        }

        suspend fun drainReady() {
            while (true) {
                val r = events.tryReceive()
                if (r.isSuccess) pendingBuffered.addLast(r.getOrThrow()) else break
            }
        }

        try {
            while (true) {
                val event = nextEvent() ?: break
                if (event is ModelEvent.Finished) {
                    turn.metrics.modelTimings.add(event.timing)
                    continue
                }
                val action = (event as ModelEvent.ActionEmitted).action
                if (turn.isDone) continue
                if (turn.firstEmittedAtMs == null) turn.firstEmittedAtMs = clock.nowMs()
                sawAction = true

                val asked = heardThen
                if (asked != null) {
                    if (PostComposer.requested(currentHeard(turn), observation)) {
                        return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                    }
                    var speech = checkSpeech(asked, turn)
                    if (action is Action.Wait) continue
                    val needsRest = needsRestOfSentence(action, observation, asked)
                    if (needsRest && speech == SpeechChange.UNCHANGED) {
                        speech = speechAfter(asked, turn)
                    }
                    when (speech) {
                        SpeechChange.ENDED_AS_ASKED -> {
                            heardThen = null
                            noteSentenceEnd(turn)
                        }
                        SpeechChange.SAID_MORE -> if (needsRest) return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                        SpeechChange.REVISED -> return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                        SpeechChange.UNCHANGED -> {}
                    }
                }

                when (action) {
                    is Action.Done -> {
                        if (expectsEditor) {
                            val checked = settledLook()
                            val opened = if (openingPost) PostComposer.editorVisible(checked) else checked.openedEditorSince(observation)
                            if (!opened) return BatchEnd.Reconsider(checked)
                        }
                        recordStep(CompletedStep(action), turn.assignmentId)
                        mutex.withLock {
                            if (assignment?.id == turn.assignmentId) assignment?.endedAtMs = clock.nowMs()
                            emitLocked(AgentStatus(AgentPhase.DONE, "Done", turn.answer ?: action.summary))
                        }
                        turn.isDone = true
                    }
                    is Action.Say -> {
                        recordStep(CompletedStep(action), turn.assignmentId)
                        turn.answer = action.text
                        emit(AgentStatus(AgentPhase.ACTING, "Answering", action.text))
                    }
                    is Action.Confirm -> {
                        announcedRisk = action.what
                    }
                    else -> {
                        if (!trust.permits(action)) return BatchEnd.LookAgain(touchedPhone)
                        if (turn.metrics.actions >= config.maxActions) {
                            throw TaskFailure.Limit("Stopped after ${config.maxActions} actions without finishing")
                        }
                        observation.problemWith(action)?.let { prob ->
                            recordStep(CompletedStep(action, outcome = "failed: $prob"), turn.assignmentId)
                            return BatchEnd.LookAgain(touchedPhone)
                        }
                        if (observation.repeatsEditorTap(action, turn.unconfirmedEditor)) {
                            throw TaskFailure.Phone("The editor didn't open. Stopped before tapping the same button again.")
                        }
                        if (turn.missedPoint?.repeats(action) == true) {
                            throw TaskFailure.Phone("The last taps didn't change the controls. Stopped before tapping there again.")
                        }
                        if (action.isTap) {
                            val conflict = observation.conflictingTap(action, currentHeard(turn))
                            if (conflict != null) {
                                recordStep(CompletedStep(action, outcome = conflict), turn.assignmentId)
                                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                            }
                        }
                        val risk = announcedRisk ?: RiskGate.riskOf(action, observation)
                        if (config.confirmationSeconds > 0 && risk != null) {
                            countDown(risk)
                        }
                        announcedRisk = null

                        val together = mutableListOf(action)
                        var trustAfter = trust.after(action, observation)
                        while (action.isTap && together.size < config.maxTapsTogether) {
                            drainReady()
                            if (pendingBuffered.isEmpty() && trustAfter == ScreenTrust.AS_OBSERVED && config.tapGatherPauseMs > 0) {
                                val arrived = withTimeoutOrNull(config.tapGatherPauseMs) { events.receiveCatching().getOrNull() }
                                if (arrived != null) pendingBuffered.addLast(arrived)
                                val askedNow = heardThen
                                if (askedNow != null && checkSpeech(askedNow, turn) == SpeechChange.REVISED) {
                                    return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                                }
                            }
                            val nextEv = pendingBuffered.firstOrNull() as? ModelEvent.ActionEmitted ?: break
                            val nextTap = nextEv.action
                            val ok = nextTap.isTap &&
                                trustAfter.permits(nextTap) &&
                                turn.metrics.actions + together.size < config.maxActions &&
                                observation.problemWith(nextTap) == null &&
                                turn.missedPoint?.repeats(nextTap) != true &&
                                !observation.repeatsEditorTap(nextTap, turn.unconfirmedEditor) &&
                                observation.conflictingTap(nextTap, currentHeard(turn)) == null &&
                                RiskGate.riskOf(nextTap, observation) == null &&
                                (heardThen == null || !needsRestOfSentence(nextTap, observation, heardThen!!))
                            if (!ok) break
                            pendingBuffered.removeFirst()
                            together.add(nextTap)
                            trustAfter = trustAfter.after(nextTap, observation)
                        }

                        if (action.isTap && clock.nowMs() - observation.capturedAtMs >= TAP_FRESHNESS_MS) {
                            val fresh = phone.observe(includeImage = false)
                            if ((openingPost && PostComposer.button(fresh) == null) ||
                                together.any { !fresh.stillShows(it, observation) }
                            ) {
                                recordStep(CompletedStep(action, outcome = "not tapped: target changed; choose from the new screen"), turn.assignmentId)
                                return BatchEnd.LookAgain(touchedPhone)
                            }
                            val askedNow = heardThen
                            if (askedNow != null && checkSpeech(askedNow, turn) == SpeechChange.REVISED) {
                                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
                            }
                        }

                        emit(AgentStatus(AgentPhase.ACTING, action.statusLabel(), currentHeard(turn)))
                        performActions(together, observation, turn)
                        expectsEditor = together.lastOrNull()?.let { observation.targetOf(it)?.editorKind } != null
                        if (trustAfter != ScreenTrust.AS_OBSERVED) turn.unconfirmedEditor = null
                        touchedPhone = true
                        trust = trustAfter
                    }
                }
            }
        } catch (e: CancellationException) {
            if (modelSwapRequested && !turn.isDone) {
                modelSwapRequested = false
                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
            }
            throw e
        } catch (e: Throwable) {
            if (turn.isDone) return BatchEnd.Done
            if (e is TaskFailure) throw e
            val asked = heardThen ?: throw TaskFailure.Model(TaskFailure.describe(e))
            speechAfter(asked, turn)
            return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
        }

        if (turn.isDone) return BatchEnd.Done
        val asked = heardThen
        if (asked != null) {
            if (checkSpeech(asked, turn) != SpeechChange.UNCHANGED) {
                return if (touchedPhone) BatchEnd.LookAgain(true) else BatchEnd.AskAgain
            }
            if (!touchedPhone) {
                speechAfter(asked, turn)
                return BatchEnd.AskAgain
            }
            if (lastTouchDrewItsScreen) mutex.withLock { unsettledSinceMs = null } else settle()
            speechAfter(asked, turn)
            return BatchEnd.LookAgain(false)
        }
        if (!sawAction) throw TaskFailure.Model("The model returned no actions")
        return BatchEnd.LookAgain(touchedPhone)
    }

    private suspend fun performActions(actions: List<Action>, observation: Observation, turn: Turn) {
        fun targetLabel(a: Action): String = observation.targetOf(a)?.label.orEmpty()
        try {
            if (actions.size == 1) {
                phone.perform(actions[0], observation)
            } else {
                phone.performTaps(actions, observation)
            }
        } catch (e: CancellationException) {
            mutex.withLock { unsettledSinceMs = clock.nowMs() }
            for (a in actions) {
                recordStep(CompletedStep(a, targetLabel(a), "interrupted; it may not have happened"), turn.assignmentId)
            }
            throw e
        } catch (e: Throwable) {
            val failure = TaskFailure.Phone(TaskFailure.describe(e))
            for (a in actions) {
                recordStep(CompletedStep(a, targetLabel(a), "failed: ${failure.detail}"), turn.assignmentId)
            }
            throw failure
        }
        mutex.withLock {
            unsettledSinceMs = clock.nowMs()
            lastTouchDrewItsScreen = actions.size == 1 && (actions[0] is Action.Open || actions[0] is Action.SystemIntent)
        }
        for (a in actions) {
            recordStep(CompletedStep(a, targetLabel(a), "ok"), turn.assignmentId)
        }
        turn.metrics.actions += actions.size
        if (turn.firstPerformedAtMs == null) turn.firstPerformedAtMs = clock.nowMs()
        if (actions.size == 1) {
            turn.lastPerformedAction = actions[0]
            turn.lastPerformedTarget = observation.targetOf(actions[0])
            turn.lastObservation = observation
        } else {
            turn.lastPerformedAction = null
        }
    }

    private fun noteTapResult(before: Observation, after: Observation, turn: Turn) {
        val last = turn.lastPerformedAction ?: return
        if (!before.sameControlsAs(after)) {
            turn.missedPoint = null
            turn.unconfirmedEditor = null
            return
        }
        if (last is Action.TapPoint && !before.keyboardVisible && before.elements.none { it.isKey }) {
            turn.missedPoint = MissedPoint(last.x, last.y, turn.missedPoint)
        }
        if (turn.lastPerformedTarget?.editorKind != null && !after.openedEditorSince(before)) {
            turn.unconfirmedEditor = turn.lastPerformedTarget
        }
    }

    private suspend fun countDown(what: String) {
        mutex.withLock { isCountingDown = true }
        try {
            for (sec in config.confirmationSeconds downTo 1) {
                emit(AgentStatus(AgentPhase.CONFIRMING, "Confirming", what, sec.toDouble()))
                clock.sleepMs(1000L)
            }
        } finally {
            mutex.withLock { isCountingDown = false }
        }
    }

    private enum class SpeechChange { UNCHANGED, SAID_MORE, REVISED, ENDED_AS_ASKED }

    private suspend fun sentenceHasEnded(turn: Turn): Boolean = mutex.withLock {
        val cur = assignment ?: throw CancellationException()
        if (cur.id != turn.assignmentId || activeTurnSerial != turn.serial) throw CancellationException()
        cur.isSpoken
    }

    private suspend fun checkSpeech(asked: String, turn: Turn): SpeechChange = mutex.withLock {
        val cur = assignment ?: throw CancellationException()
        if (cur.id != turn.assignmentId || activeTurnSerial != turn.serial) throw CancellationException()
        if (Transcript.sameWords(cur.spoken, asked)) {
            if (cur.isSpoken) SpeechChange.ENDED_AS_ASKED else SpeechChange.UNCHANGED
        } else if (Transcript.extends(cur.spoken, asked)) {
            SpeechChange.SAID_MORE
        } else {
            SpeechChange.REVISED
        }
    }

    private suspend fun speechAfter(asked: String, turn: Turn): SpeechChange {
        while (true) {
            val s = checkSpeech(asked, turn)
            if (s != SpeechChange.UNCHANGED) return s
            nextSpeech()
        }
    }

    private suspend fun nextSpeech() {
        val waiter = CompletableDeferred<Unit>()
        val seen = mutex.withLock {
            val s = speechCount
            speechWaiters.add(waiter)
            s
        }
        if (mutex.withLock { speechCount != seen }) {
            waiter.complete(Unit)
        }
        waiter.await()
    }

    private fun speechMovedLocked() {
        speechCount += 1
        val toWake = speechWaiters.toList()
        speechWaiters.clear()
        toWake.forEach { it.complete(Unit) }
    }

    private fun needsRestOfSentence(action: Action, obs: Observation, heard: String): Boolean {
        return when (action) {
            is Action.Done, is Action.Say, is Action.Confirm, is Action.Type, Action.Enter -> true
            is Action.Wait, is Action.Swipe, Action.Home, Action.Back -> false
            is Action.Open -> Transcript.endsInside(heard, action.app)
            is Action.SystemIntent -> true
            is Action.Tap, is Action.TapPoint -> {
                if (PostComposer.isX(obs)) return true
                if (action is Action.TapPoint && !obs.isOnKeypad(action.x, action.y)) return true
                if (RiskGate.riskOf(action, obs) != null) return true
                val target = obs.targetOf(action) ?: return false
                Transcript.endsInside(heard, target.label)
            }
        }
    }

    private suspend fun noteSentenceEnd(turn: Turn) = mutex.withLock {
        val cur = assignment ?: return@withLock
        if (turn.spokenAtMs == null && cur.id == turn.assignmentId && cur.isSpoken) {
            turn.spokenAtMs = cur.spokenAtMs
        }
    }

    private suspend fun currentHeard(turn: Turn): String = mutex.withLock {
        val cur = assignment
        if (cur != null && cur.id == turn.assignmentId && activeTurnSerial == turn.serial) cur.spoken else turn.heard
    }

    private suspend fun recordStep(step: CompletedStep, assignmentId: Int) = mutex.withLock {
        val cur = assignment
        if (cur != null && cur.id == assignmentId) cur.history.add(step)
    }

    private class Assignment(
        val id: Int,
        var earlier: String = "",
        var spoken: String,
        var isSpoken: Boolean,
        var spokenAtMs: Long? = null,
        var endedAtMs: Long? = null,
        val history: MutableList<CompletedStep> = mutableListOf(),
    ) {
        val instruction: String get() = if (earlier.isEmpty()) spoken else "$earlier\n$spoken"
        fun acceptsCorrection(nowMs: Long, windowMs: Long): Boolean =
            endedAtMs == null || (nowMs - endedAtMs!! <= windowMs)
    }

    private class Turn(
        val serial: Int,
        val assignmentId: Int,
        val heard: String,
        val startedAtMs: Long,
        var spokenAtMs: Long?,
        val metrics: TaskMetrics,
        var isDone: Boolean = false,
        var answer: String? = null,
        var firstEmittedAtMs: Long? = null,
        var firstPerformedAtMs: Long? = null,
        var missedPoint: MissedPoint? = null,
        var unconfirmedEditor: ScreenElement? = null,
        var lastPerformedAction: Action? = null,
        var lastPerformedTarget: ScreenElement? = null,
        var lastObservation: Observation? = null,
    )

    private data class Glance(val startedAtMs: Long, val job: Job)

    companion object {
        private const val UNSETTLED_WINDOW_MS = 1500L
        private const val TAP_FRESHNESS_MS = 2000L
    }
}
