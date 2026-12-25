package app.hed.data

private const val DAY = 86_400_000L

/**
 * What of the trash may be erased now. [trash]: when each recording was moved there. [seen]: when each one was first found to be past its time.
 * A clock that jumps ahead makes everything look old, so being old once is not enough: it has to be found so again [grace] later.
 * Returns what to erase, and what to remember for the next time.
 */
internal fun expired(
    trash: Map<String, Long>,
    seen: Map<String, Long>,
    now: Long,
    keep: Long = Library.TRASH_DAYS * DAY,
    grace: Long = 3 * DAY,
): Pair<List<String>, Map<String, Long>> {
    // A sighting from the future, or from before the time was up (it was moved to the trash again since), counts for nothing.
    val next = trash.filterValues { it > 0 && now - it > keep }
        .mapValues { (id, at) -> seen[id]?.takeIf { it <= now && it > at + keep } ?: now }
    return next.filterValues { now - it >= grace }.keys.toList() to next
}
