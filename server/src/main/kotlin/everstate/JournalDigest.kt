package everstate

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.time.Instant

/** Versioned binary framing for canonical payload and persisted microsecond timestamp. */
object JournalDigest {
    fun compute(project: UUID, type: String, resource: String, version: Long,
                entry: UUID, operation: String, key: String, payload: ByteArray,
                previous: ByteArray, recordedAt: Instant): ByteArray {
        require(version > 0 && previous.size == 32 && recordedAt.nano % 1000 == 0)
        val buffer = ByteArrayOutputStream()
        DataOutputStream(buffer).use { out ->
            fun field(value: String) {
                val bytes = value.toByteArray(Charsets.UTF_8)
                require(String(bytes, Charsets.UTF_8) == value)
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
            out.writeLong(recordedAt.epochSecond)
            out.writeInt(recordedAt.nano / 1000)
            out.writeInt(payload.size)
            out.write(payload)
            out.write(previous)
        }
        return MessageDigest.getInstance("SHA-256").digest(buffer.toByteArray())
    }
}
