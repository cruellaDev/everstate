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
class HttpHardening(private val authentication: ProjectAuthentication, private val problems: ApiProblems) : OncePerRequestFilter() {
    private val permits = Semaphore(16)

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse,
                                  chain: FilterChain) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Referrer-Policy", "no-referrer")
        response.setHeader("Content-Security-Policy",
            "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")
        response.setHeader("Cache-Control", "no-store")
        val path = try {
            ServletRequestPathUtils.parseAndCache(request).pathWithinApplication().elements().joinToString("") { element ->
                if (element is org.springframework.http.server.PathContainer.PathSegment) element.valueToMatch() else element.value()
            }
        } catch (_: IllegalArgumentException) {
            problems.write(request, response, ApiError.INVALID_REQUEST)
            return
        }
        if (!path.startsWith("/v1/")) {
            chain.doFilter(request, response)
            return
        }
        // Bound concurrent authentication, buffering and synchronous API work per instance.
        if (!permits.tryAcquire()) {
            response.setHeader("Retry-After", "1")
            problems.write(request, response, ApiError.SERVICE_BUSY)
            return
        }
        try {
            handleApi(request, response, chain, path)
        } catch (exception: Exception) {
            problems.write(request, response, problems.classify(exception))
        } finally {
            permits.release()
        }
    }

    private fun handleApi(request: HttpServletRequest, response: HttpServletResponse,
                          chain: FilterChain, path: String) {
        val journal = path == "/v1/journal" || path.startsWith("/v1/journal/")
        if (journal) {
            val project = authentication.authenticate(request.getHeader("Authorization"))
            if (project == null) { problems.write(request, response, ApiError.UNAUTHORIZED); return }
            request.setAttribute("everstate.authenticatedProject", project)
        }
        // Require a bounded Content-Length for prototype JSON writes.
        // Chunked request bodies are deliberately unsupported.
        if (request.method == "POST" && path.startsWith("/v1/")) {
            val length = request.contentLengthLong
            if (length < 0) { problems.write(request, response, ApiError.LENGTH_REQUIRED); return }
            val max = 2 * 1024 * 1024
            if (length > max) { problems.write(request, response, ApiError.PAYLOAD_TOO_LARGE); return }
            if (request.getHeader("Content-Encoding")?.equals("identity", ignoreCase = true) == false) {
                problems.write(request, response, ApiError.UNSUPPORTED_CONTENT_ENCODING); return
            }
            // Every API route is under /v1/journal (authenticated above). Any other /v1 path is 404 anyway, so answer
            // without reading the body: an anonymous slow body must not hold an admission permit (SEC-002). Close the
            // connection so the container does not swallow the remaining body either.
            if (!journal) {
                response.setHeader("Connection", "close")
                problems.write(request, response, ApiError.NOT_FOUND)
                return
            }
            val body = request.inputStream.readNBytes(max + 1)
            if (body.size > max) { problems.write(request, response, ApiError.PAYLOAD_TOO_LARGE); return }
            if (body.size.toLong() != length) { problems.write(request, response, ApiError.INVALID_REQUEST); return }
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
