package io.github.handsomevictor.weather.data.repo

import io.github.handsomevictor.weather.nextRequest
import kotlinx.coroutines.flow.first
import mockwebserver3.MockResponse
import mockwebserver3.SocketEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.Instant
import java.util.Base64

/** What happens with the optional key: how it is cleaned, how it is tried, and when the app stops sending it. */
@RunWith(RobolectricTestRunner::class)
class MeteoFranceKeyTest : RepositoryTestBase() {
    private val check by lazy { MeteoFranceKeyCheck(http, server.url("/"), access) }

    private fun answer(response: MockResponse) {
        answers["/DPVigilance/v1/cartevigilance/encours"] = response
    }

    private fun answer(status: Int) = answer(MockResponse(code = status))

    @Test
    fun `every answer of the source has its own meaning`() = test {
        val meanings = mapOf(
            200 to KeyAnswer.Accepted, 401 to KeyAnswer.Invalid, 403 to KeyAnswer.NotSubscribed,
            404 to KeyAnswer.SourceError, 500 to KeyAnswer.SourceError,
        )
        for ((status, meaning) in meanings) {
            answer(status)
            assertEquals("$status", meaning, check.ask(MeteoFranceApi.Vigilance, "k"))
        }
        // Every test really asks, exactly once, also when the last one was a moment ago.
        assertEquals(meanings.size, server.requestCount)
        assertEquals("k", server.nextRequest().headers["apikey"])
    }

    @Test
    fun `no connection and too many requests are not the fault of the key`() = test {
        answer(MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build())
        assertEquals(KeyAnswer.Unreachable, check.ask(MeteoFranceApi.Vigilance, "k"))
        setNetwork(isThere = false)
        assertEquals(KeyAnswer.NoConnection, check.ask(MeteoFranceApi.Vigilance, "k"))
        setNetwork(isThere = true)
        answer(429)
        assertEquals(KeyAnswer.Paused, check.ask(MeteoFranceApi.Vigilance, "k"))
        // The source has asked for a pause, so the app does not ask again now.
        answer(200)
        assertEquals(KeyAnswer.Paused, check.ask(MeteoFranceApi.Vigilance, "k"))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `both parts are tried with the address that the app really uses`() = test {
        // Without an answer for the first one, the server says 404.
        assertEquals(listOf(KeyAnswer.SourceError, KeyAnswer.Accepted), MeteoFranceApi.entries.map { check.ask(it, "k") })
        val paths = List(2) { server.nextRequest().url.encodedPath }
        assertEquals(listOf("/DPVigilance/v1/cartevigilance/encours", "/DPObs/v2/station/infrahoraire-6m"), paths)
    }

    @Test
    fun `the app remembers a refusal, and forgets it when the key works`() = test {
        check.remember(mapOf(MeteoFranceApi.Vigilance to KeyAnswer.Accepted, MeteoFranceApi.Observations to KeyAnswer.NotSubscribed))
        assertEquals(mapOf(MeteoFranceApi.Observations to KeyRefusal.NotSubscribed), access.refusals.first())
        // No connection says nothing about the key.
        check.remember(mapOf(MeteoFranceApi.Vigilance to KeyAnswer.Invalid, MeteoFranceApi.Observations to KeyAnswer.NoConnection))
        assertEquals(
            mapOf(MeteoFranceApi.Vigilance to KeyRefusal.Invalid, MeteoFranceApi.Observations to KeyRefusal.NotSubscribed),
            access.refusals.first(),
        )
        check.remember(MeteoFranceApi.entries.associateWith { KeyAnswer.Accepted })
        assertEquals(emptyMap<MeteoFranceApi, KeyRefusal>(), access.refusals.first())
    }

    @Test
    fun `a refused key is not sent again until the user changes it`() = test {
        key = "k"
        for (status in listOf(401, 403)) {
            val before = server.requestCount
            answers["/DPObs/v2/liste-stations"] = MockResponse(code = status)
            assertTrue(observations.refresh(eiffelTower) is RefreshResult.Failed)
            repeat(3) {
                clock.time += Duration.ofHours(2)
                assertEquals(RefreshResult.StillFresh, observations.refresh(eiffelTower))
            }
            assertEquals("$status", before + 1, server.requestCount)
            access.reset()
        }
    }

    @Test
    fun `a late refusal does not count against the key that the user has saved in the meantime`() = test {
        key = "k"
        special = {
            key = "n"
            MockResponse(code = 401)
        }
        assertTrue(observations.refresh(eiffelTower) is RefreshResult.Failed)
        assertEquals(emptyMap<MeteoFranceApi, KeyRefusal>(), access.refusals.first())
    }

    @Test
    fun `an error of the source is no reason to give up the key`() = test {
        key = "k"
        answers["/DPObs/v2/liste-stations"] = MockResponse(code = 404)
        repeat(2) { assertTrue(observations.refresh(eiffelTower) is RefreshResult.Failed) }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a pasted key is cleaned`() {
        for (pasted in listOf("a.b", " a.b\n", "a.\n b", "\"a.b\"", "apikey: a.b", "ApiKey:a.b", "\u200Ba.b\uFEFF")) {
            assertEquals(pasted, "a.b", cleanKey(pasted))
        }
        for (pasted in listOf("", " \n", "\"\"", "apikey:", "clé", "密钥")) assertNull(pasted, cleanKey(pasted))
    }

    @Test
    fun `the key says itself when it ends`() {
        fun key(content: String) = "a." + Base64.getUrlEncoder().withoutPadding().encodeToString(content.toByteArray()) + ".c"
        assertEquals(Instant.parse("2027-01-15T08:00:00Z"), keyExpiry(key("""{"exp":1800000000}""")))
        val withoutTime = listOf("{}", "[]", """{"exp":"soon"}""", """{"exp":{}}""", """{"exp":9e99}""").map(::key)
        for (other in withoutTime + listOf("k", "a.b.c", "a..c")) {
            assertNull(other, keyExpiry(other))
        }
    }
}
