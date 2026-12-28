package com.pixeltide

import java.util.concurrent.CopyOnWriteArrayList

/** Notifications that have not been seen yet. Kept in memory only: when, and which colour. Any thread. */
object Waiting {
    private class Item(val colour: Int, val at: Long)
    private val items = HashMap<String, Item>()
    private var seen = 0L

    /** Told, on any thread, when something here changes. */
    private val watchers = CopyOnWriteArrayList<() -> Unit>()
    fun watch(w: () -> Unit) { watchers += w }
    fun unwatch(w: () -> Unit) { watchers -= w }
    private inline fun change(work: () -> Unit) { synchronized(this) { work() }; for (w in watchers) w() }

    fun post(key: String, colour: Int, at: Long, quiet: Boolean = false) = change {
        // A silent refresh of the same notification keeps its first time.
        items[key] = Item(colour, if (quiet) items[key]?.at ?: at else at)
    }

    fun remove(key: String) = change { items.remove(key) }
    fun clear() = change { items.clear() }

    /** The person has tapped the liquid. */
    fun markSeen(now: Long) = change { seen = now }

    /** Colour of the newest unseen one that was there when the screen woke, or came just after. */
    @Synchronized fun colour(woke: Long): Int? =
        items.values.filter { it.at > seen && it.at <= woke + GRACE }.maxByOrNull { it.at }?.colour

    /** A notification can itself light the screen, and then arrives a moment after the wake. */
    const val GRACE = 5_000L
}
