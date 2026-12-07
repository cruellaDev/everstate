package everstate

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Component
import java.security.MessageDigest
import java.util.UUID

/** The authenticated project and the non-secret id of the API key that was presented (not a person's identity). */
data class ApiPrincipal(val project: UUID, val keyId: UUID)

@Component
class ProjectAuthentication(private val jdbc: JdbcTemplate) {
    fun authenticate(authorization: String?): ApiPrincipal? {
        val token = authorization?.takeIf { it.startsWith("Bearer ") }?.substring(7)
        if (token == null || !token.matches(Regex("[a-f0-9]{64}"))) return null
        val hash = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(Charsets.UTF_8))
        return jdbc.query("SELECT project_id, id FROM api_keys WHERE key_hash = ? AND revoked_at IS NULL",
            { rs, _ -> ApiPrincipal(rs.getObject(1, UUID::class.java), rs.getObject(2, UUID::class.java)) }, hash).singleOrNull()
    }
}
