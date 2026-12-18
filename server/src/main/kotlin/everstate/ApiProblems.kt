package everstate

import tools.jackson.databind.ObjectMapper
import jakarta.servlet.RequestDispatcher
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.webmvc.error.ErrorController
import org.slf4j.LoggerFactory
import org.springframework.dao.TransientDataAccessException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.CannotGetJdbcConnectionException
import org.springframework.jdbc.UncategorizedSQLException
import org.springframework.stereotype.Component
import org.springframework.transaction.CannotCreateTransactionException
import org.springframework.transaction.TransactionTimedOutException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import java.net.URI
import java.util.Locale

enum class ApiError(val status: HttpStatus, val detail: String) {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "The request is invalid."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "A valid API key is required."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "The requested endpoint was not found."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "The HTTP method is not supported for this endpoint."),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "The requested response format is not supported."),
    LENGTH_REQUIRED(HttpStatus.LENGTH_REQUIRED, "A bounded Content-Length is required."),
    PAYLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "The request exceeds the supported size limit."),
    UNSUPPORTED_CONTENT_ENCODING(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The request content encoding is not supported."),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "The request media type is not supported."),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "The expected journal version does not match."),
    IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "The idempotency key was already used for a different request."),
    JOURNAL_UNVERIFIED(HttpStatus.CONFLICT, "The operation requires verified journal evidence."),
    VERIFICATION_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "Journal verification exceeds the supported budget."),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "The request limit has been reached."),
    SERVICE_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "The service is handling its maximum concurrent requests."),
    DATABASE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The database operation could not complete. Its outcome may be unknown."),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "The service is temporarily unavailable."),
    REQUEST_REJECTED(HttpStatus.BAD_REQUEST, "The HTTP request could not be processed."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "The operation could not complete. Its outcome may be unknown.");

    companion object {
        fun forStatus(status: HttpStatusCode): ApiError = when (status.value()) {
            400 -> INVALID_REQUEST
            401 -> UNAUTHORIZED
            404 -> NOT_FOUND
            405 -> METHOD_NOT_ALLOWED
            406 -> NOT_ACCEPTABLE
            411 -> LENGTH_REQUIRED
            413 -> PAYLOAD_TOO_LARGE
            415 -> UNSUPPORTED_MEDIA_TYPE
            429 -> RATE_LIMITED
            503 -> SERVICE_UNAVAILABLE
            else -> if (status.is4xxClientError) REQUEST_REJECTED else INTERNAL_ERROR
        }
    }
}

class InvalidRequest(message: String = "Invalid request") : IllegalArgumentException(message)

internal inline fun requireInput(value: Boolean, message: () -> String = { "Invalid request" }) {
    if (!value) throw InvalidRequest(message())
}

@Component
class ApiProblems(private val mapper: ObjectMapper) {
    private val logger = LoggerFactory.getLogger(ApiProblems::class.java)
    fun classify(exception: Exception): ApiError = when (exception) {
        is InvalidRequest -> ApiError.INVALID_REQUEST
        is JournalConflict -> exception.code
        is CannotGetJdbcConnectionException, is TransientDataAccessException,
        is CannotCreateTransactionException, is TransactionTimedOutException -> ApiError.DATABASE_UNAVAILABLE
        // Spring's default translator leaves PostgreSQL lock_not_available (55P03) and query_canceled (57014) uncategorized;
        // both are bounded waits that rolled the statement back (TD-21), not server defects.
        is UncategorizedSQLException ->
            if (exception.sqlException?.sqlState in setOf("55P03", "57014")) ApiError.DATABASE_UNAVAILABLE else ApiError.INTERNAL_ERROR
        else -> ApiError.INTERNAL_ERROR
    }.also { error ->
        if (error.status.is5xxServerError) logger.warn("API failure: {} ({})", error.name, exception.javaClass.simpleName)
    }

    fun problem(error: ApiError, status: HttpStatusCode = error.status, reason: String? = null): ProblemDetail =
        ProblemDetail.forStatusAndDetail(status, error.detail).apply {
            type = URI.create("urn:everstate:problem:" + error.name.lowercase(Locale.ROOT).replace('_', '-'))
            setProperty("code", error.name)
            setProperty("error", error.detail)
            reason?.let { setProperty("reason", it) }
        }

    fun response(error: ApiError, status: HttpStatusCode = error.status, reason: String? = null): ResponseEntity<Any> =
        ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .headers { if (status.value() == 401) it.set(HttpHeaders.WWW_AUTHENTICATE, "Bearer") }
            .body(problem(error, status, reason))

    fun write(request: HttpServletRequest, response: HttpServletResponse, error: ApiError, status: HttpStatusCode = error.status) {
        if (response.isCommitted) return
        response.resetBuffer()
        response.setHeader(HttpHeaders.CONTENT_LENGTH, null)
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION, null)
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        response.characterEncoding = "UTF-8"
        if (error == ApiError.UNAUTHORIZED) response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        if (request.method != "HEAD") {
            val output = try { response.outputStream } catch (_: IllegalStateException) { null }
            if (output != null) mapper.writeValue(output, problem(error, status))
            else mapper.writeValue(response.writer, problem(error, status))
        }
    }
}

@RestControllerAdvice
class ApiExceptionHandler(private val problems: ApiProblems) : ResponseEntityExceptionHandler() {
    @ExceptionHandler(Exception::class)
    fun applicationFailure(exception: Exception): ResponseEntity<Any> =
        problems.response(problems.classify(exception), reason = (exception as? JournalConflict)?.reason)

    override fun handleExceptionInternal(exception: Exception, body: Any?, headers: HttpHeaders,
                                         statusCode: HttpStatusCode, request: WebRequest): ResponseEntity<Any>? {
        val safeHeaders = HttpHeaders().apply {
            putAll(headers)
            contentType = MediaType.APPLICATION_PROBLEM_JSON
            if (statusCode.value() == 401) set(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        }
        return super.handleExceptionInternal(exception, problems.problem(ApiError.forStatus(statusCode), statusCode),
            safeHeaders, statusCode, request)
    }
}

@RestController
class ApiErrorFallback(private val problems: ApiProblems) : ErrorController {
    @RequestMapping("/error")
    fun error(request: HttpServletRequest): ResponseEntity<Any> {
        val value = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) as? Int
        val status = HttpStatusCode.valueOf(value?.takeIf { it in 400..599 } ?: 500)
        return problems.response(ApiError.forStatus(status), status)
    }
}
