package everstate

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.UUID

/** Version 1 framing: UTF-8 strings prefixed by big-endian 32-bit byte lengths.
 * Payload must be the exact PostgreSQL JSONB text representation used for verification.
 */
object JournalDigest {
    fun compute(project: UUID, type: String, resource: String, version: Long,
                entry: UUID, operation: String, key: String, payload: String,
                previous: ByteArray): ByteArray {
        require(version > 0 && previous.size == 32)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            fun field(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                out.writeInt(bytes.size)
                out.write(bytes)
            }
            field("everstate-journal-v1")
            field(project.toString())
            field(type)
            field(resource)
            out.writeLong(version)
            field(entry.toString())
            field(operation)
            field(key)
            field(payload)
            out.write(previous)
        }
        return MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray())
    }
}
