package dev.everstate.examples;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.everstate.sdk.EverstateClient;
import dev.everstate.sdk.Models;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class InstallationRecovery {
    private static final ObjectMapper JSON = new ObjectMapper();

    public static void main(String[] arguments) throws Exception {
        var client = EverstateClient.builder(URI.create(required("EVERSTATE_URL")), required("EVERSTATE_API_KEY")).build();
        switch (arguments[0]) {
            case "before-backup" -> client.append(request("old", 0, "old-register", "REGISTERED", "ACTIVE"));
            case "after-backup" -> {
                client.append(request("new", 0, "new-register", "REGISTERED", "ACTIVE"));
                client.append(request("old", 1, "old-revoke", "REVOKED", "REVOKED"));
            }
            case "compare-restored" -> {
                List<Models.SnapshotResource> resources = new ArrayList<>();
                for (var row : JSON.readTree(Files.readString(Path.of(arguments[1])))) {
                    resources.add(new Models.SnapshotResource(row.get("resourceId").asText(), row.get("version").asLong(), row.get("payload")));
                }
                var request = new Models.PreviewRequest("installation", resources, new Models.SnapshotContext("COMPLETE", "QUIESCED", null));
                var preview = JSON.valueToTree(client.preview(request));
                if (preview.get("differences").size() != 2) throw new AssertionError("Expected two restored-state differences");
                var report = client.downloadReport(request);
                var parsed = JSON.readTree(report);
                if (parsed.path("counts").path("MISSING_FROM_SNAPSHOT").asInt() != 1
                        || parsed.path("counts").path("REVOKED_OR_DELETED_PRESENT").asInt() != 1)
                    throw new AssertionError("Unexpected recovery report");
                for (var item : parsed.get("items")) {
                    if (!"REVIEW".equals(item.path("difference").path("action").asText())) throw new AssertionError("Unsafe recovery action");
                }
                Files.writeString(Path.of(arguments[2]), report);
                System.out.println("Java SDK: logical restore detected missing registration and stale revoked state; review only.");
            }
            default -> throw new IllegalArgumentException("Unknown demo stage");
        }
    }

    private static Models.AppendRequest request(String resourceId, long version, String key, String operation, String status) throws Exception {
        return new Models.AppendRequest("installation", resourceId, version, "sdk-install-" + key, operation,
                JSON.readTree("{\"status\":\"" + status + "\"}"));
    }

    private static String required(String name) {
        var value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("Missing " + name);
        return value;
    }
}
