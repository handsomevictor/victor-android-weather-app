package io.github.handsomevictor.weather.ui.settings

import androidx.annotation.RawRes
import io.github.handsomevictor.weather.R

/** The licences of the libraries. The first two ask for a copy of their [text] in the app, for the last one a link is enough. */
enum class Licence(val title: String, @param:RawRes val text: Int?, val url: String) {
    Apache("Apache License 2.0", R.raw.licence_apache, "https://www.apache.org/licenses/LICENSE-2.0"),
    Bsd("BSD 3-Clause License", R.raw.licence_protobuf, "https://github.com/protocolbuffers/protobuf/blob/main/LICENSE"),
    Mozilla("Mozilla Public License 2.0", null, "https://www.mozilla.org/MPL/2.0/"),
}

/**
 * Code of others in the app.
 *
 * @param modules the beginnings of the names that its parts have in the build. LibrariesTest compares them with the
 *     release build, so that no library can be forgotten.
 */
class Library(val name: String, val url: String, val licence: Licence, vararg val modules: String)

val LIBRARIES = listOf(
    Library("AndroidX", "https://developer.android.com/jetpack/androidx", Licence.Apache, "androidx."),
    Library("Kotlin", "https://kotlinlang.org/", Licence.Apache, "org.jetbrains.kotlin:", "org.jetbrains:annotations"),
    Library(
        "kotlinx.coroutines", "https://github.com/Kotlin/kotlinx.coroutines", Licence.Apache, "org.jetbrains.kotlinx:kotlinx-coroutines-",
    ),
    Library(
        "kotlinx.serialization", "https://github.com/Kotlin/kotlinx.serialization", Licence.Apache,
        "org.jetbrains.kotlinx:kotlinx-serialization-",
    ),
    Library("kotlinx.atomicfu", "https://github.com/Kotlin/kotlinx-atomicfu", Licence.Apache, "org.jetbrains.kotlinx:atomicfu"),
    Library("Dagger, Hilt", "https://dagger.dev/", Licence.Apache, "com.google.dagger:"),
    Library("OkHttp", "https://github.com/lysine-dev/okhttp", Licence.Apache, "com.squareup.okhttp3:"),
    Library("Okio", "https://github.com/lysine-dev/okio", Licence.Apache, "com.squareup.okio:"),
    Library("Guava", "https://github.com/google/guava", Licence.Apache, "com.google.guava:"),
    Library("JSpecify", "https://jspecify.dev/", Licence.Apache, "org.jspecify:"),
    Library("JSR 305", "https://github.com/findbugsproject/findbugs", Licence.Apache, "com.google.code.findbugs:jsr305"),
    Library("Jakarta Dependency Injection", "https://github.com/jakartaee/inject", Licence.Apache, "jakarta.inject:"),
    Library("javax.inject", "https://github.com/javax-inject/javax-inject", Licence.Apache, "javax.inject:"),
    Library("Protocol Buffers", "https://protobuf.dev/", Licence.Bsd, "androidx.datastore:datastore-preferences-external-protobuf"),
    // A list of the internet domains, inside of OkHttp.
    Library("Public Suffix List", "https://publicsuffix.org/list/", Licence.Mozilla),
)
