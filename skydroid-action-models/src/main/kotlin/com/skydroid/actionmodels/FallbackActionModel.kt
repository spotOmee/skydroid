package com.skydroid.actionmodels

import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Answers with [primary], or falls back to [secondary] if [primary] fails before emitting
 * any action. Rate limits activate a cooldown window until Retry-After or [rateLimitWindowMs].
 */
class FallbackActionModel(
    val primary: ActionModel,
    val secondary: ActionModel,
    private val rateLimitWindowMs: Long = 60_000L,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : ActionModel {

    override val name: String get() = "${primary.name} or ${secondary.name}"

    private val mutex = Mutex()
    private var rateLimitedUntilMs: Long = 0L

    override fun actions(request: ModelRequest): Flow<ModelEvent> = flow {
        val skipPrimary = mutex.withLock { nowMs() < rateLimitedUntilMs }
        if (skipPrimary) {
            secondary.actions(request).collect { emit(it) }
            return@flow
        }
        var emittedAction = false
        try {
            primary.actions(request).collect { event ->
                if (event is ModelEvent.ActionEmitted) emittedAction = true
                emit(event)
            }
            currentCoroutineContext().ensureActive()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (emittedAction) throw e
            if (e is ActionModelError.RateLimited) {
                val windowMs = e.retryAfterSeconds?.let { (it * 1000.0).toLong() } ?: rateLimitWindowMs
                mutex.withLock {
                    val until = nowMs() + windowMs.coerceAtLeast(0L)
                    if (until > rateLimitedUntilMs) rateLimitedUntilMs = until
                }
            }
            secondary.actions(request).collect { emit(it) }
        }
    }
}
