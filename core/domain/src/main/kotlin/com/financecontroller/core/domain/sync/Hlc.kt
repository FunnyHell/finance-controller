package com.financecontroller.core.domain.sync

/**
 * Hybrid Logical Clock timestamp. The encoded form is fixed-width, so comparing encoded strings
 * lexicographically gives the same total order as comparing (physical, counter, node).
 */
data class Hlc(val physicalMillis: Long, val counter: Int, val nodeId: String) : Comparable<Hlc> {

    override fun compareTo(other: Hlc): Int {
        if (physicalMillis != other.physicalMillis) return physicalMillis.compareTo(other.physicalMillis)
        if (counter != other.counter) return counter.compareTo(other.counter)
        return nodeId.compareTo(other.nodeId)
    }

    fun encode(): String =
        physicalMillis.toString().padStart(15, '0') + "-" + counter.toString(16).padStart(4, '0') + "-" + nodeId

    companion object {
        const val MAX_COUNTER = 0xFFFF
        const val ZERO = "000000000000000-0000-seed"

        fun parse(encoded: String): Hlc? {
            val first = encoded.indexOf('-')
            val second = encoded.indexOf('-', first + 1)
            if (first <= 0 || second <= first) return null
            val physical = encoded.substring(0, first).toLongOrNull() ?: return null
            val counter = encoded.substring(first + 1, second).toIntOrNull(16) ?: return null
            return Hlc(physical, counter, encoded.substring(second + 1))
        }
    }
}

/**
 * Hybrid Logical Clock generator. Timestamps are monotonic on this node even if the wall clock
 * jumps backwards, and always sort after any remote timestamp this node has seen.
 */
class HybridLogicalClock(
    private val nodeId: String,
    private val wallClock: () -> Long,
    initial: Hlc? = null,
) {
    private var lastPhysical: Long = initial?.physicalMillis ?: 0
    private var lastCounter: Int = initial?.counter ?: 0

    /** Timestamp for a local write. */
    @Synchronized
    fun tick(): Hlc {
        val wall = wallClock()
        if (wall > lastPhysical) {
            lastPhysical = wall
            lastCounter = 0
        } else {
            bump()
        }
        return Hlc(lastPhysical, lastCounter, nodeId)
    }

    /** Merges a timestamp received from a peer and returns the local clock value after the merge. */
    @Synchronized
    fun receive(remote: Hlc): Hlc {
        val wall = wallClock()
        val maxPhysical = maxOf(wall, lastPhysical, remote.physicalMillis)
        when {
            maxPhysical == lastPhysical && maxPhysical == remote.physicalMillis -> {
                lastCounter = maxOf(lastCounter, remote.counter)
                bump()
            }
            maxPhysical == lastPhysical -> bump()
            maxPhysical == remote.physicalMillis -> {
                lastPhysical = maxPhysical
                lastCounter = remote.counter
                bump()
            }
            else -> {
                lastPhysical = maxPhysical
                lastCounter = 0
            }
        }
        return Hlc(lastPhysical, lastCounter, nodeId)
    }

    @Synchronized
    fun current(): Hlc = Hlc(lastPhysical, lastCounter, nodeId)

    private fun bump() {
        if (lastCounter >= Hlc.MAX_COUNTER) {
            lastPhysical += 1
            lastCounter = 0
        } else {
            lastCounter += 1
        }
    }
}
