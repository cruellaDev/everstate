package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.mockito.Mockito.*
import org.springframework.boot.availability.ApplicationAvailability
import org.springframework.boot.availability.LivenessState
import org.springframework.boot.availability.ReadinessState
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HealthTest {
    private val database = mock(HealthDatabaseProbe::class.java)
    private val availability = mock(ApplicationAvailability::class.java)

    @Test fun livenessDoesNotUseDatabaseOrReadiness() {
        `when`(availability.livenessState).thenReturn(LivenessState.CORRECT)
        val readiness = mock(HealthReadiness::class.java)
        val response = HealthApi(readiness, availability).live()
        assertEquals(200, response.statusCode.value())
        assertEquals(mapOf("status" to "UP"), response.body)
        verifyNoInteractions(database, readiness)
    }

    @Test fun initializationAndFailuresRemainSanitized() {
        HealthReadiness(database, availability).use { readiness ->
            assertFalse(readiness.ready())
            verifyNoInteractions(database)
            `when`(availability.readinessState).thenReturn(ReadinessState.ACCEPTING_TRAFFIC)
            `when`(database.check()).thenThrow(IllegalStateException("password=secret SELECT private"))
            val response = HealthApi(readiness, availability).ready()
            assertEquals(503, response.statusCode.value())
            assertEquals(mapOf("status" to "DOWN"), response.body)
            doReturn(true).`when`(database).check()
            var recovered = false
            for (attempt in 1..100) {
                if (readiness.ready()) { recovered = true; break }
                Thread.sleep(10)
            }
            assertTrue(recovered)
        }
    }

    @Test fun probeHasNoQueueAndSaturationDoesNotRunAnotherQuery() {
        `when`(availability.readinessState).thenReturn(ReadinessState.ACCEPTING_TRAFFIC)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        `when`(database.check()).thenAnswer {
            entered.countDown()
            release.await(5, TimeUnit.SECONDS)
            true
        }
        val callers = Executors.newSingleThreadExecutor()
        HealthReadiness(database, availability).use { readiness ->
            try {
                val pending = callers.submit<Boolean> { readiness.ready() }
                assertTrue(entered.await(2, TimeUnit.SECONDS))
                assertFalse(readiness.ready())
                verify(database, times(1)).check()
                release.countDown()
                assertTrue(pending.get(2, TimeUnit.SECONDS))
            } finally {
                release.countDown()
                callers.shutdownNow()
            }
        }
    }

    @Test fun stalledProbeHasBoundedCallerDeadline() {
        `when`(availability.readinessState).thenReturn(ReadinessState.ACCEPTING_TRAFFIC)
        `when`(database.check()).thenAnswer { Thread.sleep(10000); true }
        HealthReadiness(database, availability).use { readiness ->
            val started = System.nanoTime()
            assertFalse(readiness.ready())
            assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 4000)
        }
    }

    @Test fun databaseBoundsOverrideUrlOptionsWithoutChangingApplicationUrl() {
        val url = "jdbc:postgresql://localhost/db?sslmode=verify-full&socketTimeout=900&connectTimeout=900&loginTimeout=900"
        val result = HealthDatabaseProbe(url, "user", "password").boundedUrl(url)
        assertTrue(result.contains("sslmode=verify-full"))
        assertFalse(result.contains("900"))
        assertFalse(result.contains("secret"))
        assertTrue(result.contains("socketTimeout=1"))
        assertTrue(result.contains("connectTimeout=1"))
        assertTrue(result.contains("loginTimeout=0"))
    }

    @Test fun unsupportedSessionOptionsFailClosedRatherThanCheckAnotherSchema() {
        val probe = HealthDatabaseProbe("jdbc:postgresql://localhost/db", "user", "password")
        for (query in listOf("options=-c+search_path%3Dother", "currentSchema=other", "currentSchema=public%2Cother")) {
            assertThrows(IllegalArgumentException::class.java) { probe.boundedUrl("jdbc:postgresql://localhost/db?$query") }
        }
        assertTrue(probe.boundedUrl("jdbc:postgresql://localhost/db?currentSchema=public").contains("currentSchema=public"))
    }

    private inline fun HealthReadiness.use(block: (HealthReadiness) -> Unit) {
        try { block(this) } finally { close() }
    }
}
