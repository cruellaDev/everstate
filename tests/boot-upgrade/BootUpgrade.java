package dev.everstate.upgrade;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.everstate.sdk.EverstateClient;
import dev.everstate.sdk.Models;
import dev.everstate.sdk.SdkException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

public final class BootUpgrade {
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private static final URI ENDPOINT = URI.create(required("EVERSTATE_URL"));
    private static final String KEY = required("EVERSTATE_API_KEY");
    private static final String PRECISE = "1234567890.123456789012345678901234567890123456789";
    private static final String EXPANDED_APPEND = "{\"resourceType\":\"legacy-expanded\",\"resourceId\":\"one\",\"expectedVersion\":0,\"idempotencyKey\":\"upgrade-expanded\",\"operation\":\"REGISTERED\",\"payload\":{\"n\":1e300}}";

    public static void main(String[] arguments) throws Exception {
        Path evidence = Path.of(arguments[1]);
        try (var client = EverstateClient.builder(ENDPOINT, KEY).requestTimeout(Duration.ofSeconds(10)).build();
             var transport = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()) {
            switch (arguments[0]) {
                case "seed" -> seed(client, transport, evidence);
                case "verify" -> verify(client, transport, evidence);
                case "seed-expanded" -> seedExpanded(client, transport, evidence);
                case "verify-expanded" -> verifyExpanded(client, transport, evidence);
                case "append" -> extend(client, evidence);
                default -> throw new IllegalArgumentException("Unknown fixture stage");
            }
        }
    }

    private static List<Models.AppendRequest> commands() throws Exception {
        return List.of(
            command("installation", "설치😀", 0, "registered", "REGISTERED", "ACTIVE", "original"),
            command("installation", "설치😀", 1, "fingerprint", "FINGERPRINT_CHANGED", "ACTIVE", "changed"),
            command("installation", "설치😀", 2, "revoked", "REVOKED", "REVOKED", "changed"),
            command("installation", "missing", 0, "missing", "REGISTERED", "ACTIVE", "second"),
            command("execution", "job", 0, "start", "STARTED", "STARTED", "synthetic-key"),
            command("execution", "job", 1, "complete", "COMPLETED", "COMPLETED", "synthetic-receipt"));
    }

    private static Models.AppendRequest command(String type, String id, long version, String key,
                                                String operation, String status, String evidence) throws Exception {
        var payload = JSON.readTree("{\"status\":\"" + status + "\",\"evidence\":\"" + evidence
            + "\",\"precise\":" + PRECISE + ",\"unicode\":\"상태😀\",\"nested\":[null,true,1.00,{\"large\":9007199254740993}]}");
        return new Models.AppendRequest(type, id, version, "upgrade-" + key, operation, payload);
    }

    private static void seed(EverstateClient client, HttpClient transport, Path evidence) throws Exception {
        var entries = new ArrayList<Models.Entry>();
        for (var command : commands()) entries.add(client.append(command));
        var checkpoint = client.exportCheckpoint("installation", "설치😀");
        Files.writeString(evidence.resolve("old-checkpoint.json"), JSON.writeValueAsString(checkpoint));
        var state = JSON.createObjectNode();
        state.set("entries", JSON.valueToTree(entries));
        state.set("protocol", protocol(transport));
        Files.writeString(evidence.resolve("old-state.json"), JSON.writeValueAsString(state));
        verify(client, transport, evidence);
        System.out.println("Old packaged server seeded six entries; independent checkpoint and protocol reference captured.");
    }

    private static void verify(EverstateClient client, HttpClient transport, Path evidence) throws Exception {
        var state = JSON.readTree(Files.readString(evidence.resolve("old-state.json")));
        var commands = commands();
        for (int index = 0; index < commands.size(); index++) {
            var replay = client.append(commands.get(index));
            check(replay.equals(JSON.treeToValue(state.path("entries").get(index), Models.Entry.class)), "Same-request retry changed entry identity/version");
        }
        check(client.history("installation", "설치😀").size() == 3, "Prior installation history changed");
        check(client.history("installation", "missing").size() == 1, "Prior missing installation history changed");
        check(client.history("execution", "job").size() == 2, "Prior execution history changed");
        for (var resource : List.of(List.of("installation", "설치😀"), List.of("installation", "missing"), List.of("execution", "job")))
            check("VALID".equals(client.verify(resource.get(0), resource.get(1)).status()), "Persisted digest chain invalid");
        var payload = client.history("installation", "설치😀").getFirst().payload();
        check(payload.path("precise").decimalValue().equals(new java.math.BigDecimal(PRECISE)), "Exact persisted decimal changed");
        check("상태😀".equals(payload.path("unicode").asText()), "Persisted Unicode changed");
        var checkpoint = JSON.readValue(Files.readString(evidence.resolve("old-checkpoint.json")), Models.Checkpoint.class);
        check("MATCH".equals(client.compareCheckpoint(checkpoint).status()), "Independent old checkpoint no longer matches");
        check(checkpoint.equals(client.exportCheckpoint("installation", "설치😀")), "Old checkpoint digest/export changed");
        check(state.path("protocol").equals(protocol(transport)), "HTTP status/header/JSON compatibility changed");
        expectCode("VERSION_CONFLICT", () -> client.append(command("installation", "설치😀", 0, "stale", "REGISTERED", "ACTIVE", "old")));
        expectCode("IDEMPOTENCY_CONFLICT", () -> client.append(command("installation", "설치😀", 0, "registered", "REGISTERED", "ACTIVE", "different")));
        System.out.println("Existing IDs, decimals, Unicode, digest chains, checkpoint, idempotency and protocol reference verified.");
    }

    private static void extend(EverstateClient client, Path evidence) throws Exception {
        var oldCheckpoint = JSON.readValue(Files.readString(evidence.resolve("old-checkpoint.json")), Models.Checkpoint.class);
        var next = command("installation", "설치😀", 3, "post-upgrade", "CORRECTION_RECORDED", "REVOKED", "upgrade-review-only");
        var appended = client.append(next);
        check(appended.version() == 4, "New append did not extend prior resource version");
        check(appended.equals(client.append(next)), "New append manual retry changed identity");
        check(client.history("installation", "설치😀").size() == 4, "New append duplicated or replaced prior rows");
        check("MATCH_EXTENDED".equals(client.compareCheckpoint(oldCheckpoint).status()), "Old independent checkpoint does not match extended chain");
        check("VALID".equals(client.verify("installation", "설치😀").status()), "Extended old digest chain invalid");
        check("VALID".equals(client.verify("installation", "missing").status()), "Untouched installation chain invalid");
        check("VALID".equals(client.verify("execution", "job").status()), "Untouched execution chain invalid");
        if (Files.exists(evidence.resolve("expanded-entry.json"))) {
            check("VALID".equals(client.verify("legacy-expanded", "one").status()), "Untouched expanded JSONB chain invalid");
            var expandedCheckpoint = JSON.readValue(Files.readString(evidence.resolve("expanded-checkpoint.json")), Models.Checkpoint.class);
            check("MATCH".equals(client.compareCheckpoint(expandedCheckpoint).status()), "Untouched expanded JSONB checkpoint changed");
        }
        System.out.println("Candidate appended version four, retained revocation and verified every persisted chain.");
    }

    private static void seedExpanded(EverstateClient client, HttpClient transport, Path evidence) throws Exception {
        var observed = JSON.createObjectNode();
        record(observed, "expanded-append", transport, "POST", "/v1/journal", EXPANDED_APPEND, KEY, 200, null);
        var entry = JSON.treeToValue(observed.path("expanded-append").path("body"), Models.Entry.class);
        var checkpoint = client.exportCheckpoint("legacy-expanded", "one");
        check(entry.version() == 1 && checkpoint.version() == 1, "Old expanded JSONB seed has unexpected version");
        Files.writeString(evidence.resolve("expanded-entry.json"), JSON.writeValueAsString(entry));
        Files.writeString(evidence.resolve("expanded-checkpoint.json"), JSON.writeValueAsString(checkpoint));
        System.out.println("Old server persisted compact 1e300; independent entry/checkpoint captured without invoking its known-broken history/reconciliation readers.");
    }

    private static void verifyExpanded(EverstateClient client, HttpClient transport, Path evidence) throws Exception {
        var original = JSON.readValue(Files.readString(evidence.resolve("expanded-entry.json")), Models.Entry.class);
        var checkpoint = JSON.readValue(Files.readString(evidence.resolve("expanded-checkpoint.json")), Models.Checkpoint.class);
        var history = client.history("legacy-expanded", "one");
        check(history.size() == 1 && original.id().equals(history.getFirst().id())
            && original.version() == history.getFirst().version(), "Old expanded JSONB history identity changed");
        var number = history.getFirst().payload().path("n");
        check(number.isNumber() && number.decimalValue().compareTo(new java.math.BigDecimal("1e300")) == 0,
            "Old expanded JSONB value lost precision");
        check("VALID".equals(client.verify("legacy-expanded", "one").status()), "Old expanded JSONB digest invalid");
        check("MATCH".equals(client.compareCheckpoint(checkpoint).status()), "Independent expanded JSONB checkpoint no longer matches");
        check(checkpoint.equals(client.exportCheckpoint("legacy-expanded", "one")), "Expanded JSONB checkpoint export changed");
        var observed = JSON.createObjectNode();
        record(observed, "expanded-retry", transport, "POST", "/v1/journal", EXPANDED_APPEND, KEY, 200, null);
        check(original.equals(JSON.treeToValue(observed.path("expanded-retry").path("body"), Models.Entry.class)),
            "Compact original expanded JSONB retry changed entry identity/version");
        String snapshot = "{\"resourceType\":\"legacy-expanded\",\"resources\":[{\"resourceId\":\"one\",\"version\":1,\"payload\":{\"n\":1e300}}],\"snapshotContext\":{\"completeness\":\"COMPLETE\",\"consistency\":\"QUIESCED\"}}";
        record(observed, "expanded-preview", transport, "POST", "/v1/journal/reconcile", snapshot, KEY, 200, null);
        record(observed, "expanded-report", transport, "POST", "/v1/journal/reconcile/report", snapshot, KEY, 200, null);
        var preview = observed.path("expanded-preview").path("body");
        var report = observed.path("expanded-report").path("body");
        check(preview.path("differences").isArray() && preview.path("differences").isEmpty()
            && preview.path("compared").asInt() == 1 && "CALLER_ASSERTED".equals(preview.path("snapshotAssessment").asText()),
            "Compact old expanded JSONB snapshot does not reconcile exactly");
        check(report.path("schemaVersion").asInt() == 2 && report.path("items").isArray() && report.path("items").isEmpty()
            && report.path("counts").isObject() && report.path("counts").isEmpty() && report.path("compared").asInt() == 1,
            "Compact old expanded JSONB report has unexpected differences");
        check(client.history("legacy-expanded", "one").size() == 1, "Expanded JSONB manual retry duplicated history");
        System.out.println("Candidate repaired old 301-digit JSONB reads: exact 1e300 history/identity, VALID digest, independent checkpoint MATCH, identical compact retry and zero-difference preview/report. This repair is additional coverage, not old-wire parity.");
    }

    private static ObjectNode protocol(HttpClient transport) throws Exception {
        var observed = JSON.createObjectNode();
        record(observed, "history", transport, "GET", "/v1/journal/installation/%EC%84%A4%EC%B9%98%F0%9F%98%80", null, KEY, 200, null);
        record(observed, "integrity", transport, "GET", "/v1/journal/execution/job/integrity", null, KEY, 200, null);
        record(observed, "checkpoint", transport, "GET", "/v1/journal/installation/%EC%84%A4%EC%B9%98%F0%9F%98%80/checkpoint", null, KEY, 200, null);
        record(observed, "live", transport, "GET", "/health/live", null, null, 200, null);
        record(observed, "ready", transport, "GET", "/health/ready", null, null, 200, null);
        record(observed, "anonymous", transport, "POST", "/v1/journal", "{", null, 401, "UNAUTHORIZED");
        record(observed, "invalid-key", transport, "GET", "/v1/journal/installation/missing", null, "invalid", 401, "UNAUTHORIZED");
        record(observed, "revoked-key", transport, "GET", "/v1/journal/installation/missing", null, required("EVERSTATE_REVOKED_KEY"), 401, "UNAUTHORIZED");
        record(observed, "other-tenant", transport, "GET", "/v1/journal/installation/missing", null, required("EVERSTATE_OTHER_KEY"), 200, null);
        check(observed.path("other-tenant").path("body").isEmpty(), "Other tenant received history");
        record(observed, "malformed", transport, "POST", "/v1/journal", "{", KEY, 400, "INVALID_REQUEST");
        record(observed, "version-conflict", transport, "POST", "/v1/journal", JSON.writeValueAsString(
            command("installation", "설치😀", 0, "stale", "REGISTERED", "ACTIVE", "old")), KEY, 409, "VERSION_CONFLICT");
        record(observed, "idempotency-conflict", transport, "POST", "/v1/journal", JSON.writeValueAsString(
            command("installation", "설치😀", 0, "registered", "REGISTERED", "ACTIVE", "different")), KEY, 409, "IDEMPOTENCY_CONFLICT");
        record(observed, "method", transport, "PUT", "/v1/journal", null, KEY, 405, "METHOD_NOT_ALLOWED");
        record(observed, "snapshot-null", transport, "POST", "/v1/journal/reconcile", "{\"resourceType\":\"installation\",\"resources\":[],\"snapshotContext\":null}", KEY, 400, "INVALID_REQUEST");
        record(observed, "snapshot-ordinal", transport, "POST", "/v1/journal/reconcile", "{\"resourceType\":\"installation\",\"resources\":[],\"snapshotContext\":{\"completeness\":1,\"consistency\":1}}", KEY, 400, "INVALID_REQUEST");
        String preview = JSON.writeValueAsString(new Models.PreviewRequest("installation", List.of(
            new Models.SnapshotResource("설치😀", 1, commands().getFirst().payload())), new Models.SnapshotContext("COMPLETE", "QUIESCED", null)));
        record(observed, "preview", transport, "POST", "/v1/journal/reconcile", preview, KEY, 200, null);
        record(observed, "report", transport, "POST", "/v1/journal/reconcile/report", preview, KEY, 200, null);
        check(observed.path("report").path("body").path("counts").path("MISSING_FROM_SNAPSHOT").asInt() == 1, "Missing installation classification changed");
        check(observed.path("report").path("body").path("counts").path("REVOKED_OR_DELETED_PRESENT").asInt() == 1, "Revoked installation classification changed");
        String unknown = "{\"resourceType\":\"installation\",\"resources\":[]}";
        record(observed, "unknown-snapshot", transport, "POST", "/v1/journal/reconcile", unknown, KEY, 200, null);
        check("INCONCLUSIVE".equals(observed.path("unknown-snapshot").path("body").path("snapshotAssessment").asText()), "UNKNOWN default lost");
        return observed;
    }

    private static void record(ObjectNode observed, String name, HttpClient transport, String method, String path,
                               String body, String key, int status, String code) throws Exception {
        var request = HttpRequest.newBuilder(ENDPOINT.resolve(path)).timeout(Duration.ofSeconds(10))
            .header("Accept", "application/json, application/problem+json").header("Content-Type", "application/json");
        if (key != null) request.header("Authorization", "Bearer " + key);
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        var response = transport.send(request.build(), HttpResponse.BodyHandlers.ofString());
        check(response.statusCode() == status, "Unexpected status for " + name);
        var result = JSON.createObjectNode().put("status", status);
        var headers = result.putObject("headers");
        for (String header : List.of("Content-Type", "Cache-Control", "X-Content-Type-Options", "X-Frame-Options", "Referrer-Policy", "Content-Security-Policy", "WWW-Authenticate", "Content-Disposition", "Allow"))
            headers.put(header, response.headers().firstValue(header).orElse(""));
        check("no-store".equals(headers.path("Cache-Control").asText()), "Security cache header missing for " + name);
        check("nosniff".equals(headers.path("X-Content-Type-Options").asText()), "Security content header missing for " + name);
        check(headers.path("Content-Type").asText().startsWith(status >= 400 ? "application/problem+json" : "application/json"), "JSON content type changed for " + name);
        var parsed = JSON.readTree(response.body());
        if (parsed instanceof ObjectNode object) object.remove("generatedAt");
        if (code != null) check(code.equals(parsed.path("code").asText()), "Error code changed for " + name);
        result.set("body", parsed);
        observed.set(name, result);
    }

    private static void expectCode(String expected, Action action) throws Exception {
        try { action.run(); throw new AssertionError("Expected conflict"); }
        catch (SdkException conflict) {
            check(conflict.statusCode() == 409 && expected.equals(conflict.code()), "Conflict status/code changed");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static String required(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing fixture environment");
        return value;
    }

    private interface Action { void run() throws Exception; }
}
