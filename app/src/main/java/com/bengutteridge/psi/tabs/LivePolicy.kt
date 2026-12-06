package com.bengutteridge.psi.tabs

/**
 * Which tabs stay live (a running GeckoSession) and which are unloaded to saved state.
 * Only the visible tab and the most recently used few stay live, so hundreds of tabs
 * cost about the same as a handful. A tab playing media is never unloaded.
 */
object LivePolicy {
    data class Live(val id: String, val lastActive: Long, val visible: Boolean, val playing: Boolean)

    /** How many sessions to keep, from the app's memory class in MB. */
    /** Pages live in Gecko's own processes, so the phone's total memory is the better guide than the app's heap
     *  allowance: phones with lots of memory keep more tabs loaded, so going back to one doesn't reload it. */
    fun limitForRam(totalBytes: Long): Int {
        val gb = totalBytes / (1L shl 30)
        return when { gb >= 10 -> 8; gb >= 7 -> 6; gb >= 5 -> 5; else -> 0 }
    }

    fun limitFor(memoryClassMb: Int): Int = when {
        memoryClassMb >= 512 -> 5
        memoryClassMb >= 256 -> 4
        else -> 3
    }

    /** Ids to unload, oldest first, so that at most [limit] remain. Pinned (visible/playing) tabs stay. */
    fun toEvict(live: List<Live>, limit: Int): List<String> {
        val excess = live.size - limit
        if (excess <= 0) return emptyList()
        return live.filter { !it.visible && !it.playing }
            .sortedBy { it.lastActive }
            .take(excess)
            .map { it.id }
    }
}
