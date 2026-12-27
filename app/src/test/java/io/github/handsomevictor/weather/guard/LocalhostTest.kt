package io.github.handsomevictor.weather.guard

import java.net.InetAddress
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class LocalhostTest {
    /** Behind another address, a program that has nothing to do with the tests could get the requests. See app/build.gradle.kts. */
    @Test
    fun `localhost is only the address on which the test servers listen`() {
        assertEquals(listOf("127.0.0.1"), InetAddress.getAllByName("localhost").map { it.hostAddress })
    }
}
