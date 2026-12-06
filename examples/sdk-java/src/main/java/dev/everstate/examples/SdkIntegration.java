package dev.everstate.examples;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.everstate.sdk.EverstateClient;
import dev.everstate.sdk.Models;
import dev.everstate.sdk.SdkException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public final class SdkIntegration {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] arguments) throws Exception {
        var endpoint = URI.create(required("EVERSTATE_URL"));
        var token = required("EVERSTATE_API_KEY");
        var client = EverstateClient.builder(endpoint, token).requestTimeout(Duration.ofSeconds(5)).build();
        var original = request("one", 0, "sdk-original", "ACTIVE");
        var entry = client.append(original);
        check(entry.equals(client.append(original)), "Idempotent response changed");
        check(client.history("sdk-test", "one").size() == 1, "Duplicate journal entry");
        expectCode("VERSION_CONFLICT", () -> client.append(request("one", 0, "sdk-stale", "ACTIVE")));
        expectCode("IDEMPOTENCY_CONFLICT", () -> client.append(request("one", 0, "sdk-original", "CHANGED")));
        expectCode("UNAUTHORIZED", () -> EverstateClient.builder(endpoint, "invalid-sdk-key").build().history("sdk-test", "one"));
        expectCode("UNAUTHORIZED", () -> EverstateClient.builder(endpoint, required("EVERSTATE_REVOKED_KEY")).build().history("sdk-test", "one"));
        var other = EverstateClient.builder(endpoint, required("EVERSTATE_OTHER_KEY")).build();
        check(other.history("sdk-test", "one").isEmpty(), "Tenant history leaked");
        var verified = JSON.valueToTree(client.verify("sdk-test", "one"));
        check("VALID".equals(verified.path("status").asText()), "Integrity did not verify");
        var checkpoint = client.exportCheckpoint("sdk-test", "one");
        check("MATCH".equals(JSON.valueToTree(client.compareCheckpoint(checkpoint)).path("status").asText()), "Checkpoint comparison mismatch");
        var preview = new Models.PreviewRequest("sdk-test", List.of(new Models.SnapshotResource("one", 1, JSON.readTree("{\"status\":\"ACTIVE\"}"))), new Models.SnapshotContext("COMPLETE", "QUIESCED", null));
        check(JSON.valueToTree(client.preview(preview)).path("differences").isEmpty(), "Unexpected reconciliation difference");
        check(JSON.valueToTree(client.report(preview)).path("items").isEmpty(), "Unexpected report item");
        check(JSON.readTree(client.downloadReport(preview)).path("schemaVersion").asInt() == 2, "Report download contract");
        responseLoss(endpoint, token, client);
        System.out.println("Real SDK integration: append, idempotency, conflicts, invalid/revoked auth, tenant isolation, integrity, reconciliation, reports and checkpoints passed.");
    }

    private static void responseLoss(URI endpoint, String token, EverstateClient client) throws Exception {
        var proxy = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var forwarded = new AtomicInteger();
        var committed = new AtomicInteger();
        proxy.createContext("/", exchange -> {
            try {
                forwarded.incrementAndGet();
                var upstream = HttpRequest.newBuilder(endpoint.resolve("/v1/journal"))
                        .timeout(Duration.ofSeconds(5))
                        .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofByteArray(exchange.getRequestBody().readAllBytes())).build();
                var response = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build()
                        .send(upstream, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200 && JSON.readTree(response.body()).path("version").asLong() == 1)
                    committed.incrementAndGet();
            } catch (Exception failure) {
                throw new IllegalStateException("Proxy could not observe upstream success");
            } finally {
                exchange.close();
            }
        });
        proxy.start();
        try {
            var uncertain = EverstateClient.builder(URI.create("http://127.0.0.1:" + proxy.getAddress().getPort()), token)
                    .requestTimeout(Duration.ofSeconds(5)).build();
            var request = request("response-loss", 0, "sdk-response-loss", "ACTIVE");
            try {
                uncertain.append(request);
                throw new AssertionError("Response loss did not surface");
            } catch (SdkException expected) {
                check(expected.category() == SdkException.Category.UNKNOWN_OUTCOME, "Response loss was not classified uncertain");
                check(committed.get() == 1, "Proxy did not observe actual committed response");
                check(forwarded.get() == 1, "Append was automatically retried");
            }
            var replay = client.append(request);
            var history = client.history("sdk-test", "response-loss");
            check(history.size() == 1 && replay.id().equals(history.getFirst().id()), "Manual retry duplicated committed entry");
            System.out.println("Actual HTTP response loss after successful committed server response: manual identical retry returned original entry; one history row. Not DB commit ACK/failover validation.");
        } finally {
            proxy.stop(0);
        }
    }

    private static Models.AppendRequest request(String id, long version, String key, String status) throws Exception {
        return new Models.AppendRequest("sdk-test", id, version, key, "REGISTERED", JSON.readTree("{\"status\":\"" + status + "\"}"));
    }

    private static void expectCode(String code, CheckedAction action) throws Exception {
        try {
            action.run();
            throw new AssertionError("Expected " + code);
        } catch (SdkException failure) {
            check(code.equals(failure.code()), "Unexpected error code");
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static String required(String name) {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing " + name);
        return value;
    }

    private interface CheckedAction {
        void run() throws Exception;
    }
}
