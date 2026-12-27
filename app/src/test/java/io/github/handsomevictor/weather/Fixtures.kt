package io.github.handsomevictor.weather

import kotlinx.serialization.json.Json
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import java.util.concurrent.TimeUnit

fun fixture(path: String): String =
    checkNotNull(object {}.javaClass.getResource("/fixtures/$path")) { "No fixture $path" }.readText()

val testJson = Json { ignoreUnknownKeys = true }

/** The next request that the app has sent. Without a limit, a test would wait for ever for a request that never comes. */
fun MockWebServer.nextRequest(): RecordedRequest = checkNotNull(takeRequest(10, TimeUnit.SECONDS)) { "The app sent no further request" }
