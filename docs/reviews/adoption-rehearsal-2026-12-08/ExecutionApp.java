// Scenario 2 consumer: records distributed job execution evidence, handles lost responses by identical retry,
// and decides after a customer-DB restore whether a job may run again. Usage:
//   java ExecutionApp.java append <job> <expectedVersion> <key> <operation> <receipt-or-dash> [retry]
//   java ExecutionApp.java mayRun <job>     | reconcile <snapshot.tsv>
import dev.everstate.sdk.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;

public class ExecutionApp {
    public static void main(String[] args) throws Exception {
        var json = new ObjectMapper();
        try (var client = EverstateClient.builder(URI.create(System.getenv("EVERSTATE_URL")), System.getenv("EVERSTATE_API_KEY"))
                .connectTimeout(Duration.ofSeconds(3)).requestTimeout(Duration.ofSeconds(5)).build()) {
            switch (args[0]) {
                case "append" -> {
                    var payload = json.createObjectNode().put("state", args[4]);
                    if (!args[5].equals("-")) payload.put("receipt", args[5]);
                    // The application persists this exact request before sending, so a retry is byte-identical.
                    var request = new Models.AppendRequest("execution", args[1], Long.parseLong(args[2]), args[3], args[4], payload);
                    try {
                        System.out.println("appended " + args[1] + " " + args[4] + " v" + client.append(request).version());
                    } catch (SdkException e) {
                        System.out.println("append outcome category=" + e.category() + " code=" + e.code());
                        if (e.category() == SdkException.Category.UNKNOWN_OUTCOME && args.length > 6) {
                            var direct = EverstateClient.builder(URI.create(System.getenv("EVERSTATE_DIRECT_URL")), System.getenv("EVERSTATE_API_KEY")).build();
                            System.out.println("identical retry -> v" + direct.append(request).version() + " (same entry, no new row)");
                        }
                    }
                }
                case "mayRun" -> {
                    var history = client.history("execution", args[1]);
                    var last = history.isEmpty() ? "NONE" : history.get(history.size() - 1).operation();
                    System.out.println("journal last=" + last + " -> " + switch (last) {
                        case "NONE", "REQUESTED" -> "may start (no completion evidence)";
                        case "COMPLETED" -> "DO NOT RUN AGAIN (completion recorded; review receipt)";
                        default -> "MANUAL REVIEW (started or unknown outcome; check the external system)";
                    });
                }
                case "reconcile" -> {
                    var resources = new ArrayList<Models.SnapshotResource>();
                    for (var line : Files.readAllLines(Path.of(args[1]))) {
                        if (line.isBlank()) continue;
                        var f = line.split("\t");
                        var p = json.createObjectNode().put("state", f[2]);
                        if (!f[3].equals("-")) p.put("receipt", f[3]);
                        resources.add(new Models.SnapshotResource(f[0], Long.parseLong(f[1]), p));
                    }
                    var r = client.preview(new Models.PreviewRequest("execution", resources,
                        new Models.SnapshotContext("COMPLETE", "WATERMARK", "restored-backup")));
                    for (var d : r.differences()) System.out.println("difference " + d);
                }
                default -> throw new IllegalArgumentException(args[0]);
            }
        } catch (SdkException e) {
            System.out.println("SdkException category=" + e.category() + " code=" + e.code() + " message=" + e.getMessage());
            System.exit(2);
        }
    }
}
