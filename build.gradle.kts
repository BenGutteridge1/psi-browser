plugins {
    id("com.android.application") version "9.5.3" apply false
    // Pins the Kotlin compiler used by AGP's built-in Kotlin support (GeckoView 161 ships kotlin-stdlib 2.4).
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
