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
}
