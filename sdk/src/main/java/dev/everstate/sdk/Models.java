package dev.everstate.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.DeserializationFeature;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class Models {
    private static final ObjectMapper PAYLOAD_MAPPER = new ObjectMapper()
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private Models() {}

    private static JsonNode frozenPayload(JsonNode value) {
        try {
            return Objects.requireNonNull(PAYLOAD_MAPPER.readTree(PAYLOAD_MAPPER.writeValueAsBytes(Objects.requireNonNull(value))));
        } catch (Exception invalid) {
            throw new IllegalArgumentException("Payload cannot be represented as JSON");
        }
    }

    public record AppendRequest(String resourceType, String resourceId, long expectedVersion,
                                String idempotencyKey, String operation, JsonNode payload) {
        public AppendRequest {
            Objects.requireNonNull(resourceType);
            Objects.requireNonNull(resourceId);
            Objects.requireNonNull(idempotencyKey);
            Objects.requireNonNull(operation);
            if (expectedVersion < 0 || expectedVersion == Long.MAX_VALUE || payload == null)
                throw new IllegalArgumentException("Invalid append request");
            payload = frozenPayload(payload);
            if (!payload.isObject()) throw new IllegalArgumentException("Invalid append request");
        }
        @Override public JsonNode payload() { return payload.deepCopy(); }
    }
    public record Entry(UUID id, long version) {
        public Entry { if (id == null || version < 1) throw new IllegalArgumentException("Invalid entry"); }
    }
    public record HistoryEntry(UUID id, long version, String operation, JsonNode payload, String recordedAt) {
        public HistoryEntry {
            Objects.requireNonNull(id);
            Objects.requireNonNull(operation);
            Objects.requireNonNull(recordedAt);
            payload = frozenPayload(payload);
            if (version < 1) throw new IllegalArgumentException("Invalid history entry");
        }
        @Override public JsonNode payload() { return payload.deepCopy(); }
    }
    public record IntegrityResult(String status, long checked, Long headVersion, Long failedVersion, String reason) {
        public IntegrityResult { Objects.requireNonNull(status); }
    }
    public record SnapshotResource(String resourceId, long version, JsonNode payload) {
        public SnapshotResource { payload = frozenPayload(payload); }
        @Override public JsonNode payload() { return payload.deepCopy(); }
    }
    public record SnapshotContext(String completeness, String consistency, String watermark) {
        public static SnapshotContext unknown() { return new SnapshotContext("UNKNOWN", "UNKNOWN", null); }
    }
    public record PreviewRequest(String resourceType, List<SnapshotResource> resources, SnapshotContext snapshotContext) {
        public PreviewRequest {
            Objects.requireNonNull(resourceType);
            resources = List.copyOf(resources);
            Objects.requireNonNull(snapshotContext);
        }
    }
    public record Difference(String resourceId, String kind, Long observedVersion, Long journalVersion,
                             String operation, String action) {}
    public record ReconciliationReport(List<Difference> differences, int compared, SnapshotContext snapshotContext,
                                       String snapshotAssessment, String snapshotWarning) {
        public ReconciliationReport {
            differences = List.copyOf(differences);
            Objects.requireNonNull(snapshotContext);
            Objects.requireNonNull(snapshotAssessment);
            Objects.requireNonNull(snapshotWarning);
        }
    }
    public record ReviewItem(Difference difference, String guidance) {}
    public record RecoveryReport(int schemaVersion, String generatedAt, String resourceType, int compared,
                                 Map<String, Integer> counts, List<ReviewItem> items, String warning,
                                 SnapshotContext snapshotContext, String snapshotAssessment, String snapshotWarning) {
        public RecoveryReport {
            counts = Map.copyOf(counts);
            items = List.copyOf(items);
            Objects.requireNonNull(resourceType);
            Objects.requireNonNull(generatedAt);
            Objects.requireNonNull(warning);
            Objects.requireNonNull(snapshotContext);
            Objects.requireNonNull(snapshotAssessment);
            Objects.requireNonNull(snapshotWarning);
        }
    }
    public record Checkpoint(int schemaVersion, UUID projectId, String resourceType, String resourceId,
                             long version, String digest) {
        public Checkpoint {
            Objects.requireNonNull(projectId);
            Objects.requireNonNull(resourceType);
            Objects.requireNonNull(resourceId);
            Objects.requireNonNull(digest);
        }
    }
    public record CheckpointComparison(String status, Long headVersion, String integrityStatus) {
        public CheckpointComparison { Objects.requireNonNull(status); Objects.requireNonNull(integrityStatus); }
    }
}
