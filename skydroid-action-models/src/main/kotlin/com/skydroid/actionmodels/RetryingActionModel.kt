package com.skydroid.actionmodels

import com.skydroid.protocol.ActionModel
import com.skydroid.protocol.ModelEvent
import com.skydroid.protocol.ModelRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Retries [model] on [ActionModelError.BadReply] when no action has been emitted yet.
 */
class RetryingActionModel(
    val model: ActionModel,
    private val retries: Int = 1,
) : ActionModel {
    override val name: String get() = model.name

    override fun actions(request: ModelRequest): Flow<ModelEvent> = flow {
        var attempt = 0
        while (true) {
            var emittedAction = false
            try {
                model.actions(request).collect { event ->
                    if (event is ModelEvent.ActionEmitted) emittedAction = true
                    emit(event)
                }
                currentCoroutineContext().ensureActive()
                return@flow
            } catch (e: CancellationException) {
                throw e
            } catch (e: ActionModelError.BadReply) {
                if (emittedAction || attempt >= retries) throw e
                attempt += 1
            }
        }
    }
}
