package io.github.handsomevictor.weather.guard

import java.io.FileDescriptor
import java.io.FileOutputStream
import org.junit.jupiter.api.extension.AfterEachCallback
import org.junit.jupiter.api.extension.ExtensionContext
import org.robolectric.internal.ClassTracker
import org.robolectric.internal.ShadowProvider

/** Robolectric calls every [ShadowProvider] after each test, before it takes the phone and its files away. This one has no shadows. */
class AfterEveryPhoneTest : ShadowProvider {
    override fun reset(classTracker: ClassTracker) = checkBackground()
    override fun getProvidedPackageNames(): Array<String> = emptyArray()
    override fun getShadows(): Collection<Map.Entry<String, String>> = emptyList()
}

/** The same for the tests without a phone. */
class AfterEveryPlainTest : AfterEachCallback {
    override fun afterEach(context: ExtensionContext) = checkBackground()
}

/** When the test itself has failed too, Gradle shows only that in its log. So this goes there directly. */
private fun checkBackground() = try {
    assertBackgroundIsQuiet()
} catch (failure: AssertionError) {
    writeToLog("\n${failure.message}\n")
    throw failure
}

/** Gradle keeps what goes to System.err for its report, and shows nothing of it in the log. */
internal fun writeToLog(text: String) = FileOutputStream(FileDescriptor.err).write(text.toByteArray())
