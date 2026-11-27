package reports;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.stream.Stream;

/**
 * Command line behind {@code gatlingSummary} and {@code gatlingCompare}.
 * <pre>
 * summary &lt;report dir | reports root&gt; &lt;simulation&gt; &lt;output.json&gt;
 * compare &lt;baseline&gt; &lt;current&gt; &lt;max regression %&gt; &lt;min delta ms&gt; &lt;simulation&gt;
 * </pre>
 * Baseline and current are either a summary JSON or a report directory; a
 * reports root resolves to the newest run of the simulation.
 */
public final class LoadReport {

    private static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    private LoadReport() {
    }

    public static void main(String[] args) throws IOException {
        if (args.length == 0) {
            usage();
        }
        switch (args[0]) {
            case "summary" -> {
                RunSummary summary = load(Path.of(args[1]), args[2]);
                Path output = Path.of(args[3]);
                if (output.getParent() != null) {
                    Files.createDirectories(output.getParent());
                }
                JSON.writeValue(output.toFile(), summary);
                System.out.println("summary of " + summary.run() + " written to " + output);
            }
            case "compare" -> {
                RunSummary baseline = load(Path.of(args[1]), args[5]);
                RunSummary current = load(Path.of(args[2]), args[5]);
                RunComparison comparison = RunComparison.compare(
                        baseline, current, Double.parseDouble(args[3]), Long.parseLong(args[4]));
                System.out.println("baseline: " + baseline.run());
                System.out.println("current:  " + current.run());
                System.out.println("gate:     p95 regression > " + args[3] + "% and > " + args[4] + " ms, or more errors");
                System.out.println();
                System.out.print(comparison.table());
                if (comparison.regressed()) {
                    System.err.println("\nload regression against the baseline");
                    System.exit(1);
                }
            }
            default -> usage();
        }
    }

    static RunSummary load(Path path, String simulation) throws IOException {
        if (Files.isRegularFile(path)) {
            return JSON.readValue(path.toFile(), RunSummary.class);
        }
        if (Files.isRegularFile(path.resolve("index.html"))) {
            return HtmlReportParser.parse(path);
        }
        return HtmlReportParser.parse(latest(path, simulation));
    }

    /** Report directories end in a timestamp, so the newest sorts last. */
    static Path latest(Path reportsRoot, String simulation) throws IOException {
        String prefix = simulation.toLowerCase() + "-";
        try (Stream<Path> runs = Files.list(reportsRoot)) {
            return runs.filter(p -> p.getFileName().toString().startsWith(prefix))
                    .filter(p -> Files.isRegularFile(p.resolve("index.html")))
                    .max(Comparator.comparing(p -> p.getFileName().toString()))
                    .orElseThrow(() -> new IllegalArgumentException(
                            "no report of " + simulation + " under " + reportsRoot));
        }
    }

    private static void usage() {
        System.err.println("usage: summary <report> <simulation> <output.json> | "
                + "compare <baseline> <current> <maxRegressionPct> <minDeltaMs> <simulation>");
        System.exit(2);
    }
}
