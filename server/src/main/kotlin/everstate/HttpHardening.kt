package everstate

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequestWrapper
import java.io.ByteArrayInputStream
import java.util.concurrent.Semaphore
import java.io.BufferedReader
import java.io.InputStreamReader
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.ServletRequestPathUtils

@Component
class HttpHardening(private val authentication: ProjectAuthentication) : OncePerRequestFilter() {
    private val permits = Semaphore(16)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse,
                                  chain: FilterChain) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Referrer-Policy", "no-referrer")
        response.setHeader("Content-Security-Policy",
            "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")
        response.setHeader("Cache-Control", "no-store")
        val path = ServletRequestPathUtils.parseAndCache(request).pathWithinApplication().elements().joinToString("") { element ->
            if (element is org.springframework.http.server.PathContainer.PathSegment) element.valueToMatch() else element.value()
        }
        if (!path.startsWith("/v1/")) {
            chain.doFilter(request, response)
            return
        }
        // Bound concurrent authentication, buffering and synchronous API work per instance.
        if (!permits.tryAcquire()) {
            response.setHeader("Retry-After", "1")
            response.sendError(503)
            return
        }
        try {
            handleApi(request, response, chain, path)
        } finally {
            permits.release()
        }
    }

    private fun handleApi(request: HttpServletRequest, response: HttpServletResponse,
                          chain: FilterChain, path: String) {
        if (path == "/v1/journal" || path.startsWith("/v1/journal/")) {
            val project = authentication.authenticate(request.getHeader("Authorization"))
            if (project == null) { response.sendError(401); return }
            request.setAttribute("everstate.authenticatedProject", project)
        }
        // Require a bounded Content-Length for prototype JSON writes.
        // Chunked request bodies are deliberately unsupported.
        if (request.method == "POST" && path.startsWith("/v1/")) {
            val length = request.contentLengthLong
            if (length < 0) { response.sendError(411); return }
            val max = 2 * 1024 * 1024
            if (length > max) { response.sendError(413); return }
            if (request.getHeader("Content-Encoding")?.equals("identity", ignoreCase = true) == false) {
                response.sendError(415); return
            }
            val body = request.inputStream.readNBytes(max + 1)
            if (body.size > max) { response.sendError(413); return }
            if (body.size.toLong() != length) { response.sendError(400); return }
            chain.doFilter(BufferedJsonRequest(request, body), response)
            return
        }
        chain.doFilter(request, response)
    }
}

/** Bounded replay for synchronous Spring MVC JSON request parsing. */
private class BufferedJsonRequest(request: HttpServletRequest, private val body: ByteArray) :
    HttpServletRequestWrapper(request) {
    private val source = ByteArrayInputStream(body)
    private val stream = object : ServletInputStream() {
        override fun read(): Int = source.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = source.read(b, off, len)
        override fun isFinished(): Boolean = source.available() == 0
        override fun isReady(): Boolean = true
        override fun setReadListener(listener: ReadListener) {
            throw UnsupportedOperationException("Async request reading is unsupported")
        }
    }
    override fun getInputStream(): ServletInputStream = stream
    override fun getReader(): BufferedReader =
        BufferedReader(InputStreamReader(stream, characterEncoding ?: "UTF-8"))
}
