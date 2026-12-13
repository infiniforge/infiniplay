package com.infiniplay

import org.junit.Assert.*
import org.junit.Test
import java.io.InterruptedIOException

class WorkCancellationTest {
    @Test fun queuedCancellationStillRunsCleanupAndDoesNotInterruptNextJob() {
        val task=WorkCancellation();assertTrue(task.request());var closed=false
        assertThrows(InterruptedIOException::class.java) {
            task.run {try {task.check()} finally {closed=true}}
        }
        assertTrue(closed);assertFalse(Thread.currentThread().isInterrupted)
    }
    @Test fun activeCancellationInterruptsWorkAndFinalCommitCannotBeCanceled() {
        val task=WorkCancellation()
        task.run {assertTrue(task.request());assertThrows(InterruptedIOException::class.java) {task.check()}}
        assertFalse(Thread.currentThread().isInterrupted)
        val completed=WorkCancellation()
        completed.run {completed.commit {assertFalse(completed.request());completed.check()}}
        assertFalse(completed.cancelled)
    }
}
