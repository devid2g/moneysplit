// Tutti i plugin dichiarati qui (apply false) per caricarli nello stesso classloader:
// il plugin Kotlin deve vedere le classi del plugin Android.
plugins {
    id("com.android.application") version "9.2.1" apply false
    id("org.jetbrains.kotlin.jvm") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.10" apply false
}
