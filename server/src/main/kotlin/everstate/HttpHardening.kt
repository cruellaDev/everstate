package everstate

import jakarta.servlet.FilterChain
import jakarta.servlet.ReadListener
import jakarta.servlet.ServletInputStream
import jakarta.servlet.http.HttpServletRequestWrapper
import java.io.ByteArrayInputStream
import java.time.Duration
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.server.PathContainer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.io.BufferedReader
import java.io.InputStreamReader
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter
import org.springframework.web.util.ServletRequestPathUtils

@Component
class HttpHardening(private val authentication: ProjectAuthentication, private val problems: ApiProblems,
                    @Value("\${everstate.http.global-permits:16}") private val globalLimit: Int = GLOBAL_LIMIT,
                    @Value("\${everstate.http.project-permits:4}") private val projectLimit: Int = PROJECT_LIMIT,
                    /** Total time to receive a request body, distinct from Tomcat's idle read timeout between bytes. */
                    @Value("\${everstate.http.body-receipt-deadline:30s}") private val bodyDeadline: Duration = Duration.ofSeconds(30)) : OncePerRequestFilter() {
    companion object {
        /** Defaults; per instance, overridable by everstate.http.global-permits / project-permits. */
        const val GLOBAL_LIMIT = 16
        /** Below the 10-connection pool, so one stuck project leaves connections and permits for the others. */
        const val PROJECT_LIMIT = 4
    }
    init {
        // Fail at startup rather than run with a share that can never be reached or that admits nothing.
        require(globalLimit >= 1) { "everstate.http.global-permits must be at least 1 (was $globalLimit)" }
        require(projectLimit in 1..globalLimit) {
            "everstate.http.project-permits must be between 1 and everstate.http.global-permits ($globalLimit) (was $projectLimit)" }
    }
    private val permits = Semaphore(globalLimit)
    // Per-instance, per-project share of the global limit (TD-21). An entry exists only while that project has requests in
    // flight, so the map never holds more than globalLimit entries. Not a distributed quota: N instances admit N times this.
    private val projectsInFlight = ConcurrentHashMap<UUID, Int>()

    internal fun idle() = permits.availablePermits() == globalLimit && projectsInFlight.isEmpty()
    internal fun inFlight(project: UUID) = projectsInFlight[project] ?: 0

    private fun enter(project: UUID): Boolean {
        var admitted = false
        projectsInFlight.compute(project) { _, count ->
            val current = count ?: 0
            if (current < projectLimit) { admitted = true; current + 1 } else current
        }
        return admitted
    }

    private fun leave(project: UUID) {
        projectsInFlight.computeIfPresent(project) { _, count -> if (count <= 1) null else count - 1 }
    }

    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse,
                                  chain: FilterChain) {
        response.setHeader("X-Content-Type-Options", "nosniff")
        response.setHeader("X-Frame-Options", "DENY")
        response.setHeader("Referrer-Policy", "no-referrer")
        response.setHeader("Content-Security-Policy",
            "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")
        response.setHeader("Cache-Control", "no-store")
        val segments: List<PathContainer.PathSegment>
        val path = try {
            val elements = ServletRequestPathUtils.parseAndCache(request).pathWithinApplication().elements()
            segments = elements.filterIsInstance<PathContainer.PathSegment>()
            elements.joinToString("") { element ->
                if (element is PathContainer.PathSegment) element.valueToMatch() else element.value()
            }
        } catch (_: IllegalArgumentException) {
            problems.write(request, response, ApiError.INVALID_REQUEST)
            return
        }
        if (!path.startsWith("/v1/")) {
            chain.doFilter(request, response)
            return
        }
        // TD-23: the decoded path above is a superset of what Spring MVC can route under /v1, so classification stays as
        // strict as before. Within /v1, path structure and identifier values are kept apart before any other work:
        // - a raw ';' starts path parameters, which routing strips: "a;b" would address resource "a" (encoded %3B is a value);
        // - structural segments must be literal: an encoded '/' there (/v1%2Fjournal) can never match a route.
        if (segments.any { ';' in it.value() }) {   // raw text: also "a;" and "a;=", whose parameters() are empty
            problems.write(request, response, ApiError.INVALID_REQUEST)
            return
        }
        if (segments.first().valueToMatch() != "v1" ||
            (path.startsWith("/v1/journal") && segments.getOrNull(1)?.valueToMatch() != "journal")) {
            response.setHeader("Connection", "close")
            problems.write(request, response, ApiError.NOT_FOUND)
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
            val principal = authentication.authenticate(request.getHeader("Authorization"))
            if (principal == null) { problems.write(request, response, ApiError.UNAUTHORIZED); return }
            val project = principal.project
            request.setAttribute("everstate.authenticatedProject", project)
            // Writer attribution comes only from this authenticated context, never from the payload or other headers.
            request.setAttribute("everstate.authenticatedKey", principal.keyId)
            // One project (any of its keys) cannot take every global permit, before its body is read.
            if (!enter(project)) {
                response.setHeader("Retry-After", "1")
                response.setHeader("Connection", "close")
                problems.write(request, response, ApiError.SERVICE_BUSY)
                return
            }
            try { handleBody(request, response, chain, path, true) } finally { leave(project) }
            return
        }
        handleBody(request, response, chain, path, false)
    }

    /**
     * Reads until EOF or [limit] bytes, or returns null once total receipt time exceeds [bodyDeadline]. The deadline is
     * checked between reads, so a stalled read still ends at Tomcat's idle timeout (`connectionTimeout`): the worst case
     * is deadline + idle timeout, instead of unbounded for a client that keeps trickling bytes.
     */
    private fun readWithinDeadline(input: java.io.InputStream, limit: Int): ByteArray? {
        val end = System.nanoTime() + bodyDeadline.toNanos()
        val body = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (body.size() < limit) {
            if (System.nanoTime() - end > 0) return null
            val read = input.read(buffer, 0, minOf(buffer.size, limit - body.size()))
            if (read < 0) break
            body.write(buffer, 0, read)
        }
        return body.toByteArray()
    }

    private fun handleBody(request: HttpServletRequest, response: HttpServletResponse,
                           chain: FilterChain, path: String, journal: Boolean) {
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
            val body = readWithinDeadline(request.inputStream, max + 1)
            if (body == null) {
                // Same mapping as other framework 4xx (REQUEST_REJECTED keeps the status); nothing was executed.
                response.setHeader("Connection", "close")
                problems.write(request, response, ApiError.REQUEST_REJECTED, HttpStatus.REQUEST_TIMEOUT)
                return
            }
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
