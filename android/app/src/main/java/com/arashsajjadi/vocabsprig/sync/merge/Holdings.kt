package com.arashsajjadi.vocabsprig.sync.merge

import com.arashsajjadi.vocabsprig.sync.format.WireRanges

/**
 * Which sequence numbers of each origin a device holds, as sorted, disjoint ranges. Holding number 8 says
 * nothing about number 7, so a missing event is always asked for again.
 */
class Holdings private constructor(private val ranges: Map<String, List<LongRange>>) {
    val origins: Set<String> get() = ranges.keys

    fun rangesOf(originId: String): List<LongRange> = ranges[originId].orEmpty()

    fun contains(originId: String, seq: Long): Boolean = rangesOf(originId).any { seq in it }

    /** The highest number with nothing missing below it. */
    fun contiguous(originId: String): Long =
        rangesOf(originId).firstOrNull()?.takeIf { it.first == 1L }?.last ?: 0

    fun isEmpty(): Boolean = ranges.isEmpty()

    fun count(): Long = ranges.values.sumOf { list -> list.sumOf { it.last - it.first + 1 } }

    /** Numbers missing below the highest one held, per origin. */
    fun gaps(): Holdings = Holdings(
        ranges.mapValues { (_, list) ->
            var next = 1L
            buildList {
                for (range in list) {
                    if (range.first > next) add(next..range.first - 1)
                    next = range.last + 1
                }
            }
        }.filterValues { it.isNotEmpty() },
    )

    /** What this holds that [other] does not. */
    operator fun minus(other: Holdings): Holdings = Holdings(
        ranges.mapValues { (origin, list) -> subtract(list, other.rangesOf(origin)) }.filterValues { it.isNotEmpty() },
    )

    operator fun plus(other: Holdings): Holdings = Holdings(
        (origins + other.origins).associateWith { merged(rangesOf(it) + other.rangesOf(it)) },
    )

    fun covers(other: Holdings): Boolean = (other - this).isEmpty()

    fun toWire(): WireRanges = ranges.toSortedMap().mapValues { (_, list) -> list.map { listOf(it.first, it.last) } }

    override fun equals(other: Any?): Boolean = other is Holdings && ranges == other.ranges

    override fun hashCode(): Int = ranges.hashCode()

    override fun toString(): String = "Holdings($ranges)"

    companion object {
        val EMPTY = Holdings(emptyMap())
        private const val MAX_RANGES = 100_000

        fun of(positions: Iterable<Pair<String, Long>>): Holdings = Holdings(
            positions.groupBy({ it.first }, { it.second }).mapValues { (_, seqs) -> merged(seqs.map { it..it }) },
        )

        /** Ranges from another device; anything malformed or absurdly fragmented is refused. */
        fun fromWire(wire: WireRanges): Holdings {
            require(wire.values.sumOf { it.size } <= MAX_RANGES) { "Too many ranges" }
            return Holdings(
                wire.mapValues { (_, list) ->
                    merged(
                        list.map { pair ->
                            require(pair.size == 2 && pair[0] >= 1 && pair[1] >= pair[0] && pair[1] < Long.MAX_VALUE) {
                                "Bad range"
                            }
                            pair[0]..pair[1]
                        },
                    )
                }.filterValues { it.isNotEmpty() },
            )
        }

        private fun merged(input: List<LongRange>): List<LongRange> {
            val result = mutableListOf<LongRange>()
            for (range in input.sortedBy { it.first }) {
                val last = result.lastOrNull()
                if (last != null && range.first <= last.last + 1) {
                    result[result.lastIndex] = last.first..maxOf(last.last, range.last)
                } else {
                    result += range
                }
            }
            return result
        }

        private fun subtract(from: List<LongRange>, remove: List<LongRange>): List<LongRange> = buildList {
            for (range in from) {
                var start = range.first
                for (hole in remove) {
                    if (hole.last < start || hole.first > range.last) continue
                    if (hole.first > start) add(start..hole.first - 1)
                    start = hole.last + 1
                    if (start > range.last) break
                }
                if (start <= range.last) add(start..range.last)
            }
        }
    }
}
