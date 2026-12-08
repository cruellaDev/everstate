// Scenario 1 consumer: records installation state changes in Everstate and reconciles a restored customer DB.
// Usage: java InstallationApp.java record <id> <expectedVersion> <operation> <status> | reconcile <snapshot.tsv>
//        | export <id> <file> | compare <file>
import dev.everstate.sdk.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

public class InstallationApp {
    public static void main(String[] args) throws Exception {
        var json = new ObjectMapper();
        try (var client = EverstateClient.builder(URI.create(System.getenv("EVERSTATE_URL")), System.getenv("EVERSTATE_API_KEY"))
                .connectTimeout(Duration.ofSeconds(3)).requestTimeout(Duration.ofSeconds(10)).build()) {
            switch (args[0]) {
                case "record" -> {
                    long expected = Long.parseLong(args[2]);
                    var request = new Models.AppendRequest("installation", args[1], expected,
                        "install-" + args[1] + "-" + (expected + 1), args[3], json.createObjectNode().put("status", args[4]));
                    System.out.println("recorded " + args[1] + " v" + client.append(request).version());
                }
                case "reconcile" -> {
                    var resources = new ArrayList<Models.SnapshotResource>();
                    for (var line : Files.readAllLines(Path.of(args[1]))) {
                        if (line.isBlank()) continue;
                        var f = line.split("\t");
                        resources.add(new Models.SnapshotResource(f[0], Long.parseLong(f[1]), json.createObjectNode().put("status", f[2])));
                    }
                    var report = client.report(new Models.PreviewRequest("installation", resources,
                        new Models.SnapshotContext("COMPLETE", "WATERMARK", "restored-backup")));
                    System.out.println(json.writerWithDefaultPrettyPrinter().writeValueAsString(report));
                }
                case "export" -> Files.writeString(Path.of(args[2]), json.writeValueAsString(client.exportCheckpoint("installation", args[1])));
                case "compare" -> System.out.println(client.compareCheckpoint(json.readValue(Files.readString(Path.of(args[1])), Models.Checkpoint.class)));
                default -> throw new IllegalArgumentException(args[0]);
            }
        } catch (SdkException e) {
            System.out.println("SdkException category=" + e.category() + " code=" + e.code() + " message=" + e.getMessage());
            System.exit(2);
        }
    }
}
