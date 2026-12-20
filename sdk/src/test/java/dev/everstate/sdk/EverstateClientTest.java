package dev.everstate.sdk;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.nio.file.Files;
import java.security.KeyStore;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import com.sun.net.httpserver.HttpsServer;
import com.sun.net.httpserver.HttpsConfigurator;
import static org.junit.jupiter.api.Assertions.*;

class EverstateClientTest {
    private HttpServer server;
    private java.util.concurrent.ExecutorService executor;
    private final CopyOnWriteArrayList<String> requests = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile String response;
    private volatile long delay;
    private volatile long bodyDelay;
    private volatile boolean trickle;
    private volatile boolean disconnect;
    private volatile String retryAfter;
    private final String key = "sdk-secret-DO-NOT-LOG";
    private final String entry = "{\"id\":\"" + UUID.randomUUID() + "\",\"version\":1}";
    @BeforeEach void start() throws Exception {
        response = entry;
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        executor = Executors.newVirtualThreadPerTaskExecutor();
        server.setExecutor(executor);
        server.createContext("/", exchange -> {
            requests.add(exchange.getRequestURI() + " " + new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            assertEquals("Bearer " + key, exchange.getRequestHeaders().getFirst("Authorization"));
            if (disconnect) { exchange.close(); return; }
            try { Thread.sleep(delay); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            if (retryAfter != null) exchange.getResponseHeaders().set("Retry-After", retryAfter);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try { Thread.sleep(bodyDelay); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            try (var output = exchange.getResponseBody()) {
                if (!trickle) output.write(bytes);
                else for (byte value : bytes) {
                    output.write(value);
                    output.flush();
                    try { Thread.sleep(40); } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
                }
            }
        });
        server.start();
    }
    @AfterEach void stop() { server.stop(0); executor.shutdownNow(); }
    private URI uri() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort()); }
    private Models.AppendRequest request() throws Exception {
        return new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", new ObjectMapper().readTree("{\"active\":true}"));
    }
    @Test void appendAndManualRetryUseFrozenRequest() throws Exception {
        ObjectNode payload = new ObjectMapper().createObjectNode().put("active", true);
        var request = new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", payload);
        payload.put("active", false);
        ((ObjectNode) request.payload()).put("active", false);
        try (var client = EverstateClient.builder(uri(), key).build()) {
            assertEquals(1, client.append(request).version());
            client.append(request);
        }
        assertEquals(2, requests.size());
        assertEquals(requests.get(0), requests.get(1));
        assertTrue(requests.getFirst().contains("\"active\":true"));
    }
    @Test void binaryPayloadBackingArraysCannotChangeManualRetry() throws Exception {
        byte[] receipt = {1, 2, 3};
        ObjectNode payload = new ObjectMapper().createObjectNode().put("receipt", receipt);
        var request = new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", payload);
        try (var client = EverstateClient.builder(uri(), key).build()) {
            client.append(request);
            receipt[0] = 9;
            request.payload().get("receipt").binaryValue()[1] = 8;
            client.append(request);
        }
        assertEquals(requests.get(0), requests.get(1));
        assertTrue(requests.getFirst().contains("\"receipt\":\"AQID\""));
    }
    @Test void pojoPayloadReferencesCannotChangeManualRetry() throws Exception {
        var receipt = new java.util.ArrayList<>(java.util.List.of("original"));
        ObjectNode payload = new ObjectMapper().createObjectNode().putPOJO("receipt", receipt);
        var request = new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", payload);
        try (var client = EverstateClient.builder(uri(), key).build()) {
            client.append(request);
            receipt.add("mutated");
            JsonNode exposed = request.payload().get("receipt");
            if (exposed.isArray()) ((com.fasterxml.jackson.databind.node.ArrayNode) exposed).add("accessor mutation");
            client.append(request);
        }
        assertEquals(requests.get(0), requests.get(1));
        assertTrue(requests.getFirst().contains("\"receipt\":[\"original\"]"));
    }
    @Test void customTreeCopyImplementationCannotChangeManualRetry() throws Exception {
        class RetainingObjectNode extends ObjectNode {
            RetainingObjectNode() { super(com.fasterxml.jackson.databind.node.JsonNodeFactory.instance); }
            @Override public ObjectNode deepCopy() { return this; }
        }
        var payload = new RetainingObjectNode();
        payload.put("active", true);
        var request = new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", payload);
        try (var client = EverstateClient.builder(uri(), key).build()) {
            client.append(request);
            payload.put("active", false);
            ((ObjectNode) request.payload()).put("active", false);
            client.append(request);
        }
        assertEquals(requests.get(0), requests.get(1));
    }
    @Test void frozenJsonRetainsArbitraryPrecisionNumbers() throws Exception {
        var decimal = new java.math.BigDecimal("12345678901234567890.1234567890123456789");
        var integer = new java.math.BigInteger("1234567890123456789012345678901234567890");
        ObjectNode payload = new ObjectMapper().createObjectNode().put("decimal", decimal).put("integer", integer);
        var request = new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", payload);
        assertEquals(0, decimal.compareTo(request.payload().get("decimal").decimalValue()));
        assertEquals(integer, request.payload().get("integer").bigIntegerValue());
        try (var client = EverstateClient.builder(uri(), key).build()) { client.append(request); }
        assertTrue(requests.getFirst().contains(decimal.toPlainString()));
        assertTrue(requests.getFirst().contains(integer.toString()));
    }
    @Test void unsupportedPayloadSerializationNeverExposesOriginalFailure() {
        ObjectNode payload = new ObjectMapper().createObjectNode().putPOJO("receipt", new Object() {
            public String getValue() { throw new IllegalStateException(key); }
        });
        var failure = assertThrows(IllegalArgumentException.class,
            () -> new Models.AppendRequest("installation", "id", 0, "stable-key", "REGISTERED", payload));
        assertEquals("Payload cannot be represented as JSON", failure.getMessage());
        assertNull(failure.getCause());
        assertFalse(failure.toString().contains(key));
    }
    @Test void futureCodeAndRetryAfterPreservedWithoutBodyLeak() throws Exception {
        status = 429;
        retryAfter = "120";
        response = "{\"code\":\"FUTURE_CODE\",\"detail\":\"" + key + "\"}";
        try (var client = EverstateClient.builder(uri(), key).build()) {
            var failure = assertThrows(SdkException.class, () -> client.append(request()));
            assertEquals("FUTURE_CODE", failure.code());
            assertEquals("120", failure.retryAfter());
            assertEquals(429, failure.statusCode());
            assertFalse(failure.toString().contains(key));
            assertNull(failure.getCause());
            assertEquals(1, requests.size());
        }
    }
    @Test void conflictCategories() throws Exception {
        status = 409;
        for (var code : new String[]{"VERSION_CONFLICT", "IDEMPOTENCY_CONFLICT", "JOURNAL_UNVERIFIED", "VERIFICATION_LIMIT_EXCEEDED"}) {
            response = "{\"code\":\"" + code + "\"}";
            try (var client = EverstateClient.builder(uri(), key).build()) {
                var failure = assertThrows(SdkException.class, () -> client.append(request()));
                assertEquals(code, failure.code());
                assertNotEquals(SdkException.Category.UNKNOWN_OUTCOME, failure.category());
                assertNotEquals(SdkException.Category.REQUEST_FAILED, failure.category());
            }
        }
    }
    @Test void proxyFailureIsUnknownForAppend() throws Exception {
        status = 502;
        response = "<html>" + key + "</html>";
        try (var client = EverstateClient.builder(uri(), key).build()) {
            var failure = assertThrows(SdkException.class, () -> client.append(request()));
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME, failure.category());
            assertEquals(502, failure.statusCode());
            assertFalse(failure.toString().contains(key));
        }
    }
    @Test void malformedSuccessIsUnknownForAppend() throws Exception {
        for (String body : new String[]{"not-json", "{}", "null", entry + " {}", "[]"}) {
            response = body;
            try (var client = EverstateClient.builder(uri(), key).build()) {
                assertEquals(SdkException.Category.UNKNOWN_OUTCOME,
                    assertThrows(SdkException.class, () -> client.append(request())).category());
            }
        }
    }
    @Test void oversizedResponseIsBoundedUnknown() throws Exception {
        response = "x".repeat(1024);
        try (var client = EverstateClient.builder(uri(), key).maxResponseBytes(32).build()) {
            var failure = assertThrows(SdkException.class, () -> client.append(request()));
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME, failure.category());
            assertEquals(200, failure.statusCode());
        }
    }
    @Test void timeoutAndDisconnectDoNotAssumeCommit() throws Exception {
        delay = 1500;
        try (var client = EverstateClient.builder(uri(), key).requestTimeout(Duration.ofMillis(200)).build()) {
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME,
                assertThrows(SdkException.class, () -> client.append(request())).category());
        }
        delay = 0;
        disconnect = true;
        try (var client = EverstateClient.builder(uri(), key).build()) {
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME,
                assertThrows(SdkException.class, () -> client.append(request())).category());
        }
    }
    @Test void escapedPathAndFutureResponseFields() {
        response = "{\"status\":\"FUTURE_STATUS\",\"checked\":0,\"headVersion\":null,\"failedVersion\":null,\"reason\":null,\"future\":true}";
        try (var client = EverstateClient.builder(uri(), key).build()) {
            assertEquals("FUTURE_STATUS", client.verify("type +", "한/국").status());
            // Opaque ids (TD-23): dot segments, separators and ';' stay inside their segment.
            client.verify(".", "..");
            client.verify("a;b", "c\\d/../e");
        }
        assertTrue(requests.get(0).startsWith("/v1/journal/type%20%2B/%ED%95%9C%2F%EA%B5%AD/integrity"));
        assertTrue(requests.get(1).startsWith("/v1/journal/%2E/%2E%2E/integrity "), requests.get(1));
        assertTrue(requests.get(2).startsWith("/v1/journal/a%3Bb/c%5Cd%2F%2E%2E%2Fe/integrity "), requests.get(2));
    }
    @Test void invalidOriginAndUnicodeNeverLeakCredentials() {
        for (String invalid : new String[]{"https://user:" + key + "@example.test", "https://example.test/?token=" + key,
            "https://example.test/#" + key, "file:///tmp/x", "https://example.test/path"}) {
            assertFalse(assertThrows(IllegalArgumentException.class,
                () -> EverstateClient.builder(URI.create(invalid), key)).toString().contains(key));
        }
        var builder = EverstateClient.builder(uri(), key);
        assertFalse(builder.toString().contains(key));
        try (var client = builder.build()) {
            assertFalse(client.toString().contains(key));
            for (String path : new String[]{"\u0000", "\uD800", "\uDC00", "", " ", "x".repeat(257)})
                assertThrows(IllegalArgumentException.class, () -> client.verify("type", path));
        }
        assertTrue(requests.isEmpty());
    }
    @Test void redirectDoesNotForwardCredentials() throws Exception {
        status = 302;
        response = "{}";
        try (var client = EverstateClient.builder(uri(), key).build()) {
            assertEquals(302, assertThrows(SdkException.class, () -> client.append(request())).statusCode());
        }
        assertEquals(1, requests.size());
    }
    @Test void untrustedTlsCertificateIsRejected() throws Exception {
        var directory = Files.createTempDirectory("everstate-sdk-tls-");
        var keystore = directory.resolve("server.p12");
        try {
            var process = new ProcessBuilder(System.getProperty("java.home") + "/bin/keytool", "-genkeypair",
                "-alias", "local", "-keyalg", "RSA", "-storetype", "PKCS12", "-keystore", keystore.toString(),
                "-storepass", "test-only-password", "-dname", "CN=localhost", "-ext", "SAN=IP:127.0.0.1",
                "-validity", "1", "-noprompt").redirectErrorStream(true).start();
            process.getInputStream().readAllBytes();
            assertEquals(0, process.waitFor());
            var keys = KeyStore.getInstance("PKCS12");
            try (var input = Files.newInputStream(keystore)) { keys.load(input, "test-only-password".toCharArray()); }
            var managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            managers.init(keys, "test-only-password".toCharArray());
            var context = SSLContext.getInstance("TLS");
            context.init(managers.getKeyManagers(), null, null);
            var tls = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            tls.setHttpsConfigurator(new HttpsConfigurator(context));
            tls.createContext("/", exchange -> fail("Untrusted TLS must fail before HTTP"));
            tls.start();
            try (var client = EverstateClient.builder(URI.create("https://127.0.0.1:" + tls.getAddress().getPort()), key).build()) {
                var failure = assertThrows(SdkException.class, () -> client.append(request()));
                assertEquals(SdkException.Category.UNKNOWN_OUTCOME, failure.category());
                assertFalse(failure.toString().contains(key));
                assertNull(failure.getCause());
            } finally { tls.stop(0); }
        } finally { Files.deleteIfExists(keystore); Files.deleteIfExists(directory); }
    }
    @Test void connectionHandshakeTimeoutIsBounded() throws Exception {
        try (var socket = new java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
             var client = EverstateClient.builder(URI.create("https://127.0.0.1:" + socket.getLocalPort()), key)
                 .connectTimeout(Duration.ofMillis(200)).requestTimeout(Duration.ofSeconds(3)).build()) {
            long started = System.nanoTime();
            var failure = assertThrows(SdkException.class, () -> client.append(request()));
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME, failure.category());
            assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(2)) < 0);
        }
    }
    @Test void requestDeadlineIncludesResponseBody() throws Exception {
        bodyDelay = 1500;
        try (var client = EverstateClient.builder(uri(), key).requestTimeout(Duration.ofMillis(200)).build()) {
            long started = System.nanoTime();
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME,
                assertThrows(SdkException.class, () -> client.append(request())).category());
            assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(1)) < 0);
        }
    }
    @Test void trickledBodyCannotResetTotalRequestDeadline() throws Exception {
        trickle = true;
        try (var client = EverstateClient.builder(uri(), key).requestTimeout(Duration.ofMillis(200)).build()) {
            long started = System.nanoTime();
            assertEquals(SdkException.Category.UNKNOWN_OUTCOME,
                assertThrows(SdkException.class, () -> client.append(request())).category());
            assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(1)) < 0);
        }
    }
    @Test void checkpointAwareReconcileSegmentAndReasons() throws Exception {
        var checkpoint = new Models.Checkpoint(1, UUID.randomUUID(), "installation", "one", 3, "a".repeat(64));
        var context = Models.SnapshotContext.unknown();
        response = "{\"differences\":[],\"compared\":0,\"snapshotContext\":{\"completeness\":\"UNKNOWN\",\"consistency\":\"UNKNOWN\",\"watermark\":null}," +
            "\"snapshotAssessment\":\"INCONCLUSIVE\",\"snapshotWarning\":\"w\"}";
        try (var client = EverstateClient.builder(uri(), key).build()) {
            // Without checkpoints the request body is unchanged and the report has no verification.
            assertNull(client.preview(new Models.PreviewRequest("installation", java.util.List.of(), context)).verification());
            assertFalse(requests.getLast().contains("checkpoints"));
            response = response.substring(0, response.length() - 1) + (",\"verification\":{\"basis\":\"MIXED\",\"rowsVerified\":5," +
                "\"resources\":[{\"resourceId\":\"one\",\"basis\":\"CHECKPOINT_VERIFICATION\",\"verifiedFromVersion\":3,\"verifiedToVersion\":4}," +
                "{\"resourceId\":\"two\",\"basis\":\"FULL_VERIFICATION\",\"verifiedFromVersion\":1,\"verifiedToVersion\":3}],\"statement\":\"s\"}}");
            var report = client.preview(new Models.PreviewRequest("installation", java.util.List.of(), context, java.util.List.of(checkpoint)));
            assertTrue(requests.getLast().contains("\"checkpoints\":[{"));
            assertEquals("MIXED", report.verification().basis());
            assertEquals(3, report.verification().resources().getFirst().verifiedFromVersion());

            response = "{\"status\":\"VALID_SINCE_CHECKPOINT\",\"checkpointVersion\":3,\"headVersion\":4,\"verifiedFromVersion\":3,\"verifiedToVersion\":4}";
            assertEquals(4L, client.verifyCheckpoint(checkpoint).verifiedToVersion());
            assertTrue(requests.getLast().startsWith("/v1/journal/installation/one/checkpoint/verify {"));
            response = "{\"verification\":" + response + ",\"candidate\":" + checkpointJson(checkpoint.projectId(), "one", 4) + "}";
            assertEquals(4, client.advanceCheckpoint(checkpoint).candidate().version());
            assertTrue(requests.getLast().startsWith("/v1/journal/installation/one/checkpoint/advance {"));

            response = segment(0, 1, 3, false, "\"TIME_BUDGET\"", checkpointJson(checkpoint.projectId(), "one", 3));
            var step = client.segmentCheckpoint("installation", "one", Models.SegmentRequest.genesis());
            assertEquals("/v1/journal/installation/one/checkpoint/segment {}", requests.getLast());
            assertEquals(new Models.SegmentRequest(checkpoint, 9L), step.next());
            response = segment(3, 3, 9, true, "null", checkpointJson(checkpoint.projectId(), "one", 9));
            var done = client.segmentCheckpoint("installation", "one", step.next());
            assertTrue(requests.getLast().contains("\"targetVersion\":9") && requests.getLast().contains("\"anchor\":{"));
            assertThrows(IllegalStateException.class, done::next);

            status = 409;
            response = "{\"code\":\"VERIFICATION_LIMIT_EXCEEDED\",\"reason\":\"TIME_BUDGET\"}";
            var failure = assertThrows(SdkException.class, () -> client.preview(new Models.PreviewRequest("installation", java.util.List.of(), context)));
            assertEquals(SdkException.Category.VERIFICATION_LIMIT_EXCEEDED, failure.category());
            assertEquals("TIME_BUDGET", failure.reason());
        }
    }
    private static String checkpointJson(UUID project, String id, long version) {
        return "{\"schemaVersion\":1,\"projectId\":\"" + project + "\",\"resourceType\":\"installation\",\"resourceId\":\"" + id +
            "\",\"version\":" + version + ",\"digest\":\"" + "a".repeat(64) + "\"}";
    }
    private static String segment(long anchor, long from, long to, boolean complete, String stopReason, String candidate) {
        return "{\"status\":\"VALID_SEGMENT\",\"basis\":\"SEGMENTED_VERIFICATION\",\"anchorVersion\":" + anchor +
            ",\"targetVersion\":9,\"headVersion\":9,\"verifiedFromVersion\":" + from + ",\"verifiedToVersion\":" + to +
            ",\"complete\":" + complete + ",\"stopReason\":" + stopReason + ",\"candidate\":" + candidate + "}";
    }
    /** Responses that do not answer the request, or contradict themselves, are INVALID_RESPONSE, never success. */
    @Test void checkpointResponsesFailClosed() throws Exception {
        var project = UUID.randomUUID();
        var anchor = new Models.Checkpoint(1, project, "installation", "one", 3, "a".repeat(64));
        var resume = new Models.SegmentRequest(anchor, 9L);
        var good = checkpointJson(project, "one", 9);
        var segments = new java.util.LinkedHashMap<String, String>();
        segments.put("target missing", segment(3, 3, 9, true, "null", good).replace("\"targetVersion\":9", "\"targetVersion\":null"));
        segments.put("range missing", segment(3, 3, 9, true, "null", good).replace("\"verifiedToVersion\":9,", ""));
        segments.put("candidate missing", segment(3, 3, 9, true, "null", "null"));
        segments.put("candidate not at verified end", segment(3, 3, 9, true, "null", checkpointJson(project, "one", 8)));
        segments.put("complete before target", segment(3, 3, 8, true, "null", checkpointJson(project, "one", 8)));
        segments.put("target reached but incomplete", segment(3, 3, 9, false, "\"ROW_BUDGET\"", good));
        segments.put("incomplete without stop reason", segment(3, 3, 8, false, "null", checkpointJson(project, "one", 8)));
        segments.put("no progress past the anchor", segment(3, 3, 3, false, "\"TIME_BUDGET\"", checkpointJson(project, "one", 3)));
        segments.put("range does not start at the anchor", segment(3, 4, 9, true, "null", good));
        segments.put("other anchor", segment(2, 2, 9, true, "null", good));
        segments.put("target changed", segment(3, 3, 9, true, "null", good).replace("\"targetVersion\":9", "\"targetVersion\":8")
            .replace("\"verifiedToVersion\":9", "\"verifiedToVersion\":8").replace("\"version\":9", "\"version\":8"));
        segments.put("other resource", segment(3, 3, 9, true, "null", checkpointJson(project, "two", 9)));
        segments.put("other project", segment(3, 3, 9, true, "null", checkpointJson(UUID.randomUUID(), "one", 9)));
        segments.put("other basis", segment(3, 3, 9, true, "null", good).replace("SEGMENTED_VERIFICATION", "FULL_VERIFICATION"));
        segments.put("candidate on failure", "{\"status\":\"INVALID\",\"basis\":\"SEGMENTED_VERIFICATION\",\"anchorVersion\":3,\"complete\":false,\"candidate\":" + good + "}");
        segments.put("candidate on unknown status", "{\"status\":\"FUTURE\",\"basis\":\"SEGMENTED_VERIFICATION\",\"anchorVersion\":3,\"complete\":false,\"candidate\":" + good + "}");
        segments.put("complete on unknown status", "{\"status\":\"FUTURE\",\"basis\":\"SEGMENTED_VERIFICATION\",\"anchorVersion\":3,\"complete\":true}");
        var verify = "{\"status\":\"VALID_SINCE_CHECKPOINT\",\"checkpointVersion\":3,\"headVersion\":9,\"verifiedFromVersion\":3,\"verifiedToVersion\":9}";
        var advances = new java.util.LinkedHashMap<String, String>();
        advances.put("valid without candidate", "{\"verification\":" + verify + ",\"candidate\":null}");
        advances.put("candidate behind head", "{\"verification\":" + verify + ",\"candidate\":" + checkpointJson(project, "one", 8) + "}");
        advances.put("candidate on failure", "{\"verification\":{\"status\":\"INVALID\",\"checkpointVersion\":3},\"candidate\":" + good + "}");
        advances.put("other resource", "{\"verification\":" + verify + ",\"candidate\":" + checkpointJson(project, "two", 9) + "}");
        advances.put("other checkpoint", "{\"verification\":" + verify.replace("\"checkpointVersion\":3", "\"checkpointVersion\":2")
            .replace("\"verifiedFromVersion\":3", "\"verifiedFromVersion\":2") + ",\"candidate\":" + good + "}");
        advances.put("range not from checkpoint", "{\"verification\":" + verify.replace("\"verifiedFromVersion\":3", "\"verifiedFromVersion\":1") +
            ",\"candidate\":" + good + "}");
        var context = Models.SnapshotContext.unknown();
        var withCheckpoint = new Models.PreviewRequest("installation", java.util.List.of(), context, java.util.List.of(anchor));
        var report = "{\"differences\":[],\"compared\":0,\"snapshotContext\":{\"completeness\":\"UNKNOWN\",\"consistency\":\"UNKNOWN\"}," +
            "\"snapshotAssessment\":\"INCONCLUSIVE\",\"snapshotWarning\":\"w\"";
        var coverage = ",\"verification\":{\"rowsVerified\":7,\"statement\":\"s\",\"basis\":";
        var reports = new java.util.LinkedHashMap<String, String>();
        reports.put("verification missing", report + "}");
        reports.put("checkpoint resource missing", report + coverage + "\"FULL_VERIFICATION\",\"resources\":[]}}");
        reports.put("checkpoint resource fully verified", report + coverage + "\"FULL_VERIFICATION\",\"resources\":[{\"resourceId\":\"one\"," +
            "\"basis\":\"FULL_VERIFICATION\",\"verifiedFromVersion\":1,\"verifiedToVersion\":9}]}}");
        reports.put("other start", report + coverage + "\"CHECKPOINT_VERIFICATION\",\"resources\":[{\"resourceId\":\"one\"," +
            "\"basis\":\"CHECKPOINT_VERIFICATION\",\"verifiedFromVersion\":4,\"verifiedToVersion\":9}]}}");
        reports.put("mixed reported as one basis", report + coverage + "\"CHECKPOINT_VERIFICATION\",\"resources\":[{\"resourceId\":\"one\"," +
            "\"basis\":\"CHECKPOINT_VERIFICATION\",\"verifiedFromVersion\":3,\"verifiedToVersion\":9},{\"resourceId\":\"two\"," +
            "\"basis\":\"FULL_VERIFICATION\",\"verifiedFromVersion\":1,\"verifiedToVersion\":2}]}}");
        try (var client = EverstateClient.builder(uri(), key).build()) {
            for (var invalid : segments.entrySet()) {
                response = invalid.getValue();
                var failure = assertThrows(SdkException.class, () -> client.segmentCheckpoint("installation", "one", resume), invalid.getKey());
                assertEquals(SdkException.Category.INVALID_RESPONSE, failure.category(), invalid.getKey());
            }
            for (var invalid : advances.entrySet()) {
                response = invalid.getValue();
                var failure = assertThrows(SdkException.class, () -> client.advanceCheckpoint(anchor), invalid.getKey());
                assertEquals(SdkException.Category.INVALID_RESPONSE, failure.category(), invalid.getKey());
            }
            for (var invalid : reports.entrySet()) {
                response = invalid.getValue();
                for (var call : java.util.List.<org.junit.jupiter.api.function.Executable>of(
                    () -> client.preview(withCheckpoint), () -> client.report(withCheckpoint)))
                    assertEquals(SdkException.Category.INVALID_RESPONSE, assertThrows(SdkException.class, call, invalid.getKey()).category());
            }
            response = verify.replace("\"checkpointVersion\":3", "\"checkpointVersion\":2").replace("\"verifiedFromVersion\":3", "\"verifiedFromVersion\":2");
            assertEquals(SdkException.Category.INVALID_RESPONSE,
                assertThrows(SdkException.class, () -> client.verifyCheckpoint(anchor)).category());
            // A known failure and an unknown future status are returned as data, never as a step to continue.
            for (var status : new String[]{"INVALID", "LIMIT_EXCEEDED", "FUTURE"}) {
                response = "{\"status\":\"" + status + "\",\"basis\":\"SEGMENTED_VERIFICATION\",\"anchorVersion\":3,\"targetVersion\":9,\"complete\":false,\"future\":1}";
                var result = client.segmentCheckpoint("installation", "one", resume);
                assertEquals(status, result.status());
                assertNull(result.candidate());
                assertThrows(IllegalStateException.class, result::next);
            }
            // An anchor that already is the pinned target: its row is re-verified and the run is complete (no progress needed).
            var atTarget = new Models.Checkpoint(1, project, "installation", "one", 9, "a".repeat(64));
            response = segment(9, 9, 9, true, "null", good);
            var finished = client.segmentCheckpoint("installation", "one", new Models.SegmentRequest(atTarget, 9L));
            assertTrue(finished.complete());
            assertEquals(9L, finished.candidate().version());
            assertThrows(IllegalStateException.class, finished::next);
            // The same range without completion is still no progress.
            response = segment(9, 9, 9, false, "\"TIME_BUDGET\"", good);
            assertEquals(SdkException.Category.INVALID_RESPONSE, assertThrows(SdkException.class,
                () -> client.segmentCheckpoint("installation", "one", new Models.SegmentRequest(atTarget, 9L))).category());
            // ...and a candidate at the anchor version must carry the anchor's digest.
            response = segment(9, 9, 9, true, "null", good.replace("a".repeat(64), "b".repeat(64)));
            assertEquals(SdkException.Category.INVALID_RESPONSE, assertThrows(SdkException.class,
                () -> client.segmentCheckpoint("installation", "one", new Models.SegmentRequest(atTarget, 9L))).category());
            // From genesis an empty range is never a completed segment.
            response = "{\"status\":\"VALID_SEGMENT\",\"basis\":\"SEGMENTED_VERIFICATION\",\"anchorVersion\":0,\"targetVersion\":0," +
                "\"headVersion\":0,\"verifiedFromVersion\":1,\"verifiedToVersion\":0,\"complete\":true,\"stopReason\":null,\"candidate\":" +
                checkpointJson(project, "one", 0) + "}";
            assertEquals(SdkException.Category.INVALID_RESPONSE, assertThrows(SdkException.class,
                () -> client.segmentCheckpoint("installation", "one", Models.SegmentRequest.genesis())).category());
            // The anchor must name the resource of the path, before anything is sent.
            int sent = requests.size();
            assertThrows(IllegalArgumentException.class, () -> client.segmentCheckpoint("installation", "two", resume));
            assertEquals(sent, requests.size());
        }
    }
}
