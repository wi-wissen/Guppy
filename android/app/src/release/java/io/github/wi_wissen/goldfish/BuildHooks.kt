package io.github.wi_wissen.goldfish

/** Only the debug build does something here, for the emulator test. */
object BuildHooks {
    fun onUsbLocked(@Suppress("UNUSED_PARAMETER") graph: AppGraph) = Unit
}
