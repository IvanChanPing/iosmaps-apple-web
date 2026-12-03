plugins {
    id("com.android.application") version "9.2.0" apply false
    // Pins the Kotlin compiler AGP 9's built-in Kotlin uses (same 2.4.0 as the iOSMapsREA app); needed since the live
    // Flyover code (LiveFlyover.kt + com.iosmaps.rea.flyover) is Kotlin (Claude 5zer 2026-12-02). Not applied.
    id("org.jetbrains.kotlin.android") version "2.4.0" apply false
}
