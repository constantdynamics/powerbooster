package nl.constantdynamics.powerbooster

import java.time.LocalDateTime

/** The app's clock. Tests set a fixed time; everything else reads the system clock through it. */
object AppClock {
    @Volatile var source: () -> LocalDateTime = { LocalDateTime.now() }
    fun now(): LocalDateTime = source()
}
