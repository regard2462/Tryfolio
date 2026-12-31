package app.tryfolio.ios

import kotlinx.atomicfu.locks.reentrantLock
import kotlinx.atomicfu.locks.withLock
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSDate
import platform.Foundation.NSProcessInfo
import platform.Foundation.timeIntervalSince1970

// Small building blocks that the substitute classes for java.* and the generated Jvm.kt files need on iOS.

/** Now in milliseconds since 1970. */
fun nowMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()

/** Monotonic clock in nanoseconds (for time measurements, like System.nanoTime). */
fun uptimeNanos(): Long = (NSProcessInfo.processInfo.systemUptime * 1_000_000_000.0).toLong()

/** Dispatchers.IO from kotlinx.coroutines; on Kotlin/Native reachable only via the import. */
val ioDispatcher: CoroutineDispatcher get() = Dispatchers.IO

/**
 * Lock for synchronized blocks of the shared code. On the JVM each block locks its own object; here there
 * is one common, reentrant lock. That is coarser, but cannot produce a new deadlock.
 */
object Sperre {
    @PublishedApi
    internal val sperre = reentrantLock()

    inline fun <R> mit(block: () -> R): R = sperre.withLock(block)
}
