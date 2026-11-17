// Getestete Kombination: AGP 8.9 braucht Gradle >= 8.11.1 und JDK 17 (Wrapper: Gradle 8.14.3, läuft auch mit JDK 21/24); Kotlin 2.0 bringt den Compose-Compiler als Plugin mit.
plugins {
    id("com.android.application") version "8.9.1" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
}
