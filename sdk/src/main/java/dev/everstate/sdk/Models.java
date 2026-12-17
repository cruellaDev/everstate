package dev.everstate.sdk;

import com.fasterxml.jackson.annotation.JsonInclude;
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
    /** {@code checkpoints}: optional caller-held checkpoints (one per resource); null keeps full verification and is not sent. */
    public record PreviewRequest(String resourceType, List<SnapshotResource> resources, SnapshotContext snapshotContext,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) List<Checkpoint> checkpoints) {
        public PreviewRequest {
            Objects.requireNonNull(resourceType);
            resources = List.copyOf(resources);
            Objects.requireNonNull(snapshotContext);
            if (checkpoints != null) checkpoints = List.copyOf(checkpoints);
        }
        public PreviewRequest(String resourceType, List<SnapshotResource> resources, SnapshotContext snapshotContext) {
            this(resourceType, resources, snapshotContext, null);
        }
    }
    /** basis FULL_VERIFICATION (from version 1) or CHECKPOINT_VERIFICATION (from a caller checkpoint). */
    public record ResourceVerification(String resourceId, String basis, long verifiedFromVersion, long verifiedToVersion) {}
    /** Returned only when the request carried checkpoints; basis FULL_VERIFICATION, CHECKPOINT_VERIFICATION or MIXED. */
    public record VerificationCoverage(String basis, long rowsVerified, List<ResourceVerification> resources, String statement) {
        public VerificationCoverage { Objects.requireNonNull(basis); resources = List.copyOf(resources); }
    }
    public record Difference(String resourceId, String kind, Long observedVersion, Long journalVersion,
                             String operation, String action) {}
    public record ReconciliationReport(List<Difference> differences, int compared, SnapshotContext snapshotContext,
                                       String snapshotAssessment, String snapshotWarning, VerificationCoverage verification) {
        public ReconciliationReport {
            differences = List.copyOf(differences);
            Objects.requireNonNull(snapshotContext);
            Objects.requireNonNull(snapshotAssessment);
            Objects.requireNonNull(snapshotWarning);
        }
        public ReconciliationReport(List<Difference> differences, int compared, SnapshotContext snapshotContext,
                                    String snapshotAssessment, String snapshotWarning) {
            this(differences, compared, snapshotContext, snapshotAssessment, snapshotWarning, null);
        }
    }
    public record ReviewItem(Difference difference, String guidance) {}
    public record RecoveryReport(int schemaVersion, String generatedAt, String resourceType, int compared,
                                 Map<String, Integer> counts, List<ReviewItem> items, String warning,
                                 SnapshotContext snapshotContext, String snapshotAssessment, String snapshotWarning,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) VerificationCoverage verification) {
        public RecoveryReport(int schemaVersion, String generatedAt, String resourceType, int compared,
                              Map<String, Integer> counts, List<ReviewItem> items, String warning,
                              SnapshotContext snapshotContext, String snapshotAssessment, String snapshotWarning) {
            this(schemaVersion, generatedAt, resourceType, compared, counts, items, warning, snapshotContext,
                snapshotAssessment, snapshotWarning, null);
        }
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
    /** VALID_SINCE_CHECKPOINT covers verifiedFromVersion..verifiedToVersion only; rows before the checkpoint are not re-hashed. */
    public record CheckpointVerification(String status, long checkpointVersion, Long headVersion, Long verifiedFromVersion,
                                         Long verifiedToVersion, Long failedVersion, String reason) {
        public CheckpointVerification { Objects.requireNonNull(status); }
    }
    public record CheckpointAdvance(CheckpointVerification verification, Checkpoint candidate) {
        public CheckpointAdvance { Objects.requireNonNull(verification); }
    }
    /** anchor null = genesis; targetVersion null = the current head, pinned by the first response. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SegmentRequest(Checkpoint anchor, Long targetVersion) {
        public static SegmentRequest genesis() { return new SegmentRequest(null, null); }
    }
    /**
     * basis SEGMENTED_VERIFICATION: each step verifies its rows in its own snapshot; earlier steps are not re-hashed.
     * The candidate is only a candidate until the caller stores it outside the journal database.
     */
    public record CheckpointSegment(String status, String basis, long anchorVersion, Long targetVersion, Long headVersion,
                                    Long verifiedFromVersion, Long verifiedToVersion, boolean complete, String stopReason,
                                    Long failedVersion, String reason, Checkpoint candidate) {
        public CheckpointSegment { Objects.requireNonNull(status); Objects.requireNonNull(basis); }
        /** The request for the following step, from this step's candidate and the pinned target. */
        public SegmentRequest next() {
            if (complete || candidate == null || !"VALID_SEGMENT".equals(status)) throw new IllegalStateException("No segment to continue");
            return new SegmentRequest(candidate, targetVersion);
        }
    }
}
