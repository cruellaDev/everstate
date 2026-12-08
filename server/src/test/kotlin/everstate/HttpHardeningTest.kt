package everstate

import tools.jackson.databind.ObjectMapper
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.http.HttpStatus
import org.springframework.http.ProblemDetail
import org.springframework.http.converter.json.ProblemDetailJacksonMixin
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockFilterChain
import java.util.Locale

class HttpHardeningTest {
    private val mapper = tools.jackson.databind.json.JsonMapper.builder().addMixIn(ProblemDetail::class.java, ProblemDetailJacksonMixin::class.java).build()
    private val authentication = org.mockito.Mockito.mock(ProjectAuthentication::class.java)
    private fun filter(): HttpHardening {
        // A different project per request, so these tests exercise the global limit, not the per-project share.
        org.mockito.Mockito.`when`(authentication.authenticate(null)).thenAnswer { ApiPrincipal(java.util.UUID.randomUUID(), java.util.UUID.randomUUID()) }
        return HttpHardening(authentication, ApiProblems(mapper))
    }
    private fun problem(response: MockHttpServletResponse, status: Int, code: String) {
        assertEquals(status, response.status)
        assertTrue(response.contentType.orEmpty().startsWith("application/problem+json"))
        val payload = mapper.readTree(response.contentAsString)
        assertEquals(status, payload["status"].asInt())
        assertEquals(code, payload["code"].asText())
        assertEquals("urn:everstate:problem:" + code.lowercase(Locale.ROOT).replace('_', '-'), payload["type"].asText())
        assertEquals(HttpStatus.valueOf(status).reasonPhrase, payload["title"].asText())
        assertTrue(payload["detail"].asText().isNotBlank())
        assertEquals(payload["detail"], payload["error"])
        assertEquals("no-store", response.getHeader("Cache-Control"))
        assertEquals("nosniff", response.getHeader("X-Content-Type-Options"))
        assertEquals("DENY", response.getHeader("X-Frame-Options"))
        assertEquals("no-referrer", response.getHeader("Referrer-Policy"))
        assertNotNull(response.getHeader("Content-Security-Policy"))
    }
    @Test fun oversizedRequestRejected() {
        val request = MockHttpServletRequest("POST", "/v1/journal")
        request.servletPath = "/v1/journal"
        request.setContent(ByteArray(2 * 1024 * 1024 + 1))
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        problem(response, 413, "PAYLOAD_TOO_LARGE")
    }
    @Test fun securityHeadersPresent() {
        val response = MockHttpServletResponse()
        filter().doFilter(MockHttpServletRequest("GET", "/"), response, MockFilterChain())
        assertEquals("DENY", response.getHeader("X-Frame-Options"))
        assertEquals("no-store", response.getHeader("Cache-Control"))
    }

    @Test fun uncommittedWriterSelectionStillAllowsSafeProblem() {
        val response = object : MockHttpServletResponse() {
            override fun getOutputStream(): jakarta.servlet.ServletOutputStream =
                throw IllegalStateException("Writer was selected")
        }
        filter().doFilter(MockHttpServletRequest("GET", "/v1/journal/installation/one"), response,
            jakarta.servlet.FilterChain { _, downstream ->
                downstream.writer
                throw IllegalStateException("sensitive-writer-error")
            })
        problem(response, 500, "INTERNAL_ERROR")
        assertFalse(response.contentAsString.contains("sensitive-writer-error"))
    }

    @Test fun actualBodyLimitCannotBeBypassedByDeclaredLength() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getContentLengthLong(): Long = 1
        }
        request.setContent(ByteArray(2 * 1024 * 1024 + 1))
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        problem(response, 413, "PAYLOAD_TOO_LARGE")
    }
    @Test fun mismatchedLengthRejected() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getContentLengthLong(): Long = 1
        }
        request.setContent(byteArrayOf(1, 2))
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        problem(response, 400, "INVALID_REQUEST")
    }
    @Test fun compressedBodyRejected() {
        val request = MockHttpServletRequest("POST", "/v1/journal")
        request.setContent(byteArrayOf(1))
        request.addHeader("Content-Encoding", "gzip")
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        problem(response, 415, "UNSUPPORTED_CONTENT_ENCODING")
    }

    @Test fun unauthenticatedBodyIsNeverRead() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getInputStream(): jakarta.servlet.ServletInputStream =
                throw AssertionError("Unauthenticated request body must not be read")
        }
        val response = MockHttpServletResponse()
        HttpHardening(authentication, ApiProblems(mapper)).doFilter(request, response, MockFilterChain())
        problem(response, 401, "UNAUTHORIZED")
    }

    @Test fun unknownLengthRejectsBeforeReadingBody() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getContentLengthLong(): Long = -1
            override fun getInputStream(): jakarta.servlet.ServletInputStream =
                throw AssertionError("Unbounded request body must not be read")
        }
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        problem(response, 411, "LENGTH_REQUIRED")
    }

    @Test fun authenticationDatabaseFailureUsesSafeUnavailableProblem() {
        org.mockito.Mockito.`when`(authentication.authenticate(null))
            .thenThrow(org.springframework.jdbc.CannotGetJdbcConnectionException("password=secret-db-host"))
        val response = MockHttpServletResponse()
        HttpHardening(authentication, ApiProblems(mapper)).doFilter(
            MockHttpServletRequest("GET", "/v1/journal/installation/one"), response, MockFilterChain())
        problem(response, 503, "DATABASE_UNAVAILABLE")
        assertFalse(response.contentAsString.contains("password"))
        assertFalse(response.contentAsString.contains("secret-db-host"))
    }

    @Test fun authenticationUnexpectedDatabaseFailureUsesSafeInternalProblem() {
        org.mockito.Mockito.`when`(authentication.authenticate(null))
            .thenThrow(org.springframework.dao.DataIntegrityViolationException("SELECT secret-db-table"))
        val response = MockHttpServletResponse()
        HttpHardening(authentication, ApiProblems(mapper)).doFilter(
            MockHttpServletRequest("GET", "/v1/journal/installation/one"), response, MockFilterChain())
        problem(response, 500, "INTERNAL_ERROR")
        assertFalse(response.contentAsString.contains("SELECT"))
        assertFalse(response.contentAsString.contains("secret-db-table"))
    }

    @Test fun unauthorizedHeadHasNoBody() {
        val response = MockHttpServletResponse()
        HttpHardening(authentication, ApiProblems(mapper)).doFilter(
            MockHttpServletRequest("HEAD", "/v1/journal/installation/one"), response, MockFilterChain())
        assertEquals(401, response.status)
        assertTrue(response.contentType.orEmpty().startsWith("application/problem+json"))
        assertEquals("Bearer", response.getHeader("WWW-Authenticate"))
        assertEquals("no-store", response.getHeader("Cache-Control"))
        assertEquals(0, response.contentAsByteArray.size)
    }

    @Test fun committedResponseIsNotReplacedAfterDownstreamFailure() {
        val response = MockHttpServletResponse()
        filter().doFilter(MockHttpServletRequest("GET", "/v1/journal/installation/one"), response,
            jakarta.servlet.FilterChain { _, downstream ->
                val http = downstream as jakarta.servlet.http.HttpServletResponse
                http.status = 202
                http.contentType = "text/plain"
                http.writer.write("already-committed")
                http.flushBuffer()
                throw IllegalStateException("sensitive-error")
            })
        assertTrue(response.isCommitted)
        assertEquals(202, response.status)
        assertTrue(response.contentType.orEmpty().startsWith("text/plain"))
        assertEquals("already-committed", response.contentAsString)
    }

    @Test fun saturatedIngressRejectsBeforeAuthenticationAndReleasesPermits() {
        val filter = filter()
        val entered = java.util.concurrent.CountDownLatch(16)
        val release = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(16)
        fun request() = MockHttpServletRequest("GET", "/v1/journal/installation/one")
        try {
            val tasks = (1..16).map {
                pool.submit {
                    filter.doFilter(request(), MockHttpServletResponse(), jakarta.servlet.FilterChain { _, _ ->
                        entered.countDown()
                        check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
                    })
                }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            val rejected = MockHttpServletResponse()
            filter.doFilter(request(), rejected, jakarta.servlet.FilterChain { _, _ ->
                fail<Unit>("Saturated request reached downstream")
            })
            problem(rejected, 503, "SERVICE_BUSY")
            assertEquals("1", rejected.getHeader("Retry-After"))
            org.mockito.Mockito.verify(authentication, org.mockito.Mockito.times(16)).authenticate(null)
            release.countDown()
            tasks.forEach { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }
            val failed = MockHttpServletResponse()
            filter.doFilter(request(), failed, jakarta.servlet.FilterChain { _, _ ->
                throw IllegalStateException("injected-sensitive-error")
            })
            problem(failed, 500, "INTERNAL_ERROR")
            assertFalse(failed.contentAsString.contains("injected-sensitive-error"))
            val accepted = MockHttpServletResponse()
            filter.doFilter(request(), accepted, MockFilterChain())
            assertEquals(200, accepted.status)
            assertTrue(filter.idle())
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun oneProjectIsLimitedToItsShareAndReleasesOnEveryPath() {
        val project = java.util.UUID.randomUUID()
        org.mockito.Mockito.`when`(authentication.authenticate("Bearer a")).thenReturn(ApiPrincipal(project, java.util.UUID.randomUUID()))
        org.mockito.Mockito.`when`(authentication.authenticate("Bearer b")).thenReturn(ApiPrincipal(java.util.UUID.randomUUID(), java.util.UUID.randomUUID()))
        val filter = HttpHardening(authentication, ApiProblems(mapper))
        fun request(token: String) = MockHttpServletRequest("GET", "/v1/journal/installation/one")
            .apply { addHeader("Authorization", "Bearer $token") }
        val entered = java.util.concurrent.CountDownLatch(HttpHardening.PROJECT_LIMIT)
        val release = java.util.concurrent.CountDownLatch(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(HttpHardening.PROJECT_LIMIT)
        try {
            val tasks = (1..HttpHardening.PROJECT_LIMIT).map {
                pool.submit {
                    filter.doFilter(request("a"), MockHttpServletResponse(), jakarta.servlet.FilterChain { _, _ ->
                        entered.countDown()
                        check(release.await(10, java.util.concurrent.TimeUnit.SECONDS))
                    })
                }
            }
            assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(HttpHardening.PROJECT_LIMIT, filter.inFlight(project))
            val rejected = MockHttpServletResponse()
            filter.doFilter(request("a"), rejected, jakarta.servlet.FilterChain { _, _ ->
                fail<Unit>("Over-share request reached downstream")
            })
            problem(rejected, 503, "SERVICE_BUSY")
            assertEquals("1", rejected.getHeader("Retry-After"))
            // Global permits remain for another project.
            val other = MockHttpServletResponse()
            filter.doFilter(request("b"), other, MockFilterChain())
            assertEquals(200, other.status)
            release.countDown()
            tasks.forEach { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }
            val failed = MockHttpServletResponse()
            filter.doFilter(request("a"), failed, jakarta.servlet.FilterChain { _, _ -> throw IllegalStateException("boom") })
            problem(failed, 500, "INTERNAL_ERROR")
            assertTrue(filter.idle())
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }

    @Test fun permitConfigurationIsValidatedAndApplied() {
        for ((global, project) in listOf(0 to 1, -1 to 1, 4 to 0, 4 to -1, 4 to 5))
            assertThrows(IllegalArgumentException::class.java) { HttpHardening(authentication, ApiProblems(mapper), global, project) }
        val project = java.util.UUID.randomUUID()
        org.mockito.Mockito.`when`(authentication.authenticate("Bearer a")).thenReturn(ApiPrincipal(project, java.util.UUID.randomUUID()))
        org.mockito.Mockito.`when`(authentication.authenticate("Bearer b")).thenReturn(ApiPrincipal(java.util.UUID.randomUUID(), java.util.UUID.randomUUID()))
        val filter = HttpHardening(authentication, ApiProblems(mapper), 2, 1)
        fun request(token: String) = MockHttpServletRequest("GET", "/v1/journal/installation/one")
            .apply { addHeader("Authorization", "Bearer $token") }
        val nested = MockHttpServletResponse()
        val other = MockHttpServletResponse()
        filter.doFilter(request("a"), MockHttpServletResponse(), jakarta.servlet.FilterChain { _, _ ->
            assertEquals(1, filter.inFlight(project))
            filter.doFilter(request("a"), nested, jakarta.servlet.FilterChain { _, _ -> fail<Unit>("Second request of a share of 1 admitted") })
            filter.doFilter(request("b"), other, MockFilterChain())
        })
        problem(nested, 503, "SERVICE_BUSY")
        assertEquals(200, other.status)
        assertTrue(filter.idle())
    }
}
