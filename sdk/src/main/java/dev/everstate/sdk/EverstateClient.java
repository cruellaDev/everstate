package dev.everstate.sdk;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

public final class EverstateClient implements AutoCloseable {
    private final URI baseUri;
    private final String apiKey;
    private final Duration requestTimeout;
    private final int maxResponseBytes;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
        .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES);

    private EverstateClient(Builder builder) {
        baseUri = builder.baseUri;
        apiKey = builder.apiKey;
        requestTimeout = builder.requestTimeout;
        maxResponseBytes = builder.maxResponseBytes;
        http = HttpClient.newBuilder().connectTimeout(builder.connectTimeout)
            .followRedirects(HttpClient.Redirect.NEVER).build();
    }
    public static Builder builder(URI baseUri, String apiKey) { return new Builder(baseUri, apiKey); }
    @Override public String toString() { return "EverstateClient[credentials=REDACTED]"; }
    @Override public void close() { http.close(); }

    public Models.Entry append(Models.AppendRequest request) {
        return call("POST", "/v1/journal", request, new TypeReference<>() {}, true);
    }
    public List<Models.HistoryEntry> history(String type, String id) { return history(type, id, 0, 100); }
    public List<Models.HistoryEntry> history(String type, String id, long afterVersion, int limit) {
        if (afterVersion < 0 || limit < 1 || limit > 100) throw new IllegalArgumentException("Invalid history bounds");
        return call("GET", resource(type, id) + "?afterVersion=" + afterVersion + "&limit=" + limit,
            null, new TypeReference<>() {}, false);
    }
    public Models.IntegrityResult verify(String type, String id) {
        return call("GET", resource(type, id) + "/integrity", null, new TypeReference<>() {}, false);
    }
    public Models.ReconciliationReport preview(Models.PreviewRequest request) {
        return call("POST", "/v1/journal/reconcile", request, new TypeReference<Models.ReconciliationReport>() {}, false,
            report -> covers(request, report.verification()));
    }
    public Models.RecoveryReport report(Models.PreviewRequest request) {
        return call("POST", "/v1/journal/reconcile/report", request, new TypeReference<Models.RecoveryReport>() {}, false,
            report -> covers(request, report.verification()));
    }
    /** A request with checkpoints must get coverage that starts each of those resources at its checkpoint. */
    private static boolean covers(Models.PreviewRequest request, Models.VerificationCoverage coverage) {
        if (request.checkpoints() == null) return true;
        return coverage != null && request.checkpoints().stream().allMatch(coverage::coversFrom);
    }
    /** A returned candidate must name the requested resource, and the anchor's project when there is one. */
    private static boolean forResource(Models.Checkpoint candidate, String type, String id, Models.Checkpoint anchor) {
        return candidate == null || (candidate.resourceType().equals(type) && candidate.resourceId().equals(id) &&
            (anchor == null || anchor.projectId().equals(candidate.projectId())));
    }
    public String downloadReport(Models.PreviewRequest request) {
        Models.RecoveryReport report = report(request);
        try { return mapper.writeValueAsString(report); }
        catch (Exception failure) { throw failure(false, 0, null, null, SdkException.Category.INVALID_RESPONSE); }
    }
    public Models.Checkpoint exportCheckpoint(String type, String id) {
        return call("GET", resource(type, id) + "/checkpoint", null, new TypeReference<>() {}, false);
    }
    public Models.CheckpointComparison compareCheckpoint(Models.Checkpoint checkpoint) {
        return call("POST", resource(checkpoint.resourceType(), checkpoint.resourceId()) + "/checkpoint/compare",
            checkpoint, new TypeReference<>() {}, false);
    }
    /** Suffix verification from a checkpoint the caller keeps outside the journal database (ADR 0003). */
    public Models.CheckpointVerification verifyCheckpoint(Models.Checkpoint checkpoint) {
        return call("POST", resource(checkpoint.resourceType(), checkpoint.resourceId()) + "/checkpoint/verify",
            checkpoint, new TypeReference<Models.CheckpointVerification>() {}, false,
            result -> result.checkpointVersion() == checkpoint.version());
    }
    /** A candidate at the current head; it becomes trusted only once the caller stores it outside the journal database. */
    public Models.CheckpointAdvance advanceCheckpoint(Models.Checkpoint checkpoint) {
        return call("POST", resource(checkpoint.resourceType(), checkpoint.resourceId()) + "/checkpoint/advance",
            checkpoint, new TypeReference<Models.CheckpointAdvance>() {}, false,
            result -> result.verification().checkpointVersion() == checkpoint.version() &&
                forResource(result.candidate(), checkpoint.resourceType(), checkpoint.resourceId(), checkpoint));
    }
    /**
     * One step of segmented verification. Start with {@link Models.SegmentRequest#genesis()} or a kept checkpoint; while the
     * result is not complete, store its candidate externally and call again with {@link Models.CheckpointSegment#next()}.
     */
    public Models.CheckpointSegment segmentCheckpoint(String type, String id, Models.SegmentRequest request) {
        Objects.requireNonNull(request);
        var anchor = request.anchor();
        if (anchor != null && !(anchor.resourceType().equals(type) && anchor.resourceId().equals(id)))
            throw new IllegalArgumentException("Anchor belongs to another resource");
        // The response must answer this request: same anchor, the pinned target unchanged, a candidate for this resource.
        return call("POST", resource(type, id) + "/checkpoint/segment", request, new TypeReference<Models.CheckpointSegment>() {}, false,
            result -> "SEGMENTED_VERIFICATION".equals(result.basis()) &&
                result.anchorVersion() == (anchor == null ? 0 : anchor.version()) &&
                (request.targetVersion() == null || result.targetVersion() == null || request.targetVersion().equals(result.targetVersion())) &&
                forResource(result.candidate(), type, id, anchor) &&
                // A candidate at the anchor version is the anchor row re-verified: it must carry the anchor's digest.
                (anchor == null || result.candidate() == null || result.candidate().version() != anchor.version() ||
                    anchor.digest().equals(result.candidate().digest())));
    }
    private String resource(String type, String id) { return "/v1/journal/" + segment(type) + "/" + segment(id); }
    /**
     * Percent-encodes every byte except letters, digits, '-', '_' and '~'. '.' is encoded too, so an id such as "." or ".."
     * is never sent as a dot segment that a client library or proxy could normalise; '/', '\\' and ';' stay inside the
     * segment (TD-23).
     */
    private static String segment(String value) {
        Objects.requireNonNull(value);
        if (value.isBlank() || value.length() > 256)
            throw new IllegalArgumentException("Invalid resource path");
        StringBuilder encoded = new StringBuilder();
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            if (character == 0 || Character.isLowSurrogate(character) ||
                (Character.isHighSurrogate(character) && (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(++index)))))
                throw new IllegalArgumentException("Invalid resource path");
        }
        for (byte valueByte : value.getBytes(StandardCharsets.UTF_8)) {
            int unsigned = valueByte & 255;
            if ((unsigned >= 'a' && unsigned <= 'z') || (unsigned >= 'A' && unsigned <= 'Z') ||
                (unsigned >= '0' && unsigned <= '9') || unsigned == '-' || unsigned == '_' || unsigned == '~')
                encoded.append((char) unsigned);
            else encoded.append('%').append(Character.toUpperCase(Character.forDigit(unsigned >> 4, 16)))
                .append(Character.toUpperCase(Character.forDigit(unsigned & 15, 16)));
        }
        return encoded.toString();
    }
    private <Result> Result call(String method, String path, Object body, TypeReference<Result> resultType, boolean append) {
        return call(method, path, body, resultType, append, result -> true);
    }
    private <Result> Result call(String method, String path, Object body, TypeReference<Result> resultType, boolean append,
                                 java.util.function.Predicate<Result> answers) {
        HttpRequest request;
        try {
            byte[] bytes = body == null ? new byte[0] : mapper.writeValueAsBytes(body);
            request = HttpRequest.newBuilder(URI.create(baseUri.toASCIIString() + path)).timeout(requestTimeout)
                .header("Authorization", "Bearer " + apiKey).header("Accept", "application/json, application/problem+json")
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(bytes)).build();
        } catch (Exception invalid) {
            throw new SdkException(SdkException.Category.REQUEST_FAILED, 0, null, null);
        }
        HttpResponse<byte[]> response;
        ResponseState received = new ResponseState();
        CompletableFuture<HttpResponse<byte[]>> pending = null;
        try {
            pending = http.sendAsync(request, information -> {
                received.status = information.statusCode();
                received.retryAfter = safe(information.headers().firstValue("Retry-After").orElse(null));
                return new LimitedBody(maxResponseBytes, received);
            });
            response = pending.get(requestTimeout.toNanos(), TimeUnit.NANOSECONDS);
        }
        catch (InterruptedException interrupted) {
            if (pending != null) pending.cancel(true);
            Thread.currentThread().interrupt();
            throw failure(append, received.status, null, received.retryAfter, SdkException.Category.TRANSPORT_FAILURE);
        } catch (Exception transport) {
            if (pending != null) pending.cancel(true);
            throw failure(append, received.status, null, received.retryAfter,
                received.oversized ? SdkException.Category.INVALID_RESPONSE : SdkException.Category.TRANSPORT_FAILURE);
        }
        int status = response.statusCode();
        String retryAfter = safe(response.headers().firstValue("Retry-After").orElse(null));
        if (status < 200 || status >= 300) {
            String code = null;
            String reason = null;
            try {
                JsonNode problem = mapper.readTree(response.body());
                if (problem != null && problem.path("code").isTextual()) code = safe(problem.path("code").textValue());
                if (problem != null && problem.path("reason").isTextual()) reason = safe(problem.path("reason").textValue());
            } catch (Exception ignored) { }
            SdkException.Category category = switch (code == null ? "" : code) {
                case "VERSION_CONFLICT" -> SdkException.Category.VERSION_CONFLICT;
                case "IDEMPOTENCY_CONFLICT" -> SdkException.Category.IDEMPOTENCY_CONFLICT;
                case "JOURNAL_UNVERIFIED" -> SdkException.Category.JOURNAL_INTEGRITY_FAILURE;
                case "VERIFICATION_LIMIT_EXCEEDED" -> SdkException.Category.VERIFICATION_LIMIT_EXCEEDED;
                default -> status >= 500 || status == 429 ? SdkException.Category.SERVICE_UNAVAILABLE : SdkException.Category.REQUEST_FAILED;
            };
            if (append && status >= 500) throw failure(true, status, code, retryAfter, category);
            throw new SdkException(category, status, code, retryAfter, reason);
        }
        try {
            Result result = mapper.readValue(response.body(), resultType);
            if (result == null || !answers.test(result)) throw new IllegalArgumentException();
            return result;
        } catch (Exception invalid) {
            throw failure(append, status, null, retryAfter, SdkException.Category.INVALID_RESPONSE);
        }
    }
    private String safe(String value) {
        return value == null || value.length() > 256 || value.contains(apiKey) || value.chars().anyMatch(Character::isISOControl) ? null : value;
    }
    private static SdkException failure(boolean unknown, int status, String code, String retryAfter, SdkException.Category category) {
        return new SdkException(unknown ? SdkException.Category.UNKNOWN_OUTCOME : category, status, code, retryAfter);
    }
    public static final class Builder {
        private final URI baseUri;
        private final String apiKey;
        private Duration connectTimeout = Duration.ofSeconds(5);
        private Duration requestTimeout = Duration.ofSeconds(30);
        private int maxResponseBytes = 1024 * 1024;
        private Builder(URI uri, String key) {
            if (uri == null || uri.getHost() == null || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) ||
                uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null ||
                !(uri.getRawPath().isEmpty() || uri.getRawPath().equals("/")))
                throw new IllegalArgumentException("Base URI must be an HTTP(S) origin without credentials");
            if (key == null || key.isBlank() || key.chars().anyMatch(character -> character < 33 || character > 126))
                throw new IllegalArgumentException("Invalid API credential");
            baseUri = URI.create(uri.getScheme() + "://" + uri.getRawAuthority());
            apiKey = key;
        }
        public Builder connectTimeout(Duration value) { connectTimeout = positive(value); return this; }
        public Builder requestTimeout(Duration value) { requestTimeout = positive(value); return this; }
        public Builder maxResponseBytes(int value) {
            if (value < 1 || value > 64 * 1024 * 1024) throw new IllegalArgumentException("Invalid response bound");
            maxResponseBytes = value; return this;
        }
        public EverstateClient build() { return new EverstateClient(this); }
        @Override public String toString() { return "EverstateClient.Builder[credentials=REDACTED]"; }
        private static Duration positive(Duration value) {
            if (value == null || value.isZero() || value.isNegative()) throw new IllegalArgumentException("Timeout must be positive");
            try { value.toNanos(); }
            catch (ArithmeticException invalid) { throw new IllegalArgumentException("Timeout is too large"); }
            return value;
        }
    }
    private static final class ResponseState {
        private volatile int status;
        private volatile String retryAfter;
        private volatile boolean oversized;
    }
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final CompletableFuture<byte[]> result = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final int limit;
        private final ResponseState received;
        private Flow.Subscription subscription;
        private LimitedBody(int limit, ResponseState received) { this.limit = limit; this.received = received; }
        @Override public CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if (buffer.remaining() > limit - bytes.size()) {
                    received.oversized = true;
                    subscription.cancel();
                    result.completeExceptionally(new IllegalStateException("Response bound exceeded"));
                    return;
                }
                byte[] chunk = new byte[buffer.remaining()];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { result.completeExceptionally(new IllegalStateException("Response unavailable")); }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
