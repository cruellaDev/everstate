package everstate

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class HttpHardening : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse,
                                  chain: FilterChain) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Referrer-Policy", "no-referrer")
        response.setHeader("Content-Security-Policy",
            "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")
        response.setHeader("Cache-Control", "no-store")
        // Require a bounded Content-Length for prototype JSON writes.
        // Chunked request bodies are deliberately unsupported.
        if (request.method == "POST" && request.servletPath.startsWith("/v1/")) {
            val length = request.contentLengthLong
            if (length < 0) { response.sendError(411); return }
            if (length > 2L * 1024 * 1024) { response.sendError(413); return }
        }
        chain.doFilter(request, response)
    }
}
