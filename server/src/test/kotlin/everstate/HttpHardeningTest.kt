package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockFilterChain

class HttpHardeningTest {
    private val authentication = org.mockito.Mockito.mock(ProjectAuthentication::class.java)
    private fun filter(): HttpHardening {
        org.mockito.Mockito.`when`(authentication.authenticate(null)).thenReturn(java.util.UUID.randomUUID())
        return HttpHardening(authentication)
    }
    @Test fun oversizedRequestRejected() {
        val request = MockHttpServletRequest("POST", "/v1/journal")
        request.servletPath = "/v1/journal"
        request.setContent(ByteArray(2 * 1024 * 1024 + 1))
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        assertEquals(413, response.status)
    }
    @Test fun securityHeadersPresent() {
        val response = MockHttpServletResponse()
        filter().doFilter(MockHttpServletRequest("GET", "/"), response, MockFilterChain())
        assertEquals("DENY", response.getHeader("X-Frame-Options"))
        assertEquals("no-store", response.getHeader("Cache-Control"))
    }

    @Test fun actualBodyLimitCannotBeBypassedByDeclaredLength() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getContentLengthLong(): Long = 1
        }
        request.setContent(ByteArray(2 * 1024 * 1024 + 1))
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        assertEquals(413, response.status)
    }
    @Test fun mismatchedLengthRejected() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getContentLengthLong(): Long = 1
        }
        request.setContent(byteArrayOf(1, 2))
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        assertEquals(400, response.status)
    }
    @Test fun compressedBodyRejected() {
        val request = MockHttpServletRequest("POST", "/v1/journal")
        request.setContent(byteArrayOf(1))
        request.addHeader("Content-Encoding", "gzip")
        val response = MockHttpServletResponse()
        filter().doFilter(request, response, MockFilterChain())
        assertEquals(415, response.status)
    }

    @Test fun unauthenticatedBodyIsNeverRead() {
        val request = object : MockHttpServletRequest("POST", "/v1/journal") {
            override fun getInputStream(): jakarta.servlet.ServletInputStream =
                throw AssertionError("Unauthenticated request body must not be read")
        }
        val response = MockHttpServletResponse()
        HttpHardening(authentication).doFilter(request, response, MockFilterChain())
        assertEquals(401, response.status)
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
            assertEquals(503, rejected.status)
            assertEquals("1", rejected.getHeader("Retry-After"))
            org.mockito.Mockito.verify(authentication, org.mockito.Mockito.times(16)).authenticate(null)
            release.countDown()
            tasks.forEach { it.get(5, java.util.concurrent.TimeUnit.SECONDS) }
            assertThrows(IllegalStateException::class.java) {
                filter.doFilter(request(), MockHttpServletResponse(), jakarta.servlet.FilterChain { _, _ ->
                    throw IllegalStateException("injected")
                })
            }
            val accepted = MockHttpServletResponse()
            filter.doFilter(request(), accepted, MockFilterChain())
            assertEquals(200, accepted.status)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
    }
}
