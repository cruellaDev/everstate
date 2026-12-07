package everstate

import jakarta.annotation.PreDestroy
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.availability.ApplicationAvailability
import org.springframework.boot.availability.LivenessState
import org.springframework.boot.availability.ReadinessState
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.sql.DriverManager
import java.util.Properties
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

@Component
class HealthDatabaseProbe(
    @Value("\${spring.datasource.url}") private val url: String,
    @Value("\${spring.datasource.username}") private val username: String,
    @Value("\${spring.datasource.password}") private val password: String
) {
    fun check(): Boolean {
        val properties = Properties().also {
            it.setProperty("user", username)
            it.setProperty("password", password)
        }
        DriverManager.getConnection(boundedUrl(url), properties).use { connection ->
            connection.createStatement().use { statement ->
                statement.queryTimeout = 1
                statement.executeQuery(SQL).use { rows -> return rows.next() && rows.getBoolean(1) }
            }
        }
    }

    internal fun boundedUrl(original: String): String {
        require(original.startsWith("jdbc:postgresql:"))
        val controlled = setOf("connectTimeout", "socketTimeout", "loginTimeout", "options")
        val parameters = original.substringAfter('?', "").split('&')
        parameters.filter { it.isNotEmpty() }.forEach { parameter ->
            val name = URLDecoder.decode(parameter.substringBefore('='), StandardCharsets.UTF_8)
            val value = URLDecoder.decode(parameter.substringAfter('=', ""), StandardCharsets.UTF_8)
            require(name != "options" || value.isEmpty())
            require(name != "currentSchema" || value == "public")
        }
        val retained = parameters.filter { parameter ->
            parameter.isNotEmpty() && URLDecoder.decode(parameter.substringBefore('='), StandardCharsets.UTF_8) !in controlled
        }
        val options = URLEncoder.encode("-c statement_timeout=1000 -c lock_timeout=500", StandardCharsets.UTF_8)
        return original.substringBefore('?') + "?" + (retained + listOf(
            "connectTimeout=1", "socketTimeout=1", "loginTimeout=0", "options=$options"
        )).joinToString("&")
    }

    companion object {
        internal val SQL = """
            SELECT
              has_schema_privilege(current_user, 'public', 'USAGE')
              AND NOT EXISTS (
                SELECT 1 FROM (VALUES
                  ('projects','id'), ('api_keys','key_hash'), ('api_keys','project_id'), ('api_keys','id'),
                  ('api_keys','revoked_at'), ('api_keys','created_at'),
                  ('resource_heads','project_id'), ('resource_heads','resource_type'),
                  ('resource_heads','resource_id'), ('resource_heads','version'),
                  ('journal_entries','id'), ('journal_entries','project_id'),
                  ('journal_entries','resource_type'), ('journal_entries','resource_id'),
                  ('journal_entries','version'), ('journal_entries','idempotency_key'),
                  ('journal_entries','operation'), ('journal_entries','payload'),
                  ('journal_entries','recorded_at'), ('journal_entries','digest_version'),
                  ('journal_entries','previous_digest'), ('journal_entries','digest'),
                  ('journal_entries','writer_key_id')
                ) AS required(table_name, column_name)
                WHERE NOT EXISTS (SELECT 1 FROM information_schema.columns actual
                  WHERE actual.table_schema='public' AND actual.table_name=required.table_name
                    AND actual.column_name=required.column_name))
              AND NOT EXISTS (
                SELECT 1 FROM (VALUES ('projects','SELECT'), ('api_keys','SELECT'),
                  ('resource_heads','SELECT'), ('resource_heads','INSERT'),
                  ('journal_entries','SELECT'), ('journal_entries','INSERT')) AS required(table_name, privilege)
                WHERE NOT coalesce(has_table_privilege(current_user,
                  to_regclass('public.' || required.table_name), required.privilege), false))
              AND coalesce(has_column_privilege(current_user, to_regclass('public.resource_heads'), 'version', 'UPDATE'), false)
              AND NOT EXISTS (
                SELECT 1 FROM (VALUES ('journal_no_mutation'), ('journal_require_digest')) AS required(trigger_name)
                WHERE NOT EXISTS (SELECT 1 FROM pg_trigger actual
                  WHERE actual.tgrelid=to_regclass('public.journal_entries')
                    AND actual.tgname=required.trigger_name AND actual.tgenabled IN ('O','A')))
        """.trimIndent()
    }
}

@Component
class HealthReadiness(private val database: HealthDatabaseProbe, private val availability: ApplicationAvailability) {
    private val worker = ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, SynchronousQueue(),
        { task -> Thread(task, "everstate-readiness").apply { isDaemon = true } }, ThreadPoolExecutor.AbortPolicy())

    fun ready(): Boolean {
        if (availability.readinessState != ReadinessState.ACCEPTING_TRAFFIC) return false
        val task = try { worker.submit<Boolean> { database.check() } } catch (_: Exception) { return false }
        return try {
            task.get(2500, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        } catch (_: Exception) {
            false
        } finally {
            task.cancel(true)
        }
    }

    @PreDestroy
    fun close() { worker.shutdownNow() }
}

@RestController
class HealthApi(private val readiness: HealthReadiness, private val availability: ApplicationAvailability) {
    @GetMapping("/health/live")
    fun live(): ResponseEntity<Map<String, String>> = response(availability.livenessState == LivenessState.CORRECT)

    @GetMapping("/health/ready")
    fun ready(): ResponseEntity<Map<String, String>> = response(readiness.ready())

    private fun response(up: Boolean): ResponseEntity<Map<String, String>> =
        ResponseEntity.status(if (up) 200 else 503).body(mapOf("status" to if (up) "UP" else "DOWN"))
}
