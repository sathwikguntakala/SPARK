package com.spark.core.metric

/**
 * A reading that is either real, with the source it came from, or explicitly unavailable.
 * There is no default value on purpose: a missing reading must never look like zero.
 */
sealed interface Metric<out T> {
    data class Available<T>(val value: T, val source: String) : Metric<T>
    data class Unavailable(val reason: String) : Metric<Nothing>

    fun valueOrNull(): T? = (this as? Available)?.value
    fun reasonOrNull(): String? = (this as? Unavailable)?.reason
}

inline fun <T, R> Metric<T>.map(block: (T) -> R): Metric<R> = when (this) {
    is Metric.Available -> Metric.Available(block(value), source)
    is Metric.Unavailable -> this
}

fun <T : Any> metricOf(value: T?, source: String, reason: String): Metric<T> =
    if (value != null) Metric.Available(value, source) else Metric.Unavailable(reason)

/** Fixed-size window of recent samples, used for the live traces. */
class RingSeries(private val capacity: Int) {
    private val items = ArrayDeque<Float>(capacity)
    fun add(v: Float): List<Float> {
        if (items.size == capacity) items.removeFirst()
        items.addLast(v)
        return items.toList()
    }
}
