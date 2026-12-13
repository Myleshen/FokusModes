package dev.myleshen.fokus

data class FocusSession(
    val startedAt: Long,
    val endsAt: Long,
    val durationMinutes: Int,
    val totalMs: Long = 0L,
    val paused: Boolean = false,
    val remainingMs: Long = 0L,
)
