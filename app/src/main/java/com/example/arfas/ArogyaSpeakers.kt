package com.example.arfas

/**
 * 24 Nov 2026 (project owner: "voice does not stop when moved away from the screen"). Every screen voice (demo
 * narrator, Ask SOP "Listen", read-aloud to the family) registers its stop here, so leaving the screen, opening a
 * page or the browser, or the app going to the background silences all of them at once.
 */
object ArogyaSpeakers {
    private val stops = LinkedHashMap<Any, () -> Unit>()
    @Synchronized fun register(owner: Any, stop: () -> Unit) { stops[owner] = stop }
    @Synchronized fun unregister(owner: Any) { stops.remove(owner) }
    fun stopAll() { val all = synchronized(this) { stops.values.toList() }; all.forEach { runCatching { it() } } }
}
