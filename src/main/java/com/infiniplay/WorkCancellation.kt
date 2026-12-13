package com.infiniplay

import java.io.InterruptedIOException

/** Cooperative cancellation with a short, noncancelable final metadata commit. */
internal class WorkCancellation {
    private val lock=Any()
    private var thread:Thread?=null
    private var committing=false
    private var finished=false
    @Volatile var cancelled=false
        private set
    fun request():Boolean = synchronized(lock) {
        if(committing || finished || cancelled)false else {cancelled=true;thread?.interrupt();true}
    }
    fun check() {if(cancelled || Thread.currentThread().isInterrupted)throw InterruptedIOException("Favorite operation cancelled")}
    fun <T> run(action:()->T):T {
        synchronized(lock) {thread=Thread.currentThread();if(cancelled)thread!!.interrupt()}
        try {return action()} finally {synchronized(lock) {finished=true;thread=null;Thread.interrupted()}}
    }
    fun <T> commit(action:()->T):T {
        synchronized(lock) {check();committing=true}
        return action()
    }
}
