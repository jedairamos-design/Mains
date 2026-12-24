package com.pixeltide

/** Notifications that have not been seen yet. Kept in memory only: when, and which colour. Any thread. */
object Waiting {
    private class Item(val colour: Int, val at: Long)
    private val items = HashMap<String, Item>()
    private var seen = 0L

    @Synchronized fun post(key: String, colour: Int, at: Long, quiet: Boolean = false) {
        // A silent refresh of the same notification keeps its first time.
        items[key] = Item(colour, if (quiet) items[key]?.at ?: at else at)
    }

    @Synchronized fun remove(key: String) { items.remove(key) }
    @Synchronized fun clear() = items.clear()

    /** The person has tapped the liquid. */
    @Synchronized fun markSeen(now: Long) { seen = now }

    /** Colour of the newest unseen one that was there when the screen woke, or came just after. */
    @Synchronized fun colour(woke: Long): Int? =
        items.values.filter { it.at > seen && it.at <= woke + GRACE }.maxByOrNull { it.at }?.colour

    /** A notification can itself light the screen, and then arrives a moment after the wake. */
    const val GRACE = 5_000L
}
