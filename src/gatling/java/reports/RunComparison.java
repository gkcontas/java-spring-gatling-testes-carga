package reports;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares a run against a stored baseline, request by request.
 * <p>
 * The gate is relative: a request fails when its p95 grew by more than
 * {@code maxRegressionPct} <em>and</em> by more than {@code minDeltaMs}.
 * The second condition is what keeps the gate usable: 2 ms to 3 ms is +50%
 * and pure noise.
 * <p>
 * Warm-up requests and the "All Requests" row (which contains them) are shown
 * but not gated: the warm-up is kept out of the assertions on purpose, and the
 * gate follows the same rule.
 */
public final class RunComparison {

    public record Row(String name, RunSummary.RequestStats baseline, RunSummary.RequestStats current,
                      boolean regressed) {
    }

    private final List<Row> rows;

    private RunComparison(List<Row> rows) {
        this.rows = rows;
    }

    public static RunComparison compare(RunSummary baseline, RunSummary current,
                                        double maxRegressionPct, long minDeltaMs) {
        List<Row> rows = new ArrayList<>();
        for (RunSummary.RequestStats now : current.requests()) {
            RunSummary.RequestStats before = baseline.request(now.name());
            boolean regressed = before != null && gated(now.name())
                    && (now.ko() > before.ko()
                    || (now.p95() - before.p95() > minDeltaMs
                    && pct(before.p95(), now.p95()) > maxRegressionPct));
            rows.add(new Row(now.name(), before, now, regressed));
        }
        for (RunSummary.RequestStats before : baseline.requests()) {
            if (current.request(before.name()) == null) {
                rows.add(new Row(before.name(), before, null, false));
            }
        }
        return new RunComparison(rows);
    }

    static boolean gated(String name) {
        return !name.startsWith("warm-up") && !name.contains(" warm-up") && !name.equals("All Requests");
    }

    public List<Row> rows() {
        return rows;
    }

    public boolean regressed() {
        return rows.stream().anyMatch(Row::regressed);
    }

    static double pct(long before, long now) {
        return before == 0 ? (now == 0 ? 0 : Double.POSITIVE_INFINITY) : 100.0 * (now - before) / before;
    }

    public String table() {
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "%-28s %8s %8s %8s %8s %8s %8s %9s %9s%n",
                "request", "p50 old", "p50 new", "p95 old", "p95 new", "p99 old", "p99 new", "rps old", "rps new"));
        for (Row row : rows) {
            RunSummary.RequestStats b = row.baseline();
            RunSummary.RequestStats c = row.current();
            out.append(String.format(Locale.ROOT, "%-28s %8s %8s %8s %8s %8s %8s %9s %9s  %s%n",
                    row.name(),
                    b == null ? "-" : b.p50(), c == null ? "-" : c.p50(),
                    b == null ? "-" : b.p95(), c == null ? "-" : c.p95(),
                    b == null ? "-" : b.p99(), c == null ? "-" : c.p99(),
                    b == null ? "-" : String.format(Locale.ROOT, "%.1f", b.rps()),
                    c == null ? "-" : String.format(Locale.ROOT, "%.1f", c.rps()),
                    verdict(row)));
        }
        return out.toString();
    }

    private static String verdict(Row row) {
        if (row.baseline() == null) {
            return "new";
        }
        if (row.current() == null) {
            return "missing";
        }
        String delta = String.format(Locale.ROOT, "p95 %+.0f%%", pct(row.baseline().p95(), row.current().p95()));
        if (!gated(row.name())) {
            return delta + "  (not gated)";
        }
        if (row.current().ko() > row.baseline().ko()) {
            return delta + "  REGRESSION (errors " + row.baseline().ko() + " -> " + row.current().ko() + ")";
        }
        return row.regressed() ? delta + "  REGRESSION" : delta;
    }
}
