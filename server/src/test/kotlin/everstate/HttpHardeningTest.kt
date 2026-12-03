package everstate

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.mock.web.MockFilterChain

class HttpHardeningTest {
    @Test fun oversizedRequestRejected() {
        val request = MockHttpServletRequest("POST", "/v1/journal")
        request.servletPath = "/v1/journal"
        request.setContent(ByteArray(2 * 1024 * 1024 + 1))
        val response = MockHttpServletResponse()
        HttpHardening().doFilter(request, response, MockFilterChain())
        assertEquals(413, response.status)
    }
    @Test fun securityHeadersPresent() {
        val response = MockHttpServletResponse()
        HttpHardening().doFilter(MockHttpServletRequest("GET", "/"), response, MockFilterChain())
        assertEquals("DENY", response.getHeader("X-Frame-Options"))
        assertEquals("no-store", response.getHeader("Cache-Control"))
    }
}
