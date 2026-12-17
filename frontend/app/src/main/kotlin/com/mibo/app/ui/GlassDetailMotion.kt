package com.mibo.app.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Predictive-back cancel recovery for pushed pages. The gesture drives the entry's
 * progress directly (progress is the page's slide position: 1 settled, 0 fully
 * out to the right), so cancelling is just the house spring taking the page home
 * from wherever the finger left it, fed the finger's release velocity so there
 * is no catch at the seam. The same spring runs the entrance and the committed
 * exit (see RouteSlideSpring in Nav.kt): one physical motion, three readings.
 *
 * Cancel restores only. This job belongs to the remembered UI scope, not
 * NonCancellable. A new gesture increments the generation before cancelAndJoin,
 * so the old finally cannot clear the new gesture. LAZY lets us store the Job
 * before its finally can execute.
 */
internal fun CoroutineScope.restoreRoutePreview(entry: NavEntry, token: Int, velocity: Float): Job {
    val job = launch(start = CoroutineStart.LAZY) {
        try {
            if (entry.previewGeneration != token || entry.exiting) return@launch
            entry.progress.animateTo(1f, RouteSlideSpring, initialVelocity = velocity)
        } finally {
            if (entry.previewGeneration == token) {
                entry.previewReturnJob = null
                if (!entry.exiting) {
                    entry.previewing = false
                }
            }
        }
    }
    entry.previewReturnJob = job
    job.start()
    return job
}
