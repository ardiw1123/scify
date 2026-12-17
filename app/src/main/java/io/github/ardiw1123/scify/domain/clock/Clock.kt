package io.github.ardiw1123.scify.domain.clock

interface Clock {
    fun nowEpochMs(): Long
}

class SystemClock : Clock {
    override fun nowEpochMs(): Long = System.currentTimeMillis()
}
